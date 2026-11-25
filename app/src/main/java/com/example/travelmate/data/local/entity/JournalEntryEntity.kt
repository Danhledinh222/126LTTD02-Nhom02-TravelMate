package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * Bài nhật ký theo cặp định danh nguyên bản (tripId, id).
 * Không đặt FK sang trips hoặc trip_stops để giữ nguyên bài viết mồ côi và stopId cũ.
 */
@Entity(
    tableName = "journal_entries",
    primaryKeys = ["tripId", "id"],
    indices = [Index("tripId"), Index(value = ["tripId", "experienceDate", "createdAt"])]
)
data class JournalEntryEntity(
    val tripId: String,
    val id: String,
    val experienceDate: String,
    val emotion: String,
    val title: String,
    val body: String,
    val photosJson: String,
    val isDraft: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val stopId: String?
)
