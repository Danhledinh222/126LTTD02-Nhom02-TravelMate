package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.travelmate.data.local.entity.TripExpenseEntity

/** Truy cập danh sách chi phí của từng chuyến đi trong Room. */
@Dao
interface TripExpenseDao {
    @Query("SELECT * FROM trip_expenses WHERE tripId = :tripId ORDER BY position ASC")
    fun getForTrip(tripId: String): List<TripExpenseEntity>

    @Query("SELECT * FROM trip_expenses WHERE tripId = :tripId AND id = :id LIMIT 1")
    fun findById(tripId: String, id: String): TripExpenseEntity?

    @Query("SELECT * FROM trip_expenses WHERE tripId = :tripId AND stopId = :stopId ORDER BY position ASC LIMIT 1")
    fun findForStop(tripId: String, stopId: String): TripExpenseEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM trip_expenses WHERE tripId = :tripId")
    fun maxPosition(tripId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(expense: TripExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(expenses: List<TripExpenseEntity>)

    @Query("DELETE FROM trip_expenses WHERE tripId = :tripId AND id = :id")
    fun deleteById(tripId: String, id: String)

    @Query("DELETE FROM trip_expenses WHERE tripId = :tripId AND stopId = :stopId")
    fun deleteForStop(tripId: String, stopId: String)

    @Query("DELETE FROM trip_expenses WHERE tripId = :tripId")
    fun deleteForTrip(tripId: String)

    @Transaction
    fun replaceForTrip(tripId: String, expenses: List<TripExpenseEntity>) {
        deleteForTrip(tripId)
        if (expenses.isNotEmpty()) upsertAll(expenses)
    }
}
