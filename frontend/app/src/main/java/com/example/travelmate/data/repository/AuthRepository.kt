package com.example.travelmate.data.repository

import android.content.Context
import android.util.Base64
import android.util.Patterns
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.AuthAccountEntity
import com.example.travelmate.data.local.entity.AuthSessionEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.domain.validation.AuthValidation
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.Callable
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Nguồn dữ liệu xác thực cục bộ lưu trên Room.
 * Bản demo chỉ hoạt động cục bộ, không kết nối dịch vụ email, OAuth hoặc máy chủ.
 */
class AuthRepository internal constructor(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val tripRepository: TripRepository,
    private val clock: () -> Long
) {
    constructor(
        context: Context,
        database: TravelMateDatabase,
        legacyImporter: LegacyPreferencesImporter,
        tripRepository: TripRepository
    ) : this(context, database, legacyImporter, tripRepository, System::currentTimeMillis)

    constructor(context: Context) : this(
        context.applicationContext,
        resolveDatabase(context.applicationContext),
        resolveImporter(context.applicationContext),
        TripRepository.from(context.applicationContext)
    )

    private val accountDao = database.authAccountDao()
    private val sessionDao = database.authSessionDao()

    /** Trạng thái phiên tạm trong tiến trình cho chế độ khách hoặc đăng nhập không ghi nhớ. */
    private data class EphemeralSessionState(
        val email: String? = null,
        val guest: Boolean = false
    )

    internal data class EphemeralSessionSnapshot(
        val email: String?,
        val guest: Boolean
    )

    @Volatile
    private var ephemeralSession = EphemeralSessionState()

    fun login(email: String, password: String, remember: Boolean): Boolean {
        val key = normalize(email)
        if (key.isBlank()) return false
        return tripRepository.runOnIo {
            ensureImported()
            val user = accountDao.find(key) ?: return@runOnIo false
            val matches = runCatching {
                val actual = derive(password, decode(user.salt))
                MessageDigest.isEqual(actual, decode(user.passwordHash))
            }.getOrDefault(false)
            if (!matches) return@runOnIo false
            database.runInTransaction {
                val current = sessionDao.find()
                sessionDao.upsert(
                    AuthSessionEntity(
                        id = AuthSessionEntity.SINGLETON_ID,
                        rememberedEmail = if (remember) key else null,
                        pendingResetEmail = current?.pendingResetEmail,
                        resetExpiresAt = current?.resetExpiresAt ?: 0L
                    )
                )
            }
            ephemeralSession = EphemeralSessionState(email = key, guest = false)
            true
        }
    }

    fun register(name: String, email: String, password: String): Boolean {
        val key = normalize(email)
        if (name.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(key).matches() || !validPassword(password)) {
            return false
        }
        val trimmedName = name.trim()
        return tripRepository.runOnIo {
            ensureImported()
            if (accountDao.find(key) != null) return@runOnIo false
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val hash = derive(password, salt)
            val encodedSalt = encode(salt)
            val encodedHash = encode(hash)
            database.runInTransaction(Callable {
                if (accountDao.find(key) != null) return@Callable false
                accountDao.upsert(
                    AuthAccountEntity(
                        email = key,
                        name = trimmedName,
                        salt = encodedSalt,
                        passwordHash = encodedHash,
                        updatedAt = clock()
                    )
                )
                true
            })
        }
    }

    /** Chỉ dành cho bản demo: tạo yêu cầu đặt lại cục bộ với hạn 10 phút, không bao giờ gửi email. */
    fun requestReset(email: String): Boolean {
        val key = normalize(email)
        return tripRepository.runOnIo {
            ensureImported()
            database.runInTransaction(Callable {
                val exists = key.isNotBlank() && accountDao.find(key) != null
                val current = sessionDao.find()
                sessionDao.upsert(
                    AuthSessionEntity(
                        id = AuthSessionEntity.SINGLETON_ID,
                        rememberedEmail = current?.rememberedEmail,
                        pendingResetEmail = if (exists) key else null,
                        resetExpiresAt = if (exists) clock() + RESET_EXPIRY_MS else 0L
                    )
                )
                exists
            })
        }
    }

    fun resetPassword(newPassword: String): Boolean {
        if (!validPassword(newPassword)) return false
        return tripRepository.runOnIo {
            ensureImported()
            val pendingKey = pendingResetEmailInternal() ?: return@runOnIo false
            if (accountDao.find(pendingKey) == null) return@runOnIo false
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val hash = derive(newPassword, salt)
            val encodedSalt = encode(salt)
            val encodedHash = encode(hash)
            val updated = database.runInTransaction(Callable {
                val session = sessionDao.find() ?: return@Callable false
                val key = session.pendingResetEmail?.takeIf { clock() < session.resetExpiresAt }
                    ?: return@Callable false
                val user = accountDao.find(key) ?: return@Callable false
                accountDao.upsert(
                    user.copy(
                        salt = encodedSalt,
                        passwordHash = encodedHash,
                        updatedAt = clock()
                    )
                )
                sessionDao.upsert(
                    AuthSessionEntity(
                        id = AuthSessionEntity.SINGLETON_ID,
                        rememberedEmail = null,
                        pendingResetEmail = null,
                        resetExpiresAt = 0L
                    )
                )
                true
            })
            if (updated) {
                ephemeralSession = EphemeralSessionState(email = null, guest = false)
            }
            updated
        }
    }

    fun hasPendingReset(): Boolean = pendingResetEmail() != null

    fun pendingResetEmail(): String? = tripRepository.runOnIo {
        ensureImported()
        pendingResetEmailInternal()
    }

    fun enterGuest() {
        tripRepository.runOnIo {
            ensureImported()
            database.runInTransaction {
                val current = sessionDao.find()
                sessionDao.upsert(
                    AuthSessionEntity(
                        id = AuthSessionEntity.SINGLETON_ID,
                        rememberedEmail = null,
                        pendingResetEmail = current?.pendingResetEmail,
                        resetExpiresAt = current?.resetExpiresAt ?: 0L
                    )
                )
            }
            ephemeralSession = EphemeralSessionState(email = null, guest = true)
        }
    }

    fun currentEmail(): String? = tripRepository.runOnIo {
        ensureImported()
        currentEmailInternal()
    }

    fun currentName(): String? = tripRepository.runOnIo {
        ensureImported()
        currentNameInternal()
    }

    fun isSignedIn(): Boolean = tripRepository.runOnIo {
        ensureImported()
        currentNameInternal() != null
    }

    fun isGuest(): Boolean = tripRepository.runOnIo {
        ensureImported()
        ephemeralSession.guest && currentNameInternal() == null
    }

    /** Chỉ cập nhật tên hiển thị; giữ nguyên hàm băm mật khẩu và salt hiện có. */
    fun updateCurrentName(name: String): Boolean {
        if (name.isBlank()) return false
        val trimmed = name.trim()
        return tripRepository.runOnIo {
            ensureImported()
            database.runInTransaction(Callable {
                val email = currentEmailInternal() ?: return@Callable false
                accountDao.updateName(email, trimmed, clock()) > 0
            })
        }
    }

    fun logout() {
        tripRepository.runOnIo {
            ensureImported()
            database.runInTransaction {
                sessionDao.upsert(
                    AuthSessionEntity(
                        id = AuthSessionEntity.SINGLETON_ID,
                        rememberedEmail = null,
                        pendingResetEmail = null,
                        resetExpiresAt = 0L
                    )
                )
            }
            ephemeralSession = EphemeralSessionState(email = null, guest = false)
        }
    }

    internal fun snapshotEphemeralSession(): EphemeralSessionSnapshot =
        ephemeralSession.let { EphemeralSessionSnapshot(it.email, it.guest) }

    internal fun restoreEphemeralSession(snapshot: EphemeralSessionSnapshot) {
        ephemeralSession = EphemeralSessionState(email = snapshot.email, guest = snapshot.guest)
    }

    internal fun clearEphemeralSession() {
        ephemeralSession = EphemeralSessionState()
    }

    private fun currentEmailInternal(): String? =
        ephemeralSession.email ?: sessionDao.find()?.rememberedEmail

    private fun currentNameInternal(): String? =
        currentEmailInternal()?.let { accountDao.find(it)?.name }

    private fun pendingResetEmailInternal(): String? {
        val session = sessionDao.find() ?: return null
        val pending = session.pendingResetEmail ?: return null
        if (clock() >= session.resetExpiresAt) return null
        return pending.takeIf { accountDao.find(it) != null }
    }

    private fun ensureImported() {
        legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.AUTH)
    }

    private fun normalize(email: String): String = email.trim().lowercase(Locale.ROOT)

    private fun derive(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)

    companion object {
        const val DEMO_NAME = "Minh"
        const val DEMO_EMAIL = "minh@travelmate.demo"
        const val DEMO_PASSWORD = "TravelMate123"
        const val RESET_EXPIRY_MS = 600_000L

        // PBKDF2WithHmacSHA1(DEMO_PASSWORD, salt 16 byte này, 120_000 vòng lặp, 256 bit).
        // Cặp giá trị cố định này CHỈ dành cho mật khẩu demo đã biết, không phải mẫu cho tài khoản thật:
        // việc đăng ký và mọi lần đặt lại mật khẩu vẫn dùng salt ngẫu nhiên mới và PBKDF2 với đầy đủ số vòng lặp.
        internal const val DEMO_SALT = "//Qs8O5BlzTji6ekz1zztA=="
        internal const val DEMO_HASH = "lHQQ9KPgkfzX0WgT/vUplnRxOjGxulu33sfr1QmtwB4="

        private const val SALT_BYTES = 16
        private const val PBKDF2_ITERATIONS = 120_000
        private const val PBKDF2_KEY_BITS = 256

        @Volatile
        private var fallbackInstance: AuthRepository? = null

        fun validPassword(password: String): Boolean = AuthValidation.validPassword(password)

        fun from(context: Context): AuthRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.authRepository
            return fallbackInstance ?: synchronized(this) {
                fallbackInstance ?: AuthRepository(appContext).also { fallbackInstance = it }
            }
        }

        private fun resolveDatabase(appContext: Context): TravelMateDatabase =
            (appContext as? TravelMateApplication)?.container?.database
                ?: TravelMateDatabase.getInstance(appContext)

        private fun resolveImporter(appContext: Context): LegacyPreferencesImporter =
            (appContext as? TravelMateApplication)?.container?.legacyImporter
                ?: LegacyPreferencesImporter(appContext, TravelMateDatabase.getInstance(appContext))
    }
}
