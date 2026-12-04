package com.example.travelmate.domain.validation

/** Quy tắc mật khẩu dùng chung khi đăng ký tài khoản TravelMate. */
internal object     AuthValidation {
    fun validPassword(password: String): Boolean =
        password.length >= 8 && password.any { it.isLetter() } && password.any { it.isDigit() }
}
