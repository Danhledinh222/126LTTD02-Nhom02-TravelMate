package com.example.travelmate.journal.model

import com.example.travelmate.journal.ui.*
import com.example.travelmate.journal.data.*
import com.example.travelmate.journal.util.*

/** Một bài nhật ký lưu trên thiết bị. Định danh là cặp (tripId, id) chính xác. */
data class JournalEntry(
    val id: String,
    val tripId: String,
    val experienceDate: String = "",
    val emotion: String = "",
    val title: String = "",
    val body: String = "",
    val photos: List<String> = emptyList(),
    val isDraft: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    /** Định danh chính xác của điểm dừng trong lịch trình, hoặc null với nhật ký cũ/chỉ gắn với ngày. */
    val stopId: String? = null
)
