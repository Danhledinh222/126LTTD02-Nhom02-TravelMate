package com.example.travelmate.core.result

/** Kết quả xử lý chuẩn cho tầng dữ liệu và miền nghiệp vụ. */
sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(val message: String, val cause: Throwable? = null) : AppResult<Nothing>
}
