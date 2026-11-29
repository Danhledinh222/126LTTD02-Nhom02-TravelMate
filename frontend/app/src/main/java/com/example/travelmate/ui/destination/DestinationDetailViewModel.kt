package com.example.travelmate.ui.destination
import com.example.travelmate.domain.model.DestinationSpec

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.ui.destination.PlaceTripActions
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.validation.TripLifecycle
import java.util.Calendar

/** Trạng thái chi tiết được lưu và dữ liệu điểm đến không phụ thuộc vào vòng đời view của fragment. */
class DestinationDetailViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: DestinationRepository get() = DestinationRepository.from(getApplication())
    private val reviewRepository: ReviewRepository get() = ReviewRepository.from(getApplication())
    private val tripRepository: TripRepository get() = TripRepository.from(getApplication())
    private val placeTripActions = PlaceTripActions(application)

    var spec: DestinationSpec? = null
        private set
    var isFavorite = false
        private set
    var isVisited = false
        private set
    var tripChoiceStep: String? = null
    var pendingTripId: String? = null
    var isMutatingTrip = false
        private set
    val isFirebaseSession: Boolean get() = tripRepository.isFirebaseSessionActive()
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
        isFavorite = repository.toggleFavorite(id)
        return isFavorite
    }

    fun toggleVisited(): Boolean {
        val id = requireNotNull(spec).id
        isVisited = repository.toggleVisited(id)
        return isVisited
    }

    fun ownReview(): DestinationReview? = spec?.let { reviewRepository.ownReview(it.id) }

    fun findTrip(id: String): ManualTrip? = tripRepository.findTrip(id)

    fun findContextTrip(id: String): ManualTrip? = tripRepository.resolveTrip(id)

    fun availableTrips(): List<ManualTrip> {
        val today = TripDates.iso(Calendar.getInstance())
        return tripRepository.allTrips().filterNot { TripLifecycle.isPast(it, today) }
    }

    fun tripContainsSpec(trip: ManualTrip): Boolean =
        spec?.let { placeTripActions.contains(trip, it) } ?: false

    fun refreshTripsAsync(onResult: (TripRepository.RemoteOpResult<List<ManualTrip>>) -> Unit) {
        tripRepository.refreshTripsAsync(onResult)
    }

    fun loadTripDetailAsync(
        tripId: String,
        onResult: (TripRepository.RemoteOpResult<TripRepository.TripDetailSnapshot>) -> Unit
    ) {
        tripRepository.loadTripDetailAsync(tripId, onResult)
    }

    fun addSpecToTripAsync(
        tripId: String,
        day: Int,
        onResult: (PlaceTripActions.Outcome) -> Unit
    ) {
        val current = spec ?: run {
            onResult(PlaceTripActions.Outcome(PlaceTripActions.Result.INVALID))
            return
        }
        if (isMutatingTrip) return
        isMutatingTrip = true
        placeTripActions.addAsync(tripId, current, day) { outcome ->
            isMutatingTrip = false
            onResult(outcome)
        }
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
