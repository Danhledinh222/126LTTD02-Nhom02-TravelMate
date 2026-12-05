package com.example.travelmate.ui.destination

import android.content.Context
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip

/** Thao tác cập nhật dùng chung cho CTA ở trang chi tiết, hỗ trợ phiên demo debug và phiên Firebase bất đồng bộ. */
class PlaceTripActions(context: Context) {
    private val tripRepository = TripRepository.from(context.applicationContext)

    enum class Result { ADDED, DUPLICATE, MISSING, PAST, INVALID }

    data class Outcome(val result: Result, val message: String? = null)

    fun contains(trip: ManualTrip, spec: DestinationSpec): Boolean = trip.stops.any {
        it.stablePlaceId == spec.id
    }

    fun contains(trip: ManualTrip, place: CatalogPlace): Boolean = trip.stops.any { it.placeId == place.savedStateId }

    fun addAsync(
        tripId: String,
        spec: DestinationSpec,
        day: Int,
        onResult: (Outcome) -> Unit
    ) {
        val stop = spec.toTripStop().copy(day = day)
        tripRepository.addStopAsync(tripId, stop, { contains(it, spec) }) { res ->
            onResult(Outcome(mapStatus(res.status), res.errorMessage))
        }
    }

    fun addAsync(
        tripId: String,
        place: CatalogPlace,
        day: Int,
        onResult: (Outcome) -> Unit
    ) {
        val stop = place.toTripStop().copy(day = day)
        stop.catalogTripIdError()?.let { message ->
            onResult(Outcome(Result.INVALID, message))
            return
        }
        tripRepository.addStopAsync(tripId, stop, { contains(it, place) }) { res ->
            onResult(Outcome(mapStatus(res.status), res.errorMessage))
        }
    }

    private fun mapStatus(status: TripRepository.AddStopStatus): Result = when (status) {
        TripRepository.AddStopStatus.ADDED -> Result.ADDED
        TripRepository.AddStopStatus.DUPLICATE -> Result.DUPLICATE
        TripRepository.AddStopStatus.MISSING -> Result.MISSING
        TripRepository.AddStopStatus.PAST -> Result.PAST
        TripRepository.AddStopStatus.INVALID -> Result.INVALID
    }
}
