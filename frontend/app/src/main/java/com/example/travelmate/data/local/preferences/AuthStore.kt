package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.data.repository.AuthRepository

/** Lớp tương thích chuyển tiếp toàn bộ thao tác xác thực cục bộ sang AuthRepository (Room). */
class AuthStore(context: Context) {
    private val repository = AuthRepository.from(context.applicationContext)

    fun login(email: String, password: String, remember: Boolean): Boolean =
        repository.login(email, password, remember)

    fun register(name: String, email: String, password: String): Boolean =
        repository.register(name, email, password)

    /** Chỉ dành cho bản demo: tạo yêu cầu đặt lại cục bộ, không bao giờ gửi email. */
    fun requestReset(email: String): Boolean =
        repository.requestReset(email)

    fun resetPassword(newPassword: String): Boolean =
        repository.resetPassword(newPassword)

    fun hasPendingReset(): Boolean =
        repository.hasPendingReset()

    fun pendingResetEmail(): String? =
        repository.pendingResetEmail()

    fun enterGuest() {
        repository.enterGuest()
    }

    fun currentEmail(): String? =
        repository.currentEmail()

    fun currentName(): String? =
        repository.currentName()

    fun isSignedIn(): Boolean =
        repository.isSignedIn()

    fun isGuest(): Boolean =
        repository.isGuest()

    /** Chỉ cập nhật tên hiển thị; giữ nguyên hàm băm mật khẩu và salt hiện có. */
    fun updateCurrentName(name: String): Boolean =
        repository.updateCurrentName(name)

    fun logout() {
        repository.logout()
    }

    companion object {
        const val DEMO_NAME = AuthRepository.DEMO_NAME
        const val DEMO_EMAIL = AuthRepository.DEMO_EMAIL
        const val DEMO_PASSWORD = AuthRepository.DEMO_PASSWORD

        fun validPassword(password: String): Boolean = AuthRepository.validPassword(password)
    }
}
