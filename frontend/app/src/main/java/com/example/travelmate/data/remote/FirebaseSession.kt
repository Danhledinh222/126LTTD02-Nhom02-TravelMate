package com.example.travelmate.data.remote

import android.content.Context
import android.os.Looper
import com.example.travelmate.data.repository.AuthRepository

/** Chỉ cấp token cho đúng UID Firebase đã được backend xác nhận. */
class FirebaseSession internal constructor(
    private val gateway: AuthGateway,
    private val isMainThread: () -> Boolean = {
        val main = Looper.getMainLooper()
        main != null && Looper.myLooper() == main
    }
) {
    internal sealed interface Identity {
        object SignedOut : Identity
        object Guest : Identity
        data class Demo(val name: String) : Identity
        data class Online(
            val uid: String,
            val email: String,
            val name: String,
            val role: String = DEFAULT_ROLE,
            val avatarUrl: String? = null,
            val location: String? = null
        ) : Identity
    }

    @Volatile
    private var identity: Identity = Identity.SignedOut

    internal fun activeIdentity(): Identity {
        val snapshot = identity
        if (snapshot is Identity.Online) {
            val user = gateway.currentUser()
            if (user == null || user.isAnonymous || user.uid != snapshot.uid) return Identity.SignedOut
        }
        return if (identity === snapshot) snapshot else Identity.SignedOut
    }

    internal fun switchTo(next: Identity) {
        identity = next
    }

    /** Xóa phiên đã xác nhận kể cả khi Firebase SDK vừa chuyển sang UID khác. */
    internal fun clearOnlineIdentity(): Boolean {
        if (identity !is Identity.Online) return false
        identity = Identity.SignedOut
        return true
    }

    fun currentUid(): String? = (activeIdentity() as? Identity.Online)?.uid

    /** Chạy trên luồng nền. Kiểm tra lại phiên sau khi SDK trả token để loại yêu cầu đang chờ lúc đăng xuất. */
    fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean = false): String? {
        check(!isMainThread()) { "Không được lấy Firebase ID token trên luồng giao diện." }
        val snapshot = activeIdentity() as? Identity.Online ?: return null
        if (snapshot.uid != expectedUid) return null
        val token = gateway.getIdTokenBlocking(expectedUid, forceRefresh)
        return token?.takeIf { it.isNotBlank() && activeIdentity() === snapshot }
    }

    companion object {
        internal const val DEFAULT_ROLE = "user"
        fun from(context: Context): FirebaseSession = AuthRepository.from(context).firebaseSession
    }
}
