package com.example.travelmate.domain.validation

/** Quy tắc mật khẩu dùng chung cho đăng ký và khôi phục trong bản demo cục bộ. */
internal object     AuthValidation {
    fun validPassword(password: String): Boolean =
        password.length >= 8 && password.any { it.isLetter() } && password.any { it.isDigit() }
}
