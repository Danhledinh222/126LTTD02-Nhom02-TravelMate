package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Bản ghi người dùng minh họa của khu vực quản trị, tách biệt hoàn toàn với tài khoản đăng nhập thật. */
@Entity(tableName = "admin_users")
data class AdminUserEntity(
    @PrimaryKey val id: String,
    val name: String,
    val email: String,
    val phone: String,
    val role: String,
    val status: String,
    val createdAt: String,
    val avatarLetters: String,
    val sortOrder: Long
)
