package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.data.repository.AuthRepository

/** Lớp tương thích chuyển tiếp thao tác xác thực sang AuthRepository. */
class AuthStore(context: Context) {
    private val repository = AuthRepository.from(context.applicationContext)

    fun login(email: String, password: String, remember: Boolean): Boolean =
        repository.login(email, password, remember)

    fun register(name: String, email: String, password: String): Boolean =
        repository.register(name, email, password)

    fun requestReset(email: String): Boolean =
        repository.requestReset(email)

    fun currentEmail(): String? =
        repository.currentEmail()

    fun currentName(): String? =
        repository.currentName()

    fun isSignedIn(): Boolean =
        repository.isSignedIn()

    fun updateCurrentName(name: String): Boolean =
        repository.updateCurrentName(name)

    fun logout() {
        repository.logout()
    }

    companion object {
        fun validPassword(password: String): Boolean = AuthRepository.validPassword(password)
    }
}
