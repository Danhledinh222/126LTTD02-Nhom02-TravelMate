package com.example.travelmate.ui.destination

import android.content.Context
import com.example.travelmate.data.local.seed.DiscoveryCatalog
import com.example.travelmate.data.local.seed.TripCatalog
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip

/** Thao tác cập nhật dùng chung cho CTA ở trang chi tiết, ghi điểm dừng qua TripRepository (Room). */
class PlaceTripActions(context: Context) {
    private val tripRepository = TripRepository.from(context)
    enum class Result { ADDED, DUPLICATE, MISSING, PAST, INVALID }

    fun contains(trip: ManualTrip, spec: DestinationSpec): Boolean = trip.stops.any {
        (it.placeId ?: TripCatalog.placeId(it.title)) == spec.id ||
            DiscoveryCatalog.normalize(it.title) == DiscoveryCatalog.normalize(spec.name)
    }

    fun add(tripId: String, spec: DestinationSpec, day: Int): Result {
        val stop = spec.toTripStop().copy(day = day)
        return when (tripRepository.addStop(tripId, stop) { contains(it, spec) }) {
            TripRepository.AddStopStatus.ADDED -> Result.ADDED
            TripRepository.AddStopStatus.DUPLICATE -> Result.DUPLICATE
            TripRepository.AddStopStatus.MISSING -> Result.MISSING
            TripRepository.AddStopStatus.PAST -> Result.PAST
            TripRepository.AddStopStatus.INVALID -> Result.INVALID
        }
    }
}
