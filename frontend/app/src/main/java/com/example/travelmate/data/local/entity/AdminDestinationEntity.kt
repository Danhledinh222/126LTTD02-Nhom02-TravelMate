package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Bản ghi địa điểm minh họa của màn hình quản trị trong Room; sortOrder giữ thứ tự chèn mới lên đầu. */
@Entity(tableName = "admin_destinations")
data class AdminDestinationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val city: String,
    val category: String,
    val rating: Double,
    val price: Long,
    val isFeaturedHome: Boolean,
    val description: String,
    val address: String,
    val latitude: Double?,
    val longitude: Double?,
    val imageName: String?,
    val catalogId: String?,
    val sortOrder: Long
)
