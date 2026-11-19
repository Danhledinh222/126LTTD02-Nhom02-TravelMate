package com.example.travelmate.trip.data.store
import com.example.travelmate.trip.repository.TripHistoryData
import com.example.travelmate.trip.util.TripDates
import android.content.Context

/** ID điểm dừng được ghi nhận rõ ràng theo từng chuyến đi. Không suy ra việc đã ghé thăm từ ngày dự kiến. */
object TripVisited {
    private const val PREFS_VISITED = "travelmate_trip_visited"

    fun visitedIds(context: Context, tripId: String): Set<String> =
        context.getSharedPreferences(PREFS_VISITED, Context.MODE_PRIVATE)
            .getStringSet("visited_$tripId", emptySet())?.toSet() ?: emptySet()

    /** Ngày ghé thăm thực tế theo chuẩn ISO, tách biệt với chi phí (một lần ghé thăm không nhất thiết có khoản thanh toán). */
    fun visitedDate(context: Context, tripId: String, stopId: String): String? =
        context.getSharedPreferences(PREFS_VISITED, Context.MODE_PRIVATE)
            .getString("date_${tripId}_$stopId", null)?.takeIf { TripDates.parse(it) != null }

    fun markVisited(context: Context, tripId: String, stopId: String, visited: Boolean, date: String? = null) {
        if (visited && date != null) require(TripDates.parse(date) != null) { "Invalid visit date: $date" }
        val current = visitedIds(context, tripId).toMutableSet()
        if (visited) current.add(stopId) else current.remove(stopId)
        val preferences = context.getSharedPreferences(PREFS_VISITED, Context.MODE_PRIVATE)
        preferences.edit().apply {
            putStringSet("visited_$tripId", current)
            if (visited) {
                putString("date_${tripId}_$stopId", date ?: visitedDate(context, tripId, stopId) ?: TripHistoryData.today())
            } else {
                remove("date_${tripId}_$stopId")
            }
        }.apply()
    }

    fun count(context: Context, tripId: String): Int = visitedIds(context, tripId).size
}

/** Việc đã ghé thăm được xác định từ bản ghi đọc được, không dựa vào các cờ giữ chỗ cũ. */
object TripJournals {
    fun hasJournal(context: Context, tripId: String): Boolean =
        com.example.travelmate.journal.data.JournalStore(context).hasEntries(tripId)
}
