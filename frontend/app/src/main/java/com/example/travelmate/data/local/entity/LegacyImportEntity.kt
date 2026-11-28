package com.example.travelmate.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Mốc nhập từ kho cũ, lưu trong cùng giao dịch với dữ liệu được nhập. */
@Entity(tableName = "legacy_imports")
internal data class LegacyImportEntity(
    @PrimaryKey val source: String,
    val importedAt: Long,
    val journalReadOnly: Boolean
)
