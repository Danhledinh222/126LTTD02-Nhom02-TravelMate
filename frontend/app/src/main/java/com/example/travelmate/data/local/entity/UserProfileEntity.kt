package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Hồ sơ cá nhân và tùy chọn cục bộ theo từng tài khoản hoặc chế độ khách. */
@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey val accountKey: String,
    val name: String?,
    val location: String?,
    val avatarUri: String?,
    val interestsJson: String?,
    val notificationsJson: String?,
    val locale: String?,
    val updatedAt: Long
)
