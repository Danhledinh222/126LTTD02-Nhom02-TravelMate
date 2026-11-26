package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.travelmate.data.local.entity.AuthAccountEntity

/** Truy cập bảng tài khoản cục bộ trong Room. */
@Dao
interface AuthAccountDao {
    @Query("SELECT * FROM auth_accounts WHERE email = :email LIMIT 1")
    fun find(email: String): AuthAccountEntity?

    @Query("SELECT * FROM auth_accounts ORDER BY email ASC")
    fun getAll(): List<AuthAccountEntity>

    @Query("SELECT COUNT(*) FROM auth_accounts")
    fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(account: AuthAccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(accounts: List<AuthAccountEntity>)

    @Query("UPDATE auth_accounts SET name = :name, updatedAt = :updatedAt WHERE email = :email")
    fun updateName(email: String, name: String, updatedAt: Long): Int

    @Query("DELETE FROM auth_accounts")
    fun clearAll()
}
