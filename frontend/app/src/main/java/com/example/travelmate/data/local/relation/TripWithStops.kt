package com.example.travelmate.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import com.example.travelmate.data.local.entity.TripEntity
import com.example.travelmate.data.local.entity.TripStopEntity

/** Quan hệ một-nhiều giữa chuyến đi và danh sách điểm dừng của chuyến đi đó. */
data class TripWithStops(
    @Embedded val trip: TripEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "tripId"
    )
    val stops: List<TripStopEntity>
)
