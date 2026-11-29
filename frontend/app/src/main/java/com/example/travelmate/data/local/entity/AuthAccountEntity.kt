package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Tài khoản demo cục bộ; không lưu mật khẩu dạng văn bản. */
@Entity(tableName = "auth_accounts")
data class AuthAccountEntity(
    @PrimaryKey val email: String,
    val name: String,
    val salt: String,
    val passwordHash: String,
    val updatedAt: Long
)
