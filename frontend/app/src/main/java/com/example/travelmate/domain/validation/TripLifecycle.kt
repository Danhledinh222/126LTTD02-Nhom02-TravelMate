package com.example.travelmate.domain.validation
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
/** Quy tắc chỉ dựa trên ngày; vẫn giữ lịch trình dự kiến khi kết thúc chuyến đi sớm. */
object TripLifecycle {
    fun completionError(trip: ManualTrip, today: String): String? = when {
        TripDates.parse(today) == null || TripDates.parse(trip.startDate) == null ||
            TripDates.parse(trip.endDate) == null -> "Ngày chuyến đi không hợp lệ."
        trip.endedOn != null -> "Chuyến đi đã kết thúc."
        today < trip.startDate -> "Chỉ có thể kết thúc chuyến đi từ ngày bắt đầu."
        today > trip.endDate -> "Chuyến đi đã kết thúc theo lịch."
        else -> null
    }

    fun isPast(trip: ManualTrip, today: String) = trip.endedOn != null || trip.endDate < today

    /** Start-date order puts trips still underway before the nearest future departure. */
    fun currentOrNext(trips: List<ManualTrip>, today: String): ManualTrip? = trips.asSequence()
        .filterNot { isPast(it, today) }
        .minWithOrNull(compareBy(ManualTrip::startDate, ManualTrip::id))
}
