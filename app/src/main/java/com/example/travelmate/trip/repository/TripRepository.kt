package com.example.travelmate.trip.repository
import com.example.travelmate.trip.data.store.TripStore

import android.content.Context
import com.example.travelmate.profile.data.TravelLibrary
import com.example.travelmate.profile.model.TravelPlace
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.validation.TripLifecycle

/** Ảnh chụp dữ liệu các tập hợp chuyến đi và mục yêu thích đã lưu cho bảng tổng quan chuyến đi. */
class TripRepository(context: Context) {
    private val appContext = context.applicationContext

    data class Dashboard(
        val trips: List<ManualTrip>,
        val upcoming: List<ManualTrip>,
        val past: List<ManualTrip>,
        val planning: List<ManualTrip>,
        val saved: List<TravelPlace>
    )

    fun storedTripIds(): Set<String> = TripStore(appContext).all().mapTo(mutableSetOf()) { it.id }

    fun dashboard(today: String): Dashboard {
        val trips = TripData.all(appContext)
        val upcoming = trips.filterNot { TripLifecycle.isPast(it, today) }
        return Dashboard(
            trips = trips,
            upcoming = upcoming,
            past = trips.filter { TripLifecycle.isPast(it, today) },
            planning = upcoming.filter(TripData::isPlanning),
            saved = TravelLibrary(appContext).saved()
        )
    }
}
