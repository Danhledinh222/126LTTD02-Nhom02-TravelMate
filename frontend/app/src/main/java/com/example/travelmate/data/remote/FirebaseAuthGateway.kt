package com.example.travelmate.data.remote

import android.content.Context
import com.example.travelmate.BuildConfig
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseOptions
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** Ảnh chụp tối giản của người dùng Firebase đang hoạt động. */
internal data class FirebaseUserInfo(
    val uid: String,
    val email: String,
    val displayName: String?,
    val photoUrl: String?,
    val isAnonymous: Boolean = false
)

/** Kết quả gọi thao tác Firebase Auth bất đồng bộ đã được chờ đồng bộ trên luồng nền. */
internal sealed interface GatewayResult<out T> {
    data class Success<T>(val data: T) : GatewayResult<T>
    data class Failure(val message: String, val cause: Throwable? = null) : GatewayResult<Nothing>
}

/** Giao diện trừu tượng cho Firebase Auth SDK để dễ kiểm thử đơn vị cục bộ. */
internal interface AuthGateway {
    fun isConfigured(): Boolean
    fun currentUser(): FirebaseUserInfo?
    fun signInWithEmail(email: String, password: String): GatewayResult<FirebaseUserInfo>
    fun createUserWithEmail(name: String, email: String, password: String): GatewayResult<FirebaseUserInfo>
    fun signInWithGoogleIdToken(idToken: String): GatewayResult<FirebaseUserInfo>
    fun sendPasswordResetEmail(email: String): GatewayResult<Unit>
    fun updateDisplayName(name: String): GatewayResult<Unit>
    fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): String?
    fun signOut()
}

/** Triển khai thật kết nối Firebase Auth SDK trên Android. */
internal class AndroidFirebaseAuthGateway(context: Context) : AuthGateway {
    private val appContext = context.applicationContext

    override fun isConfigured(): Boolean = ensureApp() != null

    override fun currentUser(): FirebaseUserInfo? {
        val auth = firebaseAuthOrNull() ?: return null
        return auth.currentUser?.toInfo()
    }

    override fun signInWithEmail(email: String, password: String): GatewayResult<FirebaseUserInfo> {
        val auth = firebaseAuthOrNull()
            ?: return GatewayResult.Failure(MESSAGE_NOT_CONFIGURED)
        return executeTask("Không thể đăng nhập bằng Firebase.") {
            val result = Tasks.await(
                auth.signInWithEmailAndPassword(email, password),
                TASK_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
            )
            val user = result.user?.toInfo()
                ?: return@executeTask GatewayResult.Failure("Không lấy được thông tin tài khoản Firebase.")
            GatewayResult.Success(user)
        }
    }

    override fun createUserWithEmail(
        name: String,
        email: String,
        password: String
    ): GatewayResult<FirebaseUserInfo> {
        val auth = firebaseAuthOrNull()
            ?: return GatewayResult.Failure(MESSAGE_NOT_CONFIGURED)
        return executeTask("Không thể đăng ký tài khoản Firebase.") {
            val result = Tasks.await(
                auth.createUserWithEmailAndPassword(email, password),
                TASK_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
            )
            val firebaseUser = result.user
                ?: return@executeTask GatewayResult.Failure("Không lấy được tài khoản Firebase vừa tạo.")
            val trimmedName = name.trim()
            if (trimmedName.isNotEmpty()) {
                runCatching {
                    val profile = UserProfileChangeRequest.Builder()
                        .setDisplayName(trimmedName)
                        .build()
                    Tasks.await(
                        firebaseUser.updateProfile(profile),
                        TASK_TIMEOUT_SECONDS,
                        TimeUnit.SECONDS
                    )
                }
            }
            val info = firebaseUser.toInfo().let {
                if (it.displayName.isNullOrBlank() && trimmedName.isNotEmpty()) {
                    it.copy(displayName = trimmedName)
                } else {
                    it
                }
            }
            GatewayResult.Success(info)
        }
    }

    override fun signInWithGoogleIdToken(idToken: String): GatewayResult<FirebaseUserInfo> {
        if (idToken.isBlank()) {
            return GatewayResult.Failure("Không nhận được mã xác thực Google.")
        }
        val auth = firebaseAuthOrNull()
            ?: return GatewayResult.Failure(MESSAGE_NOT_CONFIGURED)
        return executeTask("Không thể đăng nhập Google qua Firebase.") {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            val result = Tasks.await(
                auth.signInWithCredential(credential),
                TASK_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
            )
            val user = result.user?.toInfo()
                ?: return@executeTask GatewayResult.Failure("Không lấy được thông tin tài khoản Google.")
            GatewayResult.Success(user)
        }
    }

    override fun sendPasswordResetEmail(email: String): GatewayResult<Unit> {
        val auth = firebaseAuthOrNull()
            ?: return GatewayResult.Failure(MESSAGE_NOT_CONFIGURED)
        return executeTask("Không thể gửi email đặt lại mật khẩu.") {
            Tasks.await(
                auth.sendPasswordResetEmail(email),
                TASK_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
            )
            GatewayResult.Success(Unit)
        }
    }

    override fun updateDisplayName(name: String): GatewayResult<Unit> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return GatewayResult.Failure("Tên hiển thị không hợp lệ.")
        val auth = firebaseAuthOrNull() ?: return GatewayResult.Failure(MESSAGE_NOT_CONFIGURED)
        val user = auth.currentUser ?: return GatewayResult.Failure("Chưa có phiên Firebase đang hoạt động.")
        return executeTask("Không thể cập nhật tên trên Firebase.") {
            val profile = UserProfileChangeRequest.Builder()
                .setDisplayName(trimmed)
                .build()
            Tasks.await(
                user.updateProfile(profile),
                TASK_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
            )
            GatewayResult.Success(Unit)
        }
    }

    override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): String? {
        if (expectedUid.isBlank()) return null
        val auth = firebaseAuthOrNull() ?: return null
        val user = auth.currentUser ?: return null
        if (user.isAnonymous || user.uid != expectedUid) return null
        return try {
            val tokenResult = Tasks.await(
                user.getIdToken(forceRefresh),
                TASK_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
            )
            val current = auth.currentUser
            tokenResult.token?.takeIf {
                it.isNotBlank() && current != null && current.uid == expectedUid && !current.isAnonymous
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun signOut() {
        runCatching { firebaseAuthOrNull()?.signOut() }
    }

    private fun firebaseAuthOrNull(): FirebaseAuth? {
        val app = ensureApp() ?: return null
        return runCatching { FirebaseAuth.getInstance(app) }.getOrNull()
    }

    private fun ensureApp(): FirebaseApp? {
        synchronized(initLock) {
            val existing = runCatching { FirebaseApp.getApps(appContext) }.getOrDefault(emptyList())
            if (existing.isNotEmpty()) {
                return runCatching { FirebaseApp.getInstance() }.getOrElse { existing.firstOrNull() }
            }
            val apiKey = BuildConfig.FIREBASE_API_KEY.trim()
            val appId = BuildConfig.FIREBASE_APP_ID.trim()
            val projectId = BuildConfig.FIREBASE_PROJECT_ID.trim()
            if (apiKey.isEmpty() || appId.isEmpty() || projectId.isEmpty()) {
                return null
            }
            val options = FirebaseOptions.Builder()
                .setProjectId(projectId)
                .setApiKey(apiKey)
                .setApplicationId(appId)
                .build()
            return runCatching { FirebaseApp.initializeApp(appContext, options) }.getOrNull()
        }
    }

    private inline fun <T> executeTask(
        fallbackMessage: String,
        block: () -> GatewayResult<T>
    ): GatewayResult<T> = try {
        block()
    } catch (e: ExecutionException) {
        val rootCause = e.cause ?: e
        GatewayResult.Failure(mapFirebaseException(rootCause, fallbackMessage), rootCause)
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        GatewayResult.Failure("Yêu cầu xác thực đã bị hủy.", e)
    } catch (e: Exception) {
        GatewayResult.Failure(mapFirebaseException(e, fallbackMessage), e)
    }

    private fun FirebaseUser.toInfo(): FirebaseUserInfo = FirebaseUserInfo(
        uid = uid,
        email = email.orEmpty().trim(),
        displayName = displayName?.trim()?.takeIf { it.isNotEmpty() },
        photoUrl = photoUrl?.toString()?.trim()?.takeIf { it.isNotEmpty() },
        isAnonymous = isAnonymous
    )

    companion object {
        private const val TASK_TIMEOUT_SECONDS = 20L
        private const val MESSAGE_NOT_CONFIGURED =
            "Chưa cấu hình Firebase (thiếu google-services.json hoặc khóa công khai trong local.properties)."
        private val initLock = Any()

        /** Đọc Google Web Client ID từ BuildConfig hoặc tài nguyên default_web_client_id do google-services sinh ra. */
        fun resolveGoogleWebClientId(context: Context): String? {
            val fromConfig = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
            if (fromConfig.isNotEmpty()) return fromConfig
            val appContext = context.applicationContext
            @Suppress("DiscouragedApi")
            val resId = appContext.resources.getIdentifier(
                "default_web_client_id",
                "string",
                appContext.packageName
            )
            if (resId == 0) return null
            return runCatching { appContext.getString(resId).trim() }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
        }

        internal fun mapFirebaseException(error: Throwable, fallback: String): String {
            return when (error) {
                is FirebaseNetworkException ->
                    "Không có kết nối mạng. Vui lòng kiểm tra Internet rồi thử lại."
                is FirebaseTooManyRequestsException ->
                    "Bạn đã thao tác quá nhiều lần. Vui lòng thử lại sau ít phút."
                is FirebaseAuthWeakPasswordException ->
                    "Mật khẩu quá yếu. Vui lòng chọn mật khẩu mạnh hơn."
                is FirebaseAuthUserCollisionException ->
                    "Email này đã được đăng ký. Vui lòng dùng email khác hoặc đăng nhập."
                is FirebaseAuthInvalidUserException -> when (error.errorCode) {
                    "ERROR_USER_DISABLED" -> "Tài khoản Firebase này đã bị vô hiệu hóa."
                    else -> "Email hoặc mật khẩu không chính xác."
                }
                is FirebaseAuthInvalidCredentialsException -> when (error.errorCode) {
                    "ERROR_INVALID_EMAIL" -> "Địa chỉ email không hợp lệ."
                    else -> "Email hoặc mật khẩu không chính xác."
                }
                is FirebaseAuthException -> when (error.errorCode) {
                    "ERROR_INVALID_EMAIL" -> "Địa chỉ email không hợp lệ."
                    "ERROR_USER_DISABLED" -> "Tài khoản Firebase này đã bị vô hiệu hóa."
                    "ERROR_EMAIL_ALREADY_IN_USE" -> "Email này đã được đăng ký. Vui lòng đăng nhập."
                    "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_USER_NOT_FOUND" ->
                        "Email hoặc mật khẩu không chính xác."
                    "ERROR_OPERATION_NOT_ALLOWED" ->
                        "Phương thức đăng nhập này chưa được bật trên Firebase."
                    "ERROR_TOO_MANY_REQUESTS" ->
                        "Bạn đã thao tác quá nhiều lần. Vui lòng thử lại sau ít phút."
                    else -> fallback
                }
                else -> fallback
            }
        }
    }
}
