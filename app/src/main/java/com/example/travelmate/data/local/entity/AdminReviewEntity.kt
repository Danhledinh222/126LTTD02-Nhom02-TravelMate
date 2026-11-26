package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Bản ghi đánh giá minh họa cho quy trình kiểm duyệt trong màn hình quản trị. */
@Entity(tableName = "admin_reviews")
data class AdminReviewEntity(
    @PrimaryKey val id: String,
    val authorName: String,
    val date: String,
    val destinationName: String,
    val rating: Int,
    val content: String,
    val status: String,
    val reportReason: String?,
    val sortOrder: Long
)
