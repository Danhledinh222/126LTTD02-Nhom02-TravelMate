package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.DestinationStateEntity

/** Truy cập trạng thái yêu thích và đã ghé thăm địa điểm trong Room. */
@Dao
interface DestinationStateDao {
    @Query("SELECT * FROM destination_states WHERE destinationId = :destinationId LIMIT 1")
    fun find(destinationId: String): DestinationStateEntity?

    @Query("SELECT destinationId FROM destination_states WHERE isFavorite = 1")
    fun getFavoriteIds(): List<String>

    @Query("SELECT destinationId FROM destination_states WHERE isVisited = 1")
    fun getVisitedIds(): List<String>

    @Query("SELECT * FROM destination_states ORDER BY destinationId ASC")
    fun getAll(): List<DestinationStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(state: DestinationStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(states: List<DestinationStateEntity>)
}
