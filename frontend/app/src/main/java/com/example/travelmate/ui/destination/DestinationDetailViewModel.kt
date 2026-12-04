package com.example.travelmate.ui.destination

import android.app.Application
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.travelmate.BuildConfig
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.mapper.toDestinationSpec
import com.example.travelmate.data.remote.CommunityReviews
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
    fetch: suspend (String) -> CatalogPlace
): CatalogPlace {
    // Public visibility may have changed since the list page was loaded.
    val place = fetch(id)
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
    private val catalogRepository = (if (BuildConfig.DEBUG) catalogSourceForTest?.invoke(application) else null)
        ?: CatalogRepository.from(application)
    private val reviewRepository: ReviewRepository get() = ReviewRepository.from(getApplication())
    private val tripRepository: TripRepository get() = TripRepository.from(getApplication())
    private val placeTripActions = PlaceTripActions(application)

    private val _catalogState = MutableLiveData<CatalogState>(CatalogState.Idle)
    val catalogState: LiveData<CatalogState> = _catalogState
    private val _relatedPlaces = MutableLiveData<List<CatalogPlace>>(emptyList())
    val relatedPlaces: LiveData<List<CatalogPlace>> = _relatedPlaces
    internal sealed interface ReviewState {
        data object Loading : ReviewState
        data object Unavailable : ReviewState
        data class Loaded(val page: CommunityReviews.Page) : ReviewState
    }
    private val _community = MutableLiveData<ReviewState>(ReviewState.Loading)
    internal val community: LiveData<ReviewState> = _community
    private var reviewJob: Job? = null
    private var catalogLoadJob: Job? = null
    private var relatedPlacesJob: Job? = null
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

    internal val scopeKey = tripRepository.storageScopeKey
    fun isScopeCurrent() = scopeKey == tripRepository.storageScopeKey && tripRepository.isScopeCurrent()

    fun loadCatalogPlace(id: String, forceRefresh: Boolean = false) {
        val normalizedId = id.trim()
        if (!forceRefresh && requestedCatalogId == normalizedId) return
        catalogLoadJob?.cancel()
        relatedPlacesJob?.cancel()
        requestedCatalogId = normalizedId
        catalogPlace = null
        reviewJob?.cancel()
        _community.value = ReviewState.Loading
        _relatedPlaces.value = emptyList()
        if (normalizedId.isEmpty()) {
            _catalogState.value = CatalogState.Error("Thiếu mã địa điểm.")
            return
        }
        _catalogState.value = CatalogState.Loading
        catalogLoadJob = viewModelScope.launch {
            try {
                val place = resolveCatalogDetail(normalizedId, catalogRepository::place)
                if (!isScopeCurrent()) return@launch
                catalogPlace = place
                isFavorite = repository.isFavorite(place.savedStateId)
                isVisited = repository.isVisited(place.savedStateId)
                _catalogState.value = CatalogState.Success(place)
                loadRelatedPlaces(place)
                refreshCommunity()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                _catalogState.value = CatalogState.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: "Không thể tải thông tin địa điểm."
                )
            }
        }
    }

    private fun loadRelatedPlaces(place: CatalogPlace) {
        val regionId = place.regionId.takeIf { it.isNotBlank() } ?: return
        relatedPlacesJob = viewModelScope.launch {
            try {
                val related = catalogRepository.related(place.id)
                if (catalogPlace === place && isScopeCurrent()) {
                    _relatedPlaces.value = related.asSequence()
                        .filter { it.id != place.id && it.regionId.equals(regionId, ignoreCase = true) }
                        .distinctBy { it.id }
                        .take(RELATED_PLACE_LIMIT)
                        .toList()
                }
            } catch (_: IOException) {
                // Suggestions are optional; the primary detail remains usable on list failure.
            }
        }
    }

    fun refreshCommunity() {
        val place = catalogPlace ?: return
        reviewJob?.cancel()
        reviewJob = viewModelScope.launch {
            val state = try {
                ReviewState.Loaded(CommunityReviews.from(getApplication()).list(place.id, pageSize = 2))
            } catch (_: CommunityReviews.RequestFailed) {
                ReviewState.Unavailable
            }
            if (catalogPlace === place && isScopeCurrent()) _community.value = state
        }
    }

    fun load(id: String, snapshot: DestinationSpec?): DestinationSpec? {
        if (!isScopeCurrent()) return null
        val destination = snapshot?.takeIf { it.id == id }
            ?: repository.getDestination(id)
            ?: reviewRepository.reviewPlace(id)
            ?: repository.unavailablePlace(id).takeIf { repository.isFavorite(id) || repository.isVisited(id) }
            ?: return null
        spec = destination
        refresh()
        return destination
    }

    fun refresh() {
        catalogPlace?.let {
            isFavorite = repository.isFavorite(it.savedStateId)
            isVisited = repository.isVisited(it.savedStateId)
            return
        }
        spec?.let {
            isFavorite = repository.isFavorite(it.id)
            isVisited = repository.isVisited(it.id)
        }
    }

    fun toggleFavorite(): Boolean {
        if (!isScopeCurrent()) return isFavorite
        val id = catalogPlace?.savedStateId ?: requireNotNull(spec).id
        isFavorite = repository.toggleFavorite(id)
        if (isFavorite && catalogPlace == null) rememberPrivatePlace()
        return isFavorite
    }

    fun toggleVisited(): Boolean {
        if (!isScopeCurrent()) return isVisited
        val id = catalogPlace?.savedStateId ?: requireNotNull(spec).id
        isVisited = repository.toggleVisited(id)
        if (isVisited) rememberPrivatePlace()
        return isVisited
    }

    fun ownReview(): DestinationReview? = (catalogPlace?.savedStateId ?: spec?.id)?.let(reviewRepository::ownReview)

    /** Remember a private place only when the user starts a persistent action, not on view. */
    fun rememberPrivatePlace() {
        val place = catalogPlace
        if (place == null) {
            spec?.takeIf { it.locationTitle.isNotBlank() }?.let(repository::rememberStopIfMissing)
        } else {
            repository.rememberStopIfMissing(place.toTripStop().toDestinationSpec(place.regionName, place.regionId))
        }
    }

    companion object {
        private const val RELATED_PLACE_LIMIT = 3

        @VisibleForTesting
        @Volatile internal var catalogSourceForTest: ((android.content.Context) -> CatalogRepository)? = null
    }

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
