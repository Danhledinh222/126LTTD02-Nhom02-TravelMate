package com.example.travelmate.data.local.preferences
import android.content.Context
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.data.repository.TripRepository

/** Lớp tương thích cho trạng thái ghé thăm điểm dừng, ủy quyền sang Room qua TripRepository. */
object TripVisited {
    fun visitedIds(context: Context, tripId: String): Set<String> =
        TripRepository.from(context).visitedIds(tripId)

    /** Ngày ghé thăm thực tế theo chuẩn ISO, tách biệt với chi phí (một lần ghé thăm không nhất thiết có khoản thanh toán). */
    fun visitedDate(context: Context, tripId: String, stopId: String): String? =
        TripRepository.from(context).visitedDate(tripId, stopId)

    fun markVisited(context: Context, tripId: String, stopId: String, visited: Boolean, date: String? = null) =
        TripRepository.from(context).markVisited(tripId, stopId, visited, date)

    fun count(context: Context, tripId: String): Int =
        TripRepository.from(context).visitCount(tripId)
}

/** Việc đã ghé thăm/có nhật ký được xác định từ Room, không dựa vào các cờ giữ chỗ cũ. */
object TripJournals {
    fun hasJournal(context: Context, tripId: String): Boolean =
        JournalRepository.from(context).hasEntries(tripId)
}
