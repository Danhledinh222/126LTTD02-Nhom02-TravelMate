package com.example.travelmate.destination.logic
import com.example.travelmate.destination.model.DestinationSpec

import com.example.travelmate.destination.ui.toTripStop
import com.example.travelmate.explore.data.DiscoveryCatalog
import android.content.Context
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.data.local.TripCatalog
import com.example.travelmate.trip.util.TripDates
import com.example.travelmate.trip.validation.TripLifecycle
import com.example.travelmate.trip.data.store.TripStore

/** Thao tác cập nhật dùng chung cho CTA ở trang chi tiết. Đọc lại dữ liệu lưu trữ để tránh ghi đè lịch trình mới hơn. */
class PlaceTripActions(context: Context) {
    private val store = TripStore(context)
    enum class Result { ADDED, DUPLICATE, MISSING, PAST, INVALID }

    fun contains(trip: ManualTrip, spec: DestinationSpec): Boolean = trip.stops.any {
        (it.placeId ?: TripCatalog.placeId(it.title)) == spec.id ||
            DiscoveryCatalog.normalize(it.title) == DiscoveryCatalog.normalize(spec.name)
    }

    fun add(tripId: String, spec: DestinationSpec, day: Int): Result {
        val trip = store.find(tripId) ?: return Result.MISSING
        if (TripLifecycle.isPast(trip, TripDates.iso(java.util.Calendar.getInstance()))) return Result.PAST
        if (contains(trip, spec)) return Result.DUPLICATE
        if (day !in 0 until TripDates.days(trip.startDate, trip.endDate)) return Result.INVALID
        val stop = spec.toTripStop().copy(day = day)
        return if (store.save(trip.copy(stops = trip.stops + stop))) Result.ADDED else Result.INVALID
    }
}
