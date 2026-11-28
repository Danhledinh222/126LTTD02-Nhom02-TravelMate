package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * Khoản chi tiêu gắn với một chuyến đi qua (tripId, id).
 * Không đặt CASCADE FK sang trips/trip_stops để giữ lịch sử chi tiêu khi chuyến đi hoặc điểm dừng thay đổi.
 */
@Entity(
    tableName = "trip_expenses",
    primaryKeys = ["tripId", "id"],
    indices = [Index("tripId"), Index(value = ["tripId", "stopId"])]
)
data class TripExpenseEntity(
    val tripId: String,
    val id: String,
    val position: Int,
    val title: String,
    val amount: Long,
    val date: String,
    val stopId: String?,
    val note: String
)
