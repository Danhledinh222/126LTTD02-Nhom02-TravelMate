package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.TripVisitEntity

/** Truy cập trạng thái và ngày ghé thăm thực tế của từng điểm dừng. */
@Dao
interface TripVisitDao {
    @Query("SELECT * FROM trip_visits WHERE tripId = :tripId")
    fun getForTrip(tripId: String): List<TripVisitEntity>

    @Query("SELECT stopId FROM trip_visits WHERE tripId = :tripId")
    fun getVisitedStopIds(tripId: String): List<String>

    @Query("SELECT visitedDate FROM trip_visits WHERE tripId = :tripId AND stopId = :stopId LIMIT 1")
    fun getVisitedDate(tripId: String, stopId: String): String?

    @Query("SELECT COUNT(*) FROM trip_visits WHERE tripId = :tripId")
    fun countForTrip(tripId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(visit: TripVisitEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(visits: List<TripVisitEntity>)

    @Query("DELETE FROM trip_visits WHERE tripId = :tripId AND stopId = :stopId")
    fun delete(tripId: String, stopId: String)
}
