package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Đánh dấu đã khởi tạo dữ liệu mẫu quản trị để không tự nạp lại khi quản trị viên xóa hết dữ liệu. */
@Entity(tableName = "admin_seed_marker")
data class AdminSeedMarkerEntity(
    @PrimaryKey val id: String,
    val seededAt: Long
)
