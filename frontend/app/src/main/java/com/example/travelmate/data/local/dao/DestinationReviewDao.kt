package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.DestinationReviewEntity

/** Truy cập đánh giá cá nhân của từng địa điểm trong Room. */
@Dao
interface DestinationReviewDao {
    @Query("SELECT * FROM destination_reviews WHERE destinationId = :destinationId LIMIT 1")
    fun find(destinationId: String): DestinationReviewEntity?

    @Query("SELECT * FROM destination_reviews ORDER BY destinationId ASC")
    fun getAll(): List<DestinationReviewEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(review: DestinationReviewEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(reviews: List<DestinationReviewEntity>)
}
