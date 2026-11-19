package com.example.travelmate.destination.ui
import com.example.travelmate.destination.model.DestinationSpec

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.destination.repository.DestinationRepository
import com.example.travelmate.destination.logic.PlaceTripActions
import com.example.travelmate.review.model.DestinationReview
import com.example.travelmate.review.data.ReviewStore
import com.example.travelmate.trip.data.local.TripSamples
import com.example.travelmate.trip.data.store.TripStore
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.util.TripDates
import com.example.travelmate.trip.validation.TripLifecycle
import java.util.Calendar

/** Trạng thái chi tiết được lưu và dữ liệu điểm đến không phụ thuộc vào vòng đời view của fragment. */
class DestinationDetailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DestinationRepository(application)
    private val trips = TripStore(application)
    private val placeTripActions = PlaceTripActions(application)

    var spec: DestinationSpec? = null
        private set
    var isFavorite = false
        private set
    var isVisited = false
        private set
    var tripChoiceStep: String? = null
    var pendingTripId: String? = null
    private var tripChoiceGeneration = 0

    fun load(id: String): DestinationSpec? {
        val destination = repository.getDestination(id) ?: return null
        spec = destination
        refresh()
        return destination
    }

    fun refresh() {
        spec?.let {
            isFavorite = repository.isFavorite(it.id)
            isVisited = repository.isVisited(it.id)
        }
    }

    fun toggleFavorite(): Boolean {
        val id = requireNotNull(spec).id
        repository.setFavorite(id, !isFavorite)
        isFavorite = repository.isFavorite(id)
        return isFavorite
    }

    fun toggleVisited(): Boolean {
        val id = requireNotNull(spec).id
        repository.setVisited(id, !isVisited)
        isVisited = repository.isVisited(id)
        return isVisited
    }

    fun ownReview(): DestinationReview? = spec?.let { ReviewStore(getApplication(), it.id).ownReview() }

    fun findTrip(id: String): ManualTrip? = trips.find(id)

    fun findContextTrip(id: String): ManualTrip? = trips.find(id) ?: TripSamples.find(id)

    fun availableTrips(): List<ManualTrip> {
        val today = TripDates.iso(Calendar.getInstance())
        return trips.all().filterNot { TripLifecycle.isPast(it, today) }
    }

    fun tripContainsSpec(trip: ManualTrip): Boolean =
        spec?.let { placeTripActions.contains(trip, it) } ?: false

    fun addSpecToTrip(tripId: String, day: Int): PlaceTripActions.Result {
        val current = spec ?: return PlaceTripActions.Result.INVALID
        return placeTripActions.add(tripId, current, day)
    }

    fun beginTripChoice(step: String, tripId: String? = null): Int {
        tripChoiceStep = step
        pendingTripId = tripId
        return ++tripChoiceGeneration
    }

    fun clearTripChoice(generation: Int) {
        if (tripChoiceGeneration == generation) {
            tripChoiceStep = null
            pendingTripId = null
        }
    }
}
