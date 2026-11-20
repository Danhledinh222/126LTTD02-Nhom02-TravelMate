package com.example.travelmate.profile.repository

import com.example.travelmate.profile.data.ProfileStore
import com.example.travelmate.profile.data.TravelLibrary
import com.example.travelmate.profile.model.TravelPlace
import com.example.travelmate.destination.model.DestinationSpec

import android.content.Context
import com.example.travelmate.review.model.DestinationReview
import com.example.travelmate.trip.repository.TripData
import com.example.travelmate.trip.repository.TripHistoryData
import com.example.travelmate.trip.model.ManualTrip

/** Đọc cùng các nguồn dữ liệu cục bộ trên thiết bị như bảng điều khiển cũ mà không lưu chuyến đi mẫu. */
class ProfileRepository(context: Context) {
    private val context = context.applicationContext
    private val profile = ProfileStore(this.context)
    private val library = TravelLibrary(this.context)

    data class Dashboard(
        val name: String,
        val location: String,
        val avatarUri: String?,
        val interests: Set<String>,
        val reviews: List<Pair<DestinationSpec, DestinationReview>>,
        val saved: List<TravelPlace>,
        val visited: List<TravelPlace>,
        val tripCount: Int,
        val completed: List<ManualTrip>,
        val upcoming: List<ManualTrip>
    )

    fun dashboard() = Dashboard(
        name = profile.name(),
        location = profile.location(),
        avatarUri = profile.avatarUri(),
        interests = profile.interests(),
        reviews = library.ownReviews(),
        saved = library.saved(),
        visited = library.visited(),
        tripCount = library.tripCount(),
        completed = TripHistoryData.list(context),
        upcoming = TripData.upcoming(context)
    )
}
