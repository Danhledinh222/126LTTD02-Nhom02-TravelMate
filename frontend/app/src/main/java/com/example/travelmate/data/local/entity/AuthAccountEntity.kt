package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Bảng xác thực cục bộ cũ, giữ lại để tương thích với cơ sở dữ liệu đã cài. */
@Entity(tableName = "auth_accounts")
data class AuthAccountEntity(
    @PrimaryKey val email: String,
    val name: String,
    val salt: String,
    val passwordHash: String,
    val updatedAt: Long
)
