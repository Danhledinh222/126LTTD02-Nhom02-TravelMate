package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.LegacyImportEntity

/** Đọc và ghi mốc hoàn tất nhập dữ liệu từ SharedPreferences ngay trong transaction của Room. */
@Dao
internal interface LegacyImportDao {
    @Query("SELECT * FROM legacy_imports WHERE source = :source LIMIT 1")
    fun find(source: String): LegacyImportEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(record: LegacyImportEntity)
}
