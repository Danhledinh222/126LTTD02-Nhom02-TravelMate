package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.travelmate.data.local.entity.WeatherCacheEntity

/** Truy cập và dọn dẹp cache dữ liệu thời tiết thô trong Room. */
@Dao
interface WeatherCacheDao {
    @Query("SELECT * FROM weather_cache WHERE coordinateKey = :coordinateKey LIMIT 1")
    fun find(coordinateKey: String): WeatherCacheEntity?

    @Query("SELECT * FROM weather_cache ORDER BY fetchedAt DESC, coordinateKey ASC")
    fun getAll(): List<WeatherCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entry: WeatherCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(entries: List<WeatherCacheEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIfAbsent(entries: List<WeatherCacheEntity>)

    @Query(
        "DELETE FROM weather_cache WHERE coordinateKey != :keepKey " +
            "AND (fetchedAt <= 0 OR fetchedAt > :referenceNow OR :referenceNow - fetchedAt > :maxAgeMs)"
    )
    fun deleteExpiredOthers(keepKey: String, referenceNow: Long, maxAgeMs: Long)

    @Query(
        "DELETE FROM weather_cache WHERE coordinateKey != :keepKey " +
            "AND coordinateKey NOT IN (" +
            "SELECT coordinateKey FROM weather_cache WHERE coordinateKey != :keepKey " +
            "ORDER BY fetchedAt DESC, coordinateKey ASC LIMIT :maxOthers" +
            ")"
    )
    fun trimOthers(keepKey: String, maxOthers: Int)

    @Transaction
    fun saveAndEvict(entry: WeatherCacheEntity, maxEntries: Int, maxAgeMs: Long) {
        upsert(entry)
        deleteExpiredOthers(entry.coordinateKey, entry.fetchedAt, maxAgeMs)
        trimOthers(entry.coordinateKey, (maxEntries - 1).coerceAtLeast(0))
    }
}
