package com.example.travelmate.data.repository
import com.example.travelmate.domain.model.DestinationSpec

import com.example.travelmate.data.local.seed.DestinationCatalog
import android.content.Context
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.domain.model.TripStop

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
        val tripRepository = TripRepository.from(context)
        val visitedIds = TripHistoryData.review(context, trip).visitedStops.map { it.id }.toSet()
        val visitDates = if (visitedIds.isNotEmpty()) tripRepository.visitDates(trip.id) else emptyMap()
        return trip.stops.map { stop ->
            val visited = stop.id in visitedIds
            val actualDate = if (visited) visitDates[stop.id]?.takeIf {
                TripDates.parse(it) != null && it >= trip.startDate && it <= (trip.endedOn ?: trip.endDate)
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
