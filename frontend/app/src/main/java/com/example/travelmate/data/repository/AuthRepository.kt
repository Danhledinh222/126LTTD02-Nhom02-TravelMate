package com.example.travelmate.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Patterns
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.AuthAccountEntity
import com.example.travelmate.data.local.entity.AuthSessionEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.remote.AndroidFirebaseAuthGateway
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseUserInfo
import com.example.travelmate.data.remote.GatewayResult
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.domain.validation.AuthValidation
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Kết quả chi tiết cho các thao tác xác thực phục vụ hiển thị thông báo tiếng Việt trên UI. */
sealed interface AuthActionResult {
    data class Success(val message: String? = null) : AuthActionResult
    data class Failure(val message: String) : AuthActionResult
}

/**
 * Nguồn dữ liệu xác thực thống nhất cho Firebase Auth, đăng nhập Google (Credential Manager),
 * đồng bộ backend POST /api/auth/login, tài khoản demo ngoại tuyến và chế độ khách tách biệt.
 */
class AuthRepository internal constructor(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val ioExecutor: ExecutorService,
    private val gateway: AuthGateway,
    private val apiClient: TravelMateApiClient,
    private val clock: () -> Long,
    private val onScopeChanged: () -> Unit,
    private val onProfileSynced: (TravelMateApiClient.BackendUser) -> Unit = {}
) {
    constructor(
        context: Context,
        database: TravelMateDatabase,
        legacyImporter: LegacyPreferencesImporter,
        ioExecutor: ExecutorService,
        apiClient: TravelMateApiClient,
        onScopeChanged: () -> Unit = {},
        onProfileSynced: (TravelMateApiClient.BackendUser) -> Unit = {}
    ) : this(
        context = context,
        database = database,
        legacyImporter = legacyImporter,
        ioExecutor = ioExecutor,
        gateway = AndroidFirebaseAuthGateway(context.applicationContext),
        apiClient = apiClient,
        clock = System::currentTimeMillis,
        onScopeChanged = onScopeChanged,
        onProfileSynced = onProfileSynced
    )

    constructor(context: Context) : this(
        context = context.applicationContext,
        database = resolveAuthDatabase(context.applicationContext),
        legacyImporter = resolveAuthImporter(context.applicationContext),
        ioExecutor = fallbackAuthExecutor,
        gateway = AndroidFirebaseAuthGateway(context.applicationContext),
        apiClient = TravelMateApiClient.from(context.applicationContext),
        clock = System::currentTimeMillis,
        onScopeChanged = {}
    )

    private val appContext = context.applicationContext
    private val accountDao = database.authAccountDao()
    private val sessionDao = database.authSessionDao()
    private val firebasePrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_FIREBASE_SESSION, Context.MODE_PRIVATE)
    }

    val firebaseSession: FirebaseSession = FirebaseSession(gateway)

    /** Trạng thái phiên trong tiến trình hiện tại (khi chưa ghi nhớ đăng nhập hoặc ở chế độ khách). */
    private data class EphemeralSessionState(
        val demoEmail: String? = null,
        val guest: Boolean = false,
        val firebaseUser: FirebaseSession.Identity.Online? = null
    )

    @Volatile
    private var ephemeralSession = EphemeralSessionState()

    @Volatile
    private var initialized = false
    private val initLock = Any()

    fun login(email: String, password: String, remember: Boolean): Boolean =
        loginWithResult(email, password, remember) is AuthActionResult.Success

    fun loginWithResult(email: String, password: String, remember: Boolean): AuthActionResult {
        val key = normalize(email)
        if (key.isBlank() || password.isEmpty()) {
            return AuthActionResult.Failure("Vui lòng nhập email và mật khẩu.")
        }
        return runOnIo {
            ensureInitialized()
            if (key == DEMO_EMAIL) {
                loginDemoInternal(password, remember)
            } else {
                loginFirebaseEmailInternal(key, password, remember)
            }
        }
    }

    fun loginWithGoogleWithResult(googleIdToken: String, remember: Boolean): AuthActionResult {
        if (googleIdToken.isBlank()) {
            return AuthActionResult.Failure("Không nhận được mã xác thực Google.")
        }
        return runOnIo {
            ensureInitialized()
            when (val signIn = gateway.signInWithGoogleIdToken(googleIdToken)) {
                is GatewayResult.Failure -> AuthActionResult.Failure(signIn.message)
                is GatewayResult.Success -> completeFirebaseBackendSync(
                    firebaseUser = signIn.data,
                    fallbackEmail = signIn.data.email,
                    requestedName = signIn.data.displayName,
                    remember = remember
                )
            }
        }
    }

    fun register(name: String, email: String, password: String): Boolean =
        registerWithResult(name, email, password) is AuthActionResult.Success

    fun registerWithResult(name: String, email: String, password: String): AuthActionResult {
        val trimmedName = name.trim()
        val key = normalize(email)
        if (trimmedName.isBlank()) {
            return AuthActionResult.Failure("Vui lòng nhập họ và tên.")
        }
        if (!isValidEmailFormat(key)) {
            return AuthActionResult.Failure("Vui lòng nhập địa chỉ email hợp lệ.")
        }
        if (!validPassword(password)) {
            return AuthActionResult.Failure("Mật khẩu phải có ít nhất 8 ký tự, gồm cả chữ và số.")
        }
        if (key == DEMO_EMAIL) {
            return AuthActionResult.Failure("Email này đã được sử dụng cho tài khoản demo.")
        }
        return runOnIo {
            ensureInitialized()
            when (val created = gateway.createUserWithEmail(trimmedName, key, password)) {
                is GatewayResult.Failure -> AuthActionResult.Failure(created.message)
                is GatewayResult.Success -> {
                    val firebaseUser = created.data
                    val idToken = gateway.getIdTokenBlocking(firebaseUser.uid, forceRefresh = true)
                    val syncResult = if (idToken != null) {
                        apiClient.loginWithFirebaseToken(
                            idToken = idToken,
                            name = trimmedName,
                            avatarUrl = null
                        )
                    } else {
                        null
                    }
                    // Không giữ phiên Firebase chưa đăng nhập chính thức sau khi đăng ký xong.
                    abortUnconfirmedFirebaseSession()
                    when (syncResult) {
                        is TravelMateApiClient.AuthSyncResult.Locked ->
                            AuthActionResult.Failure(syncResult.message)
                        is TravelMateApiClient.AuthSyncResult.Success -> {
                            if (syncResult.user.uid != firebaseUser.uid) {
                                AuthActionResult.Failure("Thông tin tài khoản trả về không khớp.")
                            } else {
                                AuthActionResult.Success("Đăng ký thành công! Vui lòng đăng nhập với thông tin vừa tạo.")
                            }
                        }
                        else -> AuthActionResult.Success(
                            "Đã tạo tài khoản Firebase. Vui lòng đăng nhập khi có kết nối máy chủ TravelMate."
                        )
                    }
                }
            }
        }
    }

    fun requestReset(email: String): Boolean =
        requestResetWithResult(email) is AuthActionResult.Success

    fun requestResetWithResult(email: String): AuthActionResult {
        val key = normalize(email)
        if (!isValidEmailFormat(key)) {
            return AuthActionResult.Failure("Vui lòng nhập địa chỉ email hợp lệ.")
        }
        return runOnIo {
            ensureInitialized()
            if (key == DEMO_EMAIL) {
                val exists = database.runInTransaction(Callable {
                    val hasDemo = accountDao.find(DEMO_EMAIL) != null
                    val current = sessionDao.find()
                    sessionDao.upsert(
                        AuthSessionEntity(
                            id = AuthSessionEntity.SINGLETON_ID,
                            rememberedEmail = current?.rememberedEmail,
                            pendingResetEmail = if (hasDemo) DEMO_EMAIL else null,
                            resetExpiresAt = if (hasDemo) clock() + RESET_EXPIRY_MS else 0L
                        )
                    )
                    hasDemo
                })
                if (exists) AuthActionResult.Success()
                else AuthActionResult.Failure("Không tìm thấy tài khoản demo trên thiết bị.")
            } else {
                database.runInTransaction {
                    val current = sessionDao.find()
                    if (current?.pendingResetEmail != null) {
                        sessionDao.upsert(
                            current.copy(
                                pendingResetEmail = null,
                                resetExpiresAt = 0L
                            )
                        )
                    }
                }
                when (val result = gateway.sendPasswordResetEmail(key)) {
                    is GatewayResult.Success -> AuthActionResult.Success()
                    is GatewayResult.Failure -> AuthActionResult.Failure(result.message)
                }
            }
        }
    }

    /** Chỉ áp dụng đặt lại mật khẩu cục bộ cho tài khoản demo ngoại tuyến. */
    fun resetPassword(newPassword: String): Boolean {
        if (!validPassword(newPassword)) return false
        return runOnIo {
            ensureInitialized()
            val pendingKey = pendingResetEmailInternal() ?: return@runOnIo false
            if (pendingKey != DEMO_EMAIL || accountDao.find(pendingKey) == null) return@runOnIo false
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val hash = derive(newPassword, salt)
            val encodedSalt = encode(salt)
            val encodedHash = encode(hash)
            val updated = database.runInTransaction(Callable {
                val session = sessionDao.find() ?: return@Callable false
                val key = session.pendingResetEmail?.takeIf {
                    it == DEMO_EMAIL && clock() < session.resetExpiresAt
                } ?: return@Callable false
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
                ephemeralSession = EphemeralSessionState()
                firebaseSession.switchTo(FirebaseSession.Identity.SignedOut)
                onScopeChanged()
            }
            updated
        }
    }

    fun hasPendingReset(): Boolean = pendingResetEmail() != null

    fun pendingResetEmail(): String? = runOnIo {
        ensureInitialized()
        pendingResetEmailInternal()
    }

    fun enterGuest() {
        runOnIo {
            ensureInitialized()
            gateway.signOut()
            clearPersistedFirebaseSession()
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
            ephemeralSession = EphemeralSessionState(guest = true)
            firebaseSession.switchTo(FirebaseSession.Identity.Guest)
            onScopeChanged()
        }
    }

    /** Trả về UID Firebase đã được backend xác nhận, hoặc null cho khách/demo/chưa đăng nhập. */
    fun currentFirebaseUid(): String? = runOnIo {
        ensureInitialized()
        firebaseSession.currentUid()
    }

    /** Lấy Firebase ID token đồng bộ trên luồng nền cho đúng UID đang hoạt động. */
    fun getFirebaseIdToken(expectedUid: String, forceRefresh: Boolean = false): String? {
        ensureInitialized()
        return firebaseSession.getIdTokenBlocking(expectedUid, forceRefresh)
    }

    fun currentEmail(): String? = runOnIo {
        ensureInitialized()
        when (val identity = currentIdentityInternal()) {
            is FirebaseSession.Identity.Online -> identity.email
            is FirebaseSession.Identity.Demo -> DEMO_EMAIL
            else -> null
        }
    }

    fun currentName(): String? = runOnIo {
        ensureInitialized()
        when (val identity = currentIdentityInternal()) {
            is FirebaseSession.Identity.Online -> identity.name
            is FirebaseSession.Identity.Demo -> accountDao.find(DEMO_EMAIL)?.name ?: identity.name
            else -> null
        }
    }

    fun currentAvatarUrl(): String? = runOnIo {
        ensureInitialized()
        (currentIdentityInternal() as? FirebaseSession.Identity.Online)
            ?.avatarUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun currentLocation(): String? = runOnIo {
        ensureInitialized()
        (currentIdentityInternal() as? FirebaseSession.Identity.Online)
            ?.location
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun currentRole(): String? = runOnIo {
        ensureInitialized()
        (currentIdentityInternal() as? FirebaseSession.Identity.Online)?.role
    }

    /** Chỉ tài khoản đã đăng nhập và được backend xác nhận vai trò "admin" mới có quyền quản trị. */
    fun isAdmin(): Boolean = runOnIo {
        ensureInitialized()
        val identity = currentIdentityInternal()
        identity is FirebaseSession.Identity.Online &&
            identity.role.trim().equals(ADMIN_ROLE, ignoreCase = true)
    }

    fun isSignedIn(): Boolean = runOnIo {
        ensureInitialized()
        val identity = currentIdentityInternal()
        identity is FirebaseSession.Identity.Online || identity is FirebaseSession.Identity.Demo
    }

    fun isGuest(): Boolean = runOnIo {
        ensureInitialized()
        val identity = currentIdentityInternal()
        identity is FirebaseSession.Identity.Guest ||
            (ephemeralSession.guest && identity is FirebaseSession.Identity.SignedOut)
    }

    internal fun isDemoSession(): Boolean = runOnIo {
        ensureInitialized()
        currentIdentityInternal() is FirebaseSession.Identity.Demo
    }

    internal fun activeStorageScopeKey(): String = runOnIo {
        ensureInitialized()
        when (val identity = currentIdentityInternal()) {
            is FirebaseSession.Identity.Online -> "uid_${sha256Hex(identity.uid).take(32)}"
            is FirebaseSession.Identity.Demo -> "demo"
            else -> "guest"
        }
    }

    /** Cập nhật tên hiển thị cục bộ và đồng bộ tốt nhất có thể lên hồ sơ Firebase (không chặn giao dịch offline). */
    fun updateCurrentName(name: String): Boolean {
        if (name.isBlank()) return false
        val trimmed = name.trim()
        return runOnIo {
            ensureInitialized()
            when (val identity = currentIdentityInternal()) {
                is FirebaseSession.Identity.Online -> {
                    val updated = identity.copy(name = trimmed)
                    ephemeralSession = ephemeralSession.copy(firebaseUser = updated)
                    if (firebasePrefs.getBoolean(KEY_FB_REMEMBERED, false) &&
                        firebasePrefs.getString(KEY_FB_UID, null) == updated.uid
                    ) {
                        firebasePrefs.edit().putString(KEY_FB_NAME, trimmed).apply()
                    }
                    firebaseSession.switchTo(updated)
                    ioExecutor.execute { runCatching { gateway.updateDisplayName(trimmed) } }
                    true
                }
                is FirebaseSession.Identity.Demo -> {
                    val updated = database.runInTransaction(Callable {
                        accountDao.updateName(DEMO_EMAIL, trimmed, clock()) > 0
                    })
                    if (updated) {
                        firebaseSession.switchTo(FirebaseSession.Identity.Demo(trimmed))
                    }
                    updated
                }
                else -> false
            }
        }
    }

    internal fun applyBackendUserProfile(
        expectedUid: String,
        name: String,
        avatarUrl: String?,
        location: String? = null,
        role: String? = null
    ): Boolean {
        if (expectedUid.isBlank() || name.isBlank()) return false
        val trimmedName = name.trim()
        val normalizedAvatar = avatarUrl?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedLocation = location?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedRole = role?.let(::normalizeRole)
        return runOnIo {
            ensureInitialized()
            val identity = currentIdentityInternal()
            if (identity !is FirebaseSession.Identity.Online || identity.uid != expectedUid) {
                return@runOnIo false
            }
            val resolvedRole = normalizedRole ?: identity.role
            val updated = identity.copy(
                name = trimmedName,
                role = resolvedRole,
                avatarUrl = normalizedAvatar,
                location = normalizedLocation
            )
            ephemeralSession = ephemeralSession.copy(firebaseUser = updated)
            if (firebasePrefs.getBoolean(KEY_FB_REMEMBERED, false) &&
                firebasePrefs.getString(KEY_FB_UID, null) == updated.uid
            ) {
                firebasePrefs.edit()
                    .putString(KEY_FB_NAME, trimmedName)
                    .putString(KEY_FB_ROLE, resolvedRole)
                    .putString(KEY_FB_AVATAR, normalizedAvatar)
                    .putString(KEY_FB_LOCATION, normalizedLocation)
                    .apply()
            }
            firebaseSession.switchTo(updated)
            if (identity.name != trimmedName) {
                ioExecutor.execute { runCatching { gateway.updateDisplayName(trimmedName) } }
            }
            true
        }
    }

    fun logout() {
        runOnIo {
            ensureInitialized()
            gateway.signOut()
            clearPersistedFirebaseSession()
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
            ephemeralSession = EphemeralSessionState()
            firebaseSession.switchTo(FirebaseSession.Identity.SignedOut)
            onScopeChanged()
        }
    }

    private fun loginDemoInternal(password: String, remember: Boolean): AuthActionResult {
        val user = accountDao.find(DEMO_EMAIL)
            ?: return AuthActionResult.Failure("Tài khoản demo chưa sẵn sàng trên thiết bị.")
        val matches = runCatching {
            val actual = derive(password, decode(user.salt))
            MessageDigest.isEqual(actual, decode(user.passwordHash))
        }.getOrDefault(false)
        if (!matches) {
            return AuthActionResult.Failure("Email hoặc mật khẩu không chính xác.")
        }
        // Tách biệt hoàn toàn phiên demo ngoại tuyến khỏi mọi phiên Firebase trước đó.
        gateway.signOut()
        clearPersistedFirebaseSession()
        database.runInTransaction {
            val current = sessionDao.find()
            sessionDao.upsert(
                AuthSessionEntity(
                    id = AuthSessionEntity.SINGLETON_ID,
                    rememberedEmail = if (remember) DEMO_EMAIL else null,
                    pendingResetEmail = current?.pendingResetEmail,
                    resetExpiresAt = current?.resetExpiresAt ?: 0L
                )
            )
        }
        ephemeralSession = EphemeralSessionState(demoEmail = DEMO_EMAIL)
        firebaseSession.switchTo(FirebaseSession.Identity.Demo(user.name))
        onScopeChanged()
        return AuthActionResult.Success()
    }

    private fun loginFirebaseEmailInternal(
        email: String,
        password: String,
        remember: Boolean
    ): AuthActionResult {
        return when (val signIn = gateway.signInWithEmail(email, password)) {
            is GatewayResult.Failure -> AuthActionResult.Failure(signIn.message)
            is GatewayResult.Success -> completeFirebaseBackendSync(
                firebaseUser = signIn.data,
                fallbackEmail = email,
                requestedName = signIn.data.displayName,
                remember = remember
            )
        }
    }

    private fun completeFirebaseBackendSync(
        firebaseUser: FirebaseUserInfo,
        fallbackEmail: String,
        requestedName: String?,
        remember: Boolean
    ): AuthActionResult {
        val idToken = gateway.getIdTokenBlocking(firebaseUser.uid, forceRefresh = true)
        if (idToken.isNullOrBlank()) {
            abortUnconfirmedFirebaseSession()
            return AuthActionResult.Failure("Không lấy được mã xác thực Firebase. Vui lòng thử lại.")
        }
        return when (
            val sync = apiClient.loginWithFirebaseToken(
                idToken = idToken,
                name = requestedName,
                avatarUrl = null
            )
        ) {
            is TravelMateApiClient.AuthSyncResult.Locked -> {
                abortUnconfirmedFirebaseSession()
                AuthActionResult.Failure(sync.message)
            }
            is TravelMateApiClient.AuthSyncResult.Unauthorized -> {
                abortUnconfirmedFirebaseSession()
                AuthActionResult.Failure(sync.message)
            }
            is TravelMateApiClient.AuthSyncResult.Error -> {
                abortUnconfirmedFirebaseSession()
                AuthActionResult.Failure(sync.message)
            }
            is TravelMateApiClient.AuthSyncResult.Success -> {
                val user = sync.user
                if (user.uid != firebaseUser.uid) {
                    abortUnconfirmedFirebaseSession()
                    return AuthActionResult.Failure("Phiên xác thực trả về không khớp tài khoản.")
                }
                if (user.isLocked) {
                    abortUnconfirmedFirebaseSession()
                    return AuthActionResult.Failure("Tài khoản này đã bị quản trị viên khóa.")
                }
                val resolvedEmail = user.email.ifBlank { firebaseUser.email }.ifBlank { fallbackEmail }
                val resolvedName = user.name
                    .ifBlank { firebaseUser.displayName.orEmpty() }
                    .ifBlank { resolvedEmail.substringBefore('@') }
                    .ifBlank { "Bạn đồng hành" }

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
                val resolvedLocation = user.location?.trim()?.takeIf { it.isNotEmpty() }
                val resolvedAvatar = user.avatarUrl?.trim()?.takeIf { it.isNotEmpty() }
                val resolvedRole = normalizeRole(user.role)
                if (remember) {
                    persistFirebaseSession(
                        uid = user.uid,
                        email = resolvedEmail,
                        name = resolvedName,
                        role = resolvedRole,
                        avatarUrl = resolvedAvatar,
                        location = resolvedLocation
                    )
                } else {
                    clearPersistedFirebaseSession()
                }
                val identity = FirebaseSession.Identity.Online(
                    uid = user.uid,
                    email = resolvedEmail,
                    name = resolvedName,
                    role = resolvedRole,
                    avatarUrl = resolvedAvatar,
                    location = resolvedLocation
                )
                ephemeralSession = EphemeralSessionState(firebaseUser = identity)
                firebaseSession.switchTo(identity)
                onScopeChanged()
                onProfileSynced(user)
                AuthActionResult.Success()
            }
        }
    }

    private fun abortUnconfirmedFirebaseSession() {
        val hadPersisted = firebasePrefs.getBoolean(KEY_FB_REMEMBERED, false)
        val hadEphemeral = ephemeralSession.firebaseUser != null
        gateway.signOut()
        clearPersistedFirebaseSession()
        if (hadEphemeral) {
            ephemeralSession = EphemeralSessionState()
        }
        val clearedOnline = firebaseSession.clearOnlineIdentity()
        if (clearedOnline || hadEphemeral || hadPersisted) {
            onScopeChanged()
        }
    }

    private fun currentIdentityInternal(): FirebaseSession.Identity {
        val current = firebaseSession.activeIdentity()
        if (current is FirebaseSession.Identity.Online) return current
        ephemeralSession.firebaseUser?.let { online ->
            if (gateway.currentUser()?.uid == online.uid) return online
        }
        val persistedRemembered = firebasePrefs.getBoolean(KEY_FB_REMEMBERED, false)
        val persistedUid = firebasePrefs.getString(KEY_FB_UID, null)?.takeIf { it.isNotBlank() }
        if (persistedRemembered && persistedUid != null && gateway.currentUser()?.uid == persistedUid) {
            val restored = FirebaseSession.Identity.Online(
                uid = persistedUid,
                email = firebasePrefs.getString(KEY_FB_EMAIL, "").orEmpty(),
                name = firebasePrefs.getString(KEY_FB_NAME, "").orEmpty(),
                role = normalizeRole(firebasePrefs.getString(KEY_FB_ROLE, DEFAULT_ROLE)),
                avatarUrl = firebasePrefs.getString(KEY_FB_AVATAR, null)?.trim()?.takeIf { it.isNotEmpty() },
                location = firebasePrefs.getString(KEY_FB_LOCATION, null)?.trim()?.takeIf { it.isNotEmpty() }
            )
            firebaseSession.switchTo(restored)
            return restored
        }
        if (ephemeralSession.demoEmail == DEMO_EMAIL) {
            val demoName = accountDao.find(DEMO_EMAIL)?.name ?: DEMO_NAME
            return FirebaseSession.Identity.Demo(demoName)
        }
        if (sessionDao.find()?.rememberedEmail == DEMO_EMAIL) {
            val demo = accountDao.find(DEMO_EMAIL)
            if (demo != null) return FirebaseSession.Identity.Demo(demo.name)
        }
        if (ephemeralSession.guest) return FirebaseSession.Identity.Guest
        return FirebaseSession.Identity.SignedOut
    }

    private fun pendingResetEmailInternal(): String? {
        val session = sessionDao.find() ?: return null
        val pending = session.pendingResetEmail ?: return null
        if (pending != DEMO_EMAIL || clock() >= session.resetExpiresAt) return null
        return pending.takeIf { accountDao.find(it) != null }
    }

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.AUTH)
            reconcileStartupSession()
            initialized = true
        }
    }

    private fun reconcileStartupSession() {
        val rememberedFirebase = firebasePrefs.getBoolean(KEY_FB_REMEMBERED, false)
        val persistedUid = firebasePrefs.getString(KEY_FB_UID, null)?.takeIf { it.isNotBlank() }
        val sdkUser = gateway.currentUser()
        if (rememberedFirebase && persistedUid != null && sdkUser?.uid == persistedUid) {
            val restored = FirebaseSession.Identity.Online(
                uid = persistedUid,
                email = firebasePrefs.getString(KEY_FB_EMAIL, sdkUser.email).orEmpty(),
                name = firebasePrefs.getString(KEY_FB_NAME, sdkUser.displayName ?: "").orEmpty(),
                role = normalizeRole(firebasePrefs.getString(KEY_FB_ROLE, DEFAULT_ROLE)),
                avatarUrl = firebasePrefs.getString(KEY_FB_AVATAR, null)?.trim()?.takeIf { it.isNotEmpty() },
                location = firebasePrefs.getString(KEY_FB_LOCATION, null)?.trim()?.takeIf { it.isNotEmpty() }
            )
            firebaseSession.switchTo(restored)
            return
        }
        // Không giữ phiên Firebase chưa được ghi nhớ hoặc chưa được backend xác nhận sau khi khởi động lại app.
        clearPersistedFirebaseSession()
        if (sdkUser != null) {
            gateway.signOut()
        }
        val session = sessionDao.find()
        val rememberedEmail = session?.rememberedEmail
        if (rememberedEmail != null && rememberedEmail != DEMO_EMAIL) {
            database.runInTransaction {
                sessionDao.upsert(session.copy(rememberedEmail = null))
            }
            firebaseSession.switchTo(FirebaseSession.Identity.SignedOut)
            return
        }
        if (rememberedEmail == DEMO_EMAIL) {
            val demoAccount = accountDao.find(DEMO_EMAIL)
            if (demoAccount != null) {
                firebaseSession.switchTo(FirebaseSession.Identity.Demo(demoAccount.name))
                return
            }
        }
        firebaseSession.switchTo(FirebaseSession.Identity.SignedOut)
    }

    private fun persistFirebaseSession(
        uid: String,
        email: String,
        name: String,
        role: String,
        avatarUrl: String?,
        location: String?
    ) {
        firebasePrefs.edit()
            .putString(KEY_FB_UID, uid)
            .putString(KEY_FB_EMAIL, email)
            .putString(KEY_FB_NAME, name)
            .putString(KEY_FB_ROLE, role)
            .putString(KEY_FB_AVATAR, avatarUrl)
            .putString(KEY_FB_LOCATION, location)
            .putBoolean(KEY_FB_REMEMBERED, true)
            .apply()
    }

    private fun clearPersistedFirebaseSession() {
        firebasePrefs.edit().clear().apply()
    }

    private fun <T> runOnIo(block: () -> T): T {
        if (inAuthIoThread.get() == true) return block()
        return ioExecutor.submit(Callable {
            inAuthIoThread.set(true)
            try {
                block()
            } finally {
                inAuthIoThread.set(false)
            }
        }).get()
    }

    private fun normalize(email: String): String = email.trim().lowercase(Locale.ROOT)

    private fun normalizeRole(role: String?): String =
        role?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_ROLE

    private fun isValidEmailFormat(email: String): Boolean {
        if (email.isBlank()) return false
        val pattern = Patterns.EMAIL_ADDRESS
        return if (pattern != null) pattern.matcher(email).matches() else FALLBACK_EMAIL_REGEX.matches(email)
    }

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

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEMO_NAME = "Minh"
        const val DEMO_EMAIL = "minh@travelmate.demo"
        const val DEMO_PASSWORD = "TravelMate123"
        const val RESET_EXPIRY_MS = 600_000L

        // PBKDF2WithHmacSHA1(DEMO_PASSWORD, salt 16 byte này, 120_000 vòng lặp, 256 bit).
        // Cặp giá trị cố định này CHỈ dành cho tài khoản demo ngoại tuyến minh@travelmate.demo.
        internal const val DEMO_SALT = "//Qs8O5BlzTji6ekz1zztA=="
        internal const val DEMO_HASH = "lHQQ9KPgkfzX0WgT/vUplnRxOjGxulu33sfr1QmtwB4="

        private const val SALT_BYTES = 16
        private const val PBKDF2_ITERATIONS = 120_000
        private const val PBKDF2_KEY_BITS = 256
        private const val PREFS_FIREBASE_SESSION = "travelmate_firebase_session"
        private const val KEY_FB_UID = "uid"
        private const val KEY_FB_EMAIL = "email"
        private const val KEY_FB_NAME = "name"
        private const val KEY_FB_ROLE = "role"
        private const val KEY_FB_AVATAR = "avatar_url"
        private const val KEY_FB_LOCATION = "location"
        private const val KEY_FB_REMEMBERED = "remembered"
        private const val DEFAULT_ROLE = "user"
        private const val ADMIN_ROLE = "admin"
        private val FALLBACK_EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
        private val inAuthIoThread = ThreadLocal<Boolean>()
        private val fallbackAuthExecutor: ExecutorService by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "travelmate-auth-io-fallback").apply { isDaemon = true }
            }
        }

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

        private fun resolveAuthDatabase(appContext: Context): TravelMateDatabase =
            (appContext as? TravelMateApplication)?.container?.authDatabase
                ?: TravelMateDatabase.getInstance(appContext)

        private fun resolveAuthImporter(appContext: Context): LegacyPreferencesImporter =
            (appContext as? TravelMateApplication)?.container?.authLegacyImporter
                ?: LegacyPreferencesImporter(appContext, TravelMateDatabase.getInstance(appContext))
    }
}
