package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Bản ghi danh mục quản trị lưu trong Room; sortOrder giữ thứ tự thêm mới ở cuối danh sách. */
@Entity(tableName = "admin_categories")
data class AdminCategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val iconType: String,
    val sortOrder: Long
)
