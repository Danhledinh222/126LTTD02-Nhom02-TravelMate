package com.example.travelmate.profile.data
import com.example.travelmate.destination.model.DestinationSpec

import com.example.travelmate.destination.data.DestinationCatalog
import com.example.travelmate.destination.data.DestinationLocalData
import com.example.travelmate.destination.ui.DestinationDetailActivity
import com.example.travelmate.explore.data.DiscoveryCatalog
import com.example.travelmate.review.model.DestinationReview
import com.example.travelmate.review.data.ReviewStore
import android.app.Activity
import android.content.Context
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.data.store.TripStore

import com.example.travelmate.profile.model.TravelPlace

/** Lớp chuyển đổi cho dữ liệu cục bộ hiện có trên thiết bị. Giữ khóa Đà Nẵng cũ và loại bỏ mục trùng trong catalog. */
class TravelLibrary(context: Context) {
    private val discovery = context.getSharedPreferences("discovery_preferences", Context.MODE_PRIVATE)
    private val destinations = context.getSharedPreferences("travelmate_destinations", Context.MODE_PRIVATE)
    private val appContext = context.applicationContext
    fun places(): List<TravelPlace> {
        val categoryPlaces = DiscoveryCatalog.categories.flatMap { category ->
            category.places.map { TravelPlace(it.id, it.name, it.type, it.image, category.index) }
        }
        val details = (DestinationCatalog.entries + DestinationLocalData(appContext).all()).distinctBy { it.id }
        return (categoryPlaces + details.map { TravelPlace(it.id, it.name, it.highlights, it.image, 0) }).distinctBy { it.id }
    }
    fun saved() = places().filter {
        if (it.id == DestinationCatalog.ID_DA_NANG) destinations.getBoolean("favorite_da_nang", false)
        else discovery.getBoolean("place_${it.id}", false)
    }
    fun visited() = places().filter { destinations.getBoolean("visited_${it.id}", false) }
    fun ownReviews(): List<Pair<DestinationSpec, DestinationReview>> =
        (DestinationCatalog.entries + DestinationLocalData(appContext).all()).distinctBy { it.id }.mapNotNull { spec ->
        ReviewStore(appContext, spec.id).ownReview()?.let { spec to it }
    }
    fun manualTrips(): List<ManualTrip> = TripStore(appContext).all()
    fun allTrips(): List<ManualTrip> = com.example.travelmate.trip.repository.TripData.all(appContext)
    fun legacyTripNames(): Set<String> = places().flatMap {
        destinations.getStringSet("saved_trips_${it.id}", emptySet()).orEmpty().toSet()
    }.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    fun tripCount(): Int = allTrips().size
    // Tên hỗ trợ hiển thị dấu trang kiểu cũ; số lượng lịch trình thực dùng các ID ổn định.
    fun tripNames(): Set<String> = (manualTrips().map { it.name.trim() } + legacyTripNames())
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(java.util.Locale.ROOT) }.toSet()
    fun openPlace(activity: Activity, place: TravelPlace) {
        activity.startActivity(DestinationDetailActivity.intent(activity, place.id))
    }
}
