package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Trạng thái phiên đăng nhập được ghi nhớ và yêu cầu đặt lại mật khẩu cục bộ (một dòng duy nhất). */
@Entity(tableName = "auth_sessions")
data class AuthSessionEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val rememberedEmail: String?,
    val pendingResetEmail: String?,
    val resetExpiresAt: Long
) {
    companion object {
        const val SINGLETON_ID = 0
    }
}
