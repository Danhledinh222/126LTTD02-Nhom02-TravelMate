package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.LocalPlaceEntity

/** Truy cập địa điểm tùy chỉnh của người dùng trong Room. */
@Dao
interface LocalPlaceDao {
    @Query("SELECT * FROM local_places")
    fun getAll(): List<LocalPlaceEntity>

    @Query("SELECT * FROM local_places WHERE id = :id LIMIT 1")
    fun find(id: String): LocalPlaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(place: LocalPlaceEntity)

    /** Repair previously skipped legacy IDs without replacing a newer Room record. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertMissing(places: List<LocalPlaceEntity>)
}
