package com.example.travelmate.data.local.seed

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.StopCoordinates
import com.example.travelmate.domain.model.WeatherLocation

/** A forecast belongs to an explicit place, not a guessed city or another day of the trip. */
object WeatherLocations {
    fun forSpec(spec: DestinationSpec): WeatherLocation? =
        if (spec.hasExplicitCoordinates) StopCoordinates.from(spec.latitude, spec.longitude)?.let {
            WeatherLocation(it.latitude, it.longitude, spec.name)
        } else null

    fun forCatalogPlace(place: CatalogPlace): WeatherLocation? {
        if (place.id.isBlank()) return null
        val point = StopCoordinates.from(place.latitude, place.longitude)
        return WeatherLocation(point?.latitude, point?.longitude, place.name, placeId = place.id)
    }

    fun forTripDay(context: Context, trip: ManualTrip, day: Int): WeatherLocation? =
        resolveTripDay(trip, day) { id -> DestinationRepository.from(context).findLocalPlace(id) }

    internal fun resolveTripDay(trip: ManualTrip, day: Int, saved: (String) -> DestinationSpec?): WeatherLocation? {
        if (day !in 0 until TripDates.days(trip.startDate, trip.endDate)) return null
        for (stop in trip.stops.filter { it.day == day }.sortedBy { it.time }) {
            val point = stop.snapshotCoordinates
            val id = stop.stablePlaceId
            val location = when {
                point != null -> WeatherLocation(point.latitude, point.longitude, stop.title)
                id == null -> null
                id.startsWith(CatalogPlace.SAVED_STATE_PREFIX) -> id.removePrefix(CatalogPlace.SAVED_STATE_PREFIX)
                    .takeIf { it.isNotBlank() }?.let { WeatherLocation(null, null, stop.title, placeId = it) }
                else -> saved(id)?.takeIf { it.id == id }?.let(::forSpec)
            }
            if (location != null) return location.copy(
                scopeNote = "Dự báo chỉ áp dụng tại điểm dừng ${location.label}, không đại diện cho cả hành trình."
            )
        }
        return null
    }
}
