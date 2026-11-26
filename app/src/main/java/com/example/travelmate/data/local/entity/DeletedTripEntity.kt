package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Đánh dấu các chuyến đi mẫu đã bị người dùng xóa để không tự hiện lại. */
@Entity(tableName = "deleted_trips")
data class DeletedTripEntity(
    @PrimaryKey val tripId: String,
    val deletedAt: Long
)
