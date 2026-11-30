package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Điểm dừng thuộc một chuyến đi cụ thể, dùng khóa chính ghép (tripId, id)
 * vì nhiều chuyến đi khác nhau có thể dùng lại cùng mã điểm dừng mẫu.
 */
@Entity(
    tableName = "trip_stops",
    primaryKeys = ["tripId", "id"],
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId")]
)
data class TripStopEntity(
    val tripId: String,
    val id: String,
    val position: Int,
    val title: String,
    val category: String,
    val imageRes: Int,
    val imageName: String?,
    val cost: Long,
    val day: Int,
    val time: String,
    val description: String,
    val placeId: String?,
    val latitude: Double? = null,
    val longitude: Double? = null
)
