package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.travelmate.data.local.entity.DeletedTripEntity
import com.example.travelmate.data.local.entity.TripEntity
import com.example.travelmate.data.local.entity.TripStopEntity
import com.example.travelmate.data.local.relation.TripWithStops

/** Truy cập dữ liệu chuyến đi, điểm dừng và danh sách ID chuyến mẫu đã xóa trong Room. */
@Dao
interface TripDao {
    @Transaction
    @Query("SELECT * FROM trips ORDER BY sortOrder ASC")
    fun getAllWithStops(): List<TripWithStops>

    @Transaction
    @Query("SELECT * FROM trips WHERE id = :tripId LIMIT 1")
    fun findWithStops(tripId: String): TripWithStops?

    @Query("SELECT id FROM trips ORDER BY sortOrder ASC")
    fun getAllIds(): List<String>

    @Query("SELECT MIN(sortOrder) FROM trips")
    fun minSortOrder(): Long?

    @Query("SELECT sortOrder FROM trips WHERE id = :tripId LIMIT 1")
    fun findSortOrder(tripId: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertTrip(trip: TripEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertStops(stops: List<TripStopEntity>)

    @Query("DELETE FROM trip_stops WHERE tripId = :tripId")
    fun deleteStopsForTrip(tripId: String)

    @Query("DELETE FROM trips WHERE id = :tripId")
    fun deleteTripById(tripId: String): Int

    @Query("SELECT tripId FROM deleted_trips")
    fun getDeletedTripIds(): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM deleted_trips WHERE tripId = :tripId)")
    fun isDeleted(tripId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertDeletedTrip(deleted: DeletedTripEntity)

    @Query("DELETE FROM deleted_trips WHERE tripId = :tripId")
    fun removeDeletedTrip(tripId: String)

    @Transaction
    fun saveTripWithStops(trip: TripEntity, stops: List<TripStopEntity>) {
        upsertTrip(trip)
        deleteStopsForTrip(trip.id)
        if (stops.isNotEmpty()) upsertStops(stops)
        removeDeletedTrip(trip.id)
    }

    @Transaction
    fun markDeleted(tripId: String, deletedAt: Long) {
        deleteTripById(tripId)
        upsertDeletedTrip(DeletedTripEntity(tripId = tripId, deletedAt = deletedAt))
    }
}
