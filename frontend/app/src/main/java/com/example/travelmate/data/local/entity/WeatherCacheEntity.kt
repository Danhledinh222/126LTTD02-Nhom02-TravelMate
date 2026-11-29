package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Một bản ghi cho mỗi cặp tọa độ, dùng chung mốc tải cho cả hai phản hồi. */
@Entity(tableName = "weather_cache")
data class WeatherCacheEntity(
    @PrimaryKey val coordinateKey: String,
    val currentJson: String?,
    val forecastJson: String?,
    val fetchedAt: Long
)
