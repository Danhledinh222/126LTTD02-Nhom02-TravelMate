package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Đánh giá cá nhân của người dùng cho từng địa điểm, lưu cục bộ trên thiết bị. */
@Entity(tableName = "destination_reviews")
data class DestinationReviewEntity(
    @PrimaryKey val destinationId: String,
    val stars: Int,
    val text: String,
    val timestamp: Long
)
