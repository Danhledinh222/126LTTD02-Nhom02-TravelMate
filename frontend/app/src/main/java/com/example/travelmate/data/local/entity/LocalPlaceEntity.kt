package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Siêu dữ liệu địa điểm do người dùng tự tạo trong lịch trình. */
@Entity(tableName = "local_places")
data class LocalPlaceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val imageRes: Int,
    val imageName: String?,
    val description: String,
    val category: String,
    val area: String,
    val areaId: String?,
    val budget: String,
    val time: String,
    val mapFeature: String,
    val regionBadge: String,
    val locationTitle: String,
    val locationSubtitle: String,
    val latitude: Double?,
    val longitude: Double?,
    val imageUrl: String? = null
)
