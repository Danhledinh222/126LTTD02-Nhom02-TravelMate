package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Bản ghi chuyến đi lưu trong Room. Trường sortOrder giữ nguyên thứ tự hiển thị mới nhất lên đầu. */
@Entity(tableName = "trips")
data class TripEntity(
    @PrimaryKey val id: String,
    val name: String,
    val destinationId: String,
    val destinationName: String,
    val startDate: String,
    val endDate: String,
    val endedOn: String?,
    val budget: Long,
    val people: Int,
    val travelType: String,
    val interestsJson: String,
    val pace: String,
    val sortOrder: Long,
    val updatedAt: Long
)
