package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/** Trạng thái đã ghé thăm theo cặp (tripId, stopId); không đặt FK để giữ dữ liệu lịch sử độc lập. */
@Entity(
    tableName = "trip_visits",
    primaryKeys = ["tripId", "stopId"],
    indices = [Index("tripId")]
)
data class TripVisitEntity(
    val tripId: String,
    val stopId: String,
    val visitedDate: String?
)
