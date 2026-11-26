package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Trạng thái yêu thích và đã ghé thăm của từng địa điểm trên thiết bị. */
@Entity(tableName = "destination_states")
data class DestinationStateEntity(
    @PrimaryKey val destinationId: String,
    val isFavorite: Boolean,
    val isVisited: Boolean,
    val updatedAt: Long
)
