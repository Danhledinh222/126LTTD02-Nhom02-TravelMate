package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.travelmate.data.local.entity.JournalEntryEntity

/** Truy cập nhật ký chuyến đi theo cặp khóa (tripId, id). */
@Dao
interface JournalDao {
    /** Giữ thứ tự lần đầu ghi, kể cả các bài nhập từ SharedPreferences. */
    @Query("SELECT * FROM journal_entries ORDER BY rowid ASC")
    fun getAll(): List<JournalEntryEntity>

    /** Bản nháp chưa có ngày đứng cuối; cùng ngày và thời điểm tạo thì giữ thứ tự ghi. */
    @Query("""
        SELECT * FROM journal_entries WHERE tripId = :tripId
        ORDER BY CASE WHEN experienceDate = '' THEN '9999-99-99' ELSE experienceDate END ASC,
                 createdAt ASC, rowid ASC
    """)
    fun getForTrip(tripId: String): List<JournalEntryEntity>

    @Query("SELECT * FROM journal_entries WHERE tripId = :tripId AND id = :id LIMIT 1")
    fun find(tripId: String, id: String): JournalEntryEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM journal_entries WHERE tripId = :tripId)")
    fun hasEntries(tripId: String): Boolean

    /** Dùng @Upsert thay REPLACE để tránh xóa rồi chèn lại (giữ rowid ổn định khi cập nhật). */
    @Upsert
    fun upsert(entry: JournalEntryEntity)

    /** Nhập hàng loạt từ bộ nhập dữ liệu cũ; rowid mới được gán tuần tự theo thứ tự truyền vào. */
    @Upsert
    fun upsertAll(entries: List<JournalEntryEntity>)

    @Query("DELETE FROM journal_entries WHERE tripId = :tripId AND id = :id")
    fun delete(tripId: String, id: String): Int
}
