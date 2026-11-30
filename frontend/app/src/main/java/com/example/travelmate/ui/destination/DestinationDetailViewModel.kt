package com.example.travelmate.ui.destination

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.validation.TripLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Calendar

internal suspend fun resolveCatalogDetail(
    id: String,
    forceRefresh: Boolean,
    cached: (String) -> CatalogPlace?,
    fetch: suspend (String) -> CatalogPlace
): CatalogPlace {
    val place = (if (forceRefresh) null else cached(id)) ?: fetch(id)
    if (place.id != id) throw IOException("Máy chủ trả về địa điểm không đúng yêu cầu.")
    return place
}

/** Trạng thái chi tiết được lưu và dữ liệu điểm đến không phụ thuộc vào vòng đời view của fragment. */
class DestinationDetailViewModel(application: Application) : AndroidViewModel(application) {
    sealed interface CatalogState {
        data object Idle : CatalogState
        data object Loading : CatalogState
        data class Success(val place: CatalogPlace) : CatalogState
        data class Error(val message: String) : CatalogState
    }

    private val repository: DestinationRepository get() = DestinationRepository.from(getApplication())
    private val catalogRepository: CatalogRepository get() = CatalogRepository.from(getApplication())
    private val reviewRepository: ReviewRepository get() = ReviewRepository.from(getApplication())
    private val tripRepository: TripRepository get() = TripRepository.from(getApplication())
    private val placeTripActions = PlaceTripActions(application)

    private val _catalogState = MutableLiveData<CatalogState>(CatalogState.Idle)
    val catalogState: LiveData<CatalogState> = _catalogState
    private var catalogLoadJob: Job? = null
    private var requestedCatalogId: String? = null

    var spec: DestinationSpec? = null
        private set
    var catalogPlace: CatalogPlace? = null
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

    fun loadCatalogPlace(id: String, forceRefresh: Boolean = false) {
        val normalizedId = id.trim()
        if (!forceRefresh && requestedCatalogId == normalizedId) return
        catalogLoadJob?.cancel()
        requestedCatalogId = normalizedId
        catalogPlace = null
        if (normalizedId.isEmpty()) {
            _catalogState.value = CatalogState.Error("Thiếu mã địa điểm.")
            return
        }
        _catalogState.value = CatalogState.Loading
        catalogLoadJob = viewModelScope.launch {
            try {
                val place = resolveCatalogDetail(normalizedId, forceRefresh, catalogRepository::cachedPlace, catalogRepository::place)
                catalogPlace = place
                isFavorite = repository.isFavorite(place.savedStateId)
                _catalogState.value = CatalogState.Success(place)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                _catalogState.value = CatalogState.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: "Không thể tải thông tin địa điểm."
                )
            }
        }
    }


    fun load(id: String): DestinationSpec? {
        val destination = repository.getDestination(id) ?: return null
        spec = destination
        refresh()
        return destination
    }

    fun refresh() {
        catalogPlace?.let {
            isFavorite = repository.isFavorite(it.savedStateId)
            return
        }
        spec?.let {
            isFavorite = repository.isFavorite(it.id)
            isVisited = repository.isVisited(it.id)
        }
    }

    fun toggleFavorite(): Boolean {
        val id = catalogPlace?.savedStateId ?: requireNotNull(spec).id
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

    fun tripContainsCatalogPlace(trip: ManualTrip): Boolean =
        catalogPlace?.let { placeTripActions.contains(trip, it) } ?: false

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

    fun addCatalogPlaceToTripAsync(
        tripId: String,
        day: Int,
        onResult: (PlaceTripActions.Outcome) -> Unit
    ) {
        val current = catalogPlace ?: run {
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
