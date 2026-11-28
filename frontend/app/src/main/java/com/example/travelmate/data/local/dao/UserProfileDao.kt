package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.UserProfileEntity

/** Truy cập hồ sơ người dùng trong Room. */
@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profiles WHERE accountKey = :accountKey LIMIT 1")
    fun find(accountKey: String): UserProfileEntity?

    @Query("SELECT * FROM user_profiles ORDER BY accountKey ASC")
    fun getAll(): List<UserProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(profile: UserProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(profiles: List<UserProfileEntity>)
}
