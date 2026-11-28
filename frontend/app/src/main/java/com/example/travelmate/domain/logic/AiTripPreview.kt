package com.example.travelmate.domain.logic

import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.model.TripStop

/** Chỉ là bản xem trước giao diện có kết quả cố định. Thay bằng tích hợp AI thực tế ở giai đoạn sau. */
object AiTripPreview {
    fun create(
        id: String,
        destination: TripDestination,
        catalogStops: List<TripStop>,
        start: String,
        end: String,
        budget: Long,
        people: Int,
        travelType: String,
        interests: List<String>,
        pace: String
    ): ManualTrip {
        val days = TripDates.days(start, end).coerceIn(1, 30)
        val perDay = when (pace) { "Thong thả" -> 2; "Năng động" -> 4; else -> 3 }
        val catalog = catalogStops
            .sortedByDescending { stop -> interests.any { stop.category.contains(it) } }
        // Không lặp lại một địa điểm trong danh mục chỉ để lấp đầy chuyến đi dài.
        val stops = catalog.take(days * perDay).mapIndexed { index, stop ->
            val day = (index / perDay).coerceAtMost(days - 1)
            stop.copy(id = "${id}_preview_$index", day = day,
                time = listOf("08:00", "11:00", "14:00", "17:00")[index % perDay])
        }
        return ManualTrip(id = id, name = "Khám phá ${destination.name}", destinationId = destination.id,
            destinationName = destination.name, startDate = start, endDate = end, budget = budget,
            people = people, travelType = travelType, interests = interests, pace = pace, stops = stops)
    }
}
