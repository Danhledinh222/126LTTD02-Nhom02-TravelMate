package com.example.travelmate.data.local.preferences

import android.app.Activity
import android.content.Context
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TravelPlace
import com.example.travelmate.ui.destination.DestinationDetailActivity
import java.util.Locale

/** Bộ chuyển đổi tương thích cho dữ liệu bộ sưu tập cá nhân; ủy quyền sang các repository Room. */
class TravelLibrary(context: Context) {
    private val appContext = context.applicationContext
    private val destinationRepository = DestinationRepository.from(appContext)
    private val reviewRepository = ReviewRepository.from(appContext)
    private val tripRepository = TripRepository.from(appContext)

    fun places(): List<TravelPlace> = destinationRepository.places()

    fun saved(): List<TravelPlace> = destinationRepository.saved()

    fun visited(): List<TravelPlace> = destinationRepository.visited()

    fun ownReviews(): List<Pair<DestinationSpec, DestinationReview>> = reviewRepository.ownReviews()

    fun manualTrips(): List<ManualTrip> = tripRepository.allTrips()

    fun allTrips(): List<ManualTrip> = TripData.all(appContext)

    fun legacyTripNames(): Set<String> = destinationRepository.legacyTripNames()

    fun tripCount(): Int = allTrips().size

    // Tên hỗ trợ hiển thị dấu trang kiểu cũ; số lượng lịch trình thực dùng các ID ổn định.
    fun tripNames(): Set<String> = (manualTrips().map { it.name.trim() } + legacyTripNames())
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }.toSet()

    fun openPlace(activity: Activity, place: TravelPlace) {
        activity.startActivity(DestinationDetailActivity.intent(activity, place.id))
    }
}
