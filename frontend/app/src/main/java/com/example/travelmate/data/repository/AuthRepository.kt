package com.example.travelmate.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Patterns
import androidx.annotation.VisibleForTesting
import com.example.travelmate.BuildConfig
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.remote.AndroidFirebaseAuthGateway
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseUserInfo
import com.example.travelmate.data.remote.GatewayResult
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.domain.validation.AuthValidation
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Kết quả chi tiết cho các thao tác xác thực phục vụ hiển thị thông báo tiếng Việt trên UI. */
sealed interface AuthActionResult {
    data class Success(val message: String? = null) : AuthActionResult
    data class Failure(val message: String) : AuthActionResult
}

/**
 * Nguồn dữ liệu xác thực thống nhất cho Firebase Auth, đăng nhập Google (Credential Manager)
 * và đồng bộ backend POST /api/auth/login.
 */
class AuthRepository internal constructor(
    context: Context,
    private val ioExecutor: ExecutorService,
    private val apiClient: TravelMateApiClient,
    private val gateway: AuthGateway = AndroidFirebaseAuthGateway(context.applicationContext),
    private val onScopeChanged: () -> Unit = {},
    private val onProfileSynced: (TravelMateApiClient.BackendUser) -> Unit = {}
) {
    constructor(context: Context) : this(
        context = context.applicationContext,
        ioExecutor = fallbackAuthExecutor,
        apiClient = TravelMateApiClient.from(context.applicationContext)
    )

    private val appContext = context.applicationContext
    private val firebasePrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_FIREBASE_SESSION, Context.MODE_PRIVATE)
    }

    val firebaseSession: FirebaseSession = FirebaseSession(gateway)

    @Volatile
    private var initialized = false
    private val initLock = Any()

    @Volatile
    private var debugSessionAccount: DebugTestAccount? = null

    fun login(email: String, password: String, remember: Boolean): Boolean =
        loginWithResult(email, password, remember) is AuthActionResult.Success

    fun loginWithResult(email: String, password: String, remember: Boolean): AuthActionResult {
        val key = normalize(email)
        if (key.isBlank() || password.isEmpty()) {
            return AuthActionResult.Failure("Vui lòng nhập email và mật khẩu.")
        }
        return runOnIo {
            ensureInitialized()
            val debugAccount = activeDebugTestAccount()
            if (debugAccount != null && key == normalize(debugAccount.email)) {
                loginDebugTestAccountInternal(debugAccount, password)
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
            when (val result = gateway.sendPasswordResetEmail(key)) {
                is GatewayResult.Success -> AuthActionResult.Success()
                is GatewayResult.Failure -> AuthActionResult.Failure(result.message)
            }
        }
    }

    /** Trả về UID Firebase đã được backend xác nhận, hoặc null khi chưa đăng nhập Firebase. */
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
            is FirebaseSession.Identity.Demo -> debugSessionAccount?.email?.let(::normalize)
            else -> null
        }
    }

    fun currentName(): String? = runOnIo {
        ensureInitialized()
        when (val identity = currentIdentityInternal()) {
            is FirebaseSession.Identity.Online -> identity.name
            is FirebaseSession.Identity.Demo -> identity.name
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
            identity.role == ADMIN_ROLE
    }

    fun isSignedIn(): Boolean = when (readyIdentity()) {
        is FirebaseSession.Identity.Online, is FirebaseSession.Identity.Demo -> true
        FirebaseSession.Identity.SignedOut -> false
    }

    internal fun activeStorageScopeKey(): String = TripScope.key(readyIdentity())

    private fun readyIdentity(): FirebaseSession.Identity =
        if (initialized) currentIdentityInternal() else runOnIo {
            ensureInitialized()
            currentIdentityInternal()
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
                    firebaseSession.switchTo(FirebaseSession.Identity.Demo(trimmed))
                    true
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
            debugSessionAccount = null
            firebaseSession.switchTo(FirebaseSession.Identity.SignedOut)
            onScopeChanged()
        }
    }

    private fun loginDebugTestAccountInternal(account: DebugTestAccount, password: String): AuthActionResult {
        val matches = MessageDigest.isEqual(
            password.toByteArray(Charsets.UTF_8),
            account.password.toByteArray(Charsets.UTF_8)
        )
        if (!matches) {
            return AuthActionResult.Failure("Email hoặc mật khẩu không chính xác.")
        }
        // The instrumentation session stays in memory even when Remember me is checked.
        gateway.signOut()
        clearPersistedFirebaseSession()
        debugSessionAccount = account
        firebaseSession.switchTo(FirebaseSession.Identity.Demo(account.name.trim()))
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

                debugSessionAccount = null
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
                firebaseSession.switchTo(identity)
                onScopeChanged()
                onProfileSynced(user)
                AuthActionResult.Success()
            }
        }
    }

    private fun abortUnconfirmedFirebaseSession() {
        val hadPersisted = firebasePrefs.getBoolean(KEY_FB_REMEMBERED, false)
        gateway.signOut()
        clearPersistedFirebaseSession()
        val clearedOnline = firebaseSession.clearOnlineIdentity()
        if (clearedOnline || hadPersisted) {
            onScopeChanged()
        }
    }

    private fun currentIdentityInternal(): FirebaseSession.Identity {
        val identity = firebaseSession.activeIdentity()
        return if (identity is FirebaseSession.Identity.Demo && !hasDebugSession()) {
            FirebaseSession.Identity.SignedOut
        } else {
            identity
        }
    }

    private fun hasDebugSession(): Boolean {
        val account = activeDebugTestAccount() ?: return false
        return debugSessionAccount === account
    }

    private fun activeDebugTestAccount(): DebugTestAccount? =
        if (BuildConfig.DEBUG) debugTestAccount?.takeIf {
            it.email.isNotBlank() && it.password.isNotEmpty() && it.name.isNotBlank()
        } else null

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            reconcileStartupSession()
            initialized = true
        }
    }

    private fun reconcileStartupSession() {
        val rememberedFirebase = firebasePrefs.getBoolean(KEY_FB_REMEMBERED, false)
        val persistedUid = firebasePrefs.getString(KEY_FB_UID, null)?.takeIf { it.isNotBlank() }
        val sdkUser = gateway.currentUser()
        if (rememberedFirebase && persistedUid != null && sdkUser?.uid == persistedUid && !sdkUser.isAnonymous) {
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
        // Only confirmed Firebase sessions can be restored. Ignore legacy local session rows.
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
        if (role == ADMIN_ROLE) ADMIN_ROLE else DEFAULT_ROLE

    private fun isValidEmailFormat(email: String): Boolean {
        if (email.isBlank()) return false
        val pattern = Patterns.EMAIL_ADDRESS
        return if (pattern != null) pattern.matcher(email).matches() else FALLBACK_EMAIL_REGEX.matches(email)
    }

    @VisibleForTesting
    internal class DebugTestAccount(
        val email: String,
        val password: String,
        val name: String
    )

    companion object {
        @VisibleForTesting
        @Volatile
        internal var debugTestAccount: DebugTestAccount? = null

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
    }
}
