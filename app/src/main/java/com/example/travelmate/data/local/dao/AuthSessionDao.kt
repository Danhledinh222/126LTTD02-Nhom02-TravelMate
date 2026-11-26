package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.AuthSessionEntity

/** Truy cập phiên ghi nhớ đăng nhập và yêu cầu đặt lại mật khẩu trong Room. */
@Dao
interface AuthSessionDao {
    @Query("SELECT * FROM auth_sessions WHERE id = ${AuthSessionEntity.SINGLETON_ID} LIMIT 1")
    fun find(): AuthSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(session: AuthSessionEntity)

    @Query("DELETE FROM auth_sessions")
    fun clearAll()
}
