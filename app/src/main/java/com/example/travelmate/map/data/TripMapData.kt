package com.example.travelmate.map.data
import com.example.travelmate.destination.model.DestinationSpec

import com.example.travelmate.destination.data.DestinationCatalog
import android.content.Context
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.util.TripDates
import com.example.travelmate.trip.repository.TripHistoryData
import com.example.travelmate.trip.model.TripStop
import com.example.travelmate.trip.data.store.TripVisited

/** Lượt ghé thăm đã ghi nhận khác với lịch trình dự kiến; thao tác trên bản đồ không ghi nhận lượt ghé thăm. */
object TripMapData {
    data class Stop(
        val stop: TripStop,
        val spec: DestinationSpec,
        val day: Int,
        val date: String,
        val visited: Boolean
    )

    fun stops(context: Context, trip: ManualTrip, visitedOnly: Boolean, selectedDay: Int = -1): List<Stop> {
        val visitedIds = TripHistoryData.review(context, trip).visitedStops.map { it.id }.toSet()
        return trip.stops.map { stop ->
            val visited = stop.id in visitedIds
            val actualDate = if (visited) TripVisited.visitedDate(context, trip.id, stop.id)?.takeIf {
                it >= trip.startDate && it <= (trip.endedOn ?: trip.endDate)
            } else null
            // Bản ghi ghé thăm cũ và bản xem trước dữ liệu mẫu không có ngày ghi nhận: giữ nguyên ngày trong lịch trình.
            val date = actualDate ?: TripDates.plus(trip.startDate, stop.day)
            val day = if (actualDate != null && actualDate >= trip.startDate) {
                TripDates.days(trip.startDate, actualDate) - 1
            } else stop.day
            Stop(stop, DestinationCatalog.resolveStop(trip, stop), day, date, visited)
        }.filter { (!visitedOnly || it.visited) && (selectedDay < 0 || it.day == selectedDay) }
            .sortedWith(compareBy<Stop> { it.day }.thenBy { it.stop.time }.thenBy { it.stop.id })
    }

    fun dayCount(context: Context, trip: ManualTrip): Int = maxOf(
        TripDates.days(trip.startDate, trip.endDate),
        (stops(context, trip, visitedOnly = true).maxOfOrNull { it.day } ?: -1) + 1
    )
}
