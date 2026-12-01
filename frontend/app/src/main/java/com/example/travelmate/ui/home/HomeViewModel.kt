package com.example.travelmate.ui.home

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.travelmate.R
import com.example.travelmate.core.location.ForegroundLocation
import com.example.travelmate.core.location.LocationResolution
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.ManualTrip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Calendar

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val catalog = CatalogRepository.from(application)
    private val location = ForegroundLocation(application)
    private val auth = AuthRepository.from(application)
    private val destinations get() = DestinationRepository.from(getApplication())
    private val trips get() = TripRepository.from(getApplication())
    private var request: Job? = null
    private var query = ""
    private var category: String? = null

    data class CatalogState(
        val scope: CatalogRepository.BrowseScope,
        val nearby: Boolean = false,
        val locating: Boolean = false,
        val loading: Boolean = true,
        val places: List<CatalogPlace> = emptyList(),
        val error: Boolean = false,
        @StringRes val hint: Int? = null,
        val hasActiveFilters: Boolean = false
    )

    data class UpcomingTripSummary(
        val trip: ManualTrip,
        val spent: Long
    )

    private val _catalogState = MutableLiveData<CatalogState>()
    val catalogState: LiveData<CatalogState> = _catalogState
    private val _selectedInterest = MutableLiveData(-1)
    val selectedInterest: LiveData<Int> = _selectedInterest
    private val _accountName = MutableLiveData<String?>()
    val accountName: LiveData<String?> = _accountName
    private val _isFavorite = MutableLiveData(false)
    val isFavorite: LiveData<Boolean> = _isFavorite
    private val _upcomingTrip = MutableLiveData<UpcomingTripSummary?>()
    val upcomingTrip: LiveData<UpcomingTripSummary?> = _upcomingTrip

    init {
        val savedCategory = destinations.selectedCategory().takeIf { it in 0..3 } ?: -1
        _selectedInterest.value = savedCategory
        category = CATEGORY_CODES.getOrNull(savedCategory)
        // A saved preference is not permission to query location on app launch.
        loadCatalog()
    }

    fun refresh() {
        val repository = trips
        _accountName.value = auth.currentName()
        refreshFavorite()
        bindUpcoming(repository, repository.allTrips())
        if (repository.isFirebaseSessionActive()) {
            repository.refreshTripsAsync { result ->
                if (repository.isScopeCurrent() && result is TripRepository.RemoteOpResult.Success) {
                    bindUpcoming(repository, result.data)
                }
            }
        }
    }

    private fun bindUpcoming(repository: TripRepository, items: List<ManualTrip>) {
        val today = TripDates.iso(Calendar.getInstance())
        val next = items.asSequence()
            .filter { it.endedOn.isNullOrBlank() && it.startDate >= today }
            .minWithOrNull(compareBy(ManualTrip::startDate, ManualTrip::id))
        _upcomingTrip.value = next?.let { trip ->
            val spent = repository.expenses(trip.id).sumOf { it.amount }
            UpcomingTripSummary(trip, spent)
        }
    }

    fun hasLocationPermission(): Boolean = location.hasPermission()

    fun stopNearbyRequest() {
        if (_catalogState.value?.let { it.loading && (it.locating || it.nearby) } == true) loadCatalog()
    }

    fun loadCatalog(useLocation: Boolean = false, @StringRes hint: Int? = null) {
        request?.cancel()
        val initialScope = catalog.currentBrowseScope()
        val activeFilters = query.isNotBlank() || category != null
        _catalogState.value = CatalogState(
            scope = initialScope,
            locating = useLocation,
            hint = hint,
            hasActiveFilters = activeFilters
        )
        request = viewModelScope.launch {
            var activeScope = initialScope
            var nearby = false
            var fallbackHint = hint
            try {
                val resolution = if (useLocation) location.resolve() else null
                val page = when (resolution) {
                    is LocationResolution.Available -> {
                        catalog.setUseDeviceLocation()
                        activeScope = catalog.currentBrowseScope()
                        nearby = true
                        _catalogState.value = CatalogState(
                            scope = activeScope,
                            nearby = true,
                            hasActiveFilters = activeFilters
                        )
                        catalog.nearby(
                            latitude = resolution.point.latitude,
                            longitude = resolution.point.longitude,
                            category = category,
                            pageSize = 3
                        )
                    }
                    else -> {
                        fallbackHint = when (resolution) {
                            LocationResolution.PermissionDenied -> R.string.home_location_denied
                            LocationResolution.ProviderDisabled,
                            LocationResolution.Unavailable,
                            LocationResolution.TimedOut -> R.string.home_location_unavailable
                            else -> hint
                        }
                        if (resolution != null && activeScope.mode == CatalogRepository.LocationPreferenceMode.DEVICE_LOCATION) {
                            catalog.setNationwide()
                            activeScope = catalog.currentBrowseScope()
                        }
                        catalog.places(
                            regionId = activeScope.regionId,
                            query = query.takeIf { it.isNotBlank() },
                            category = category,
                            pageSize = 3
                        )
                    }
                }
                _catalogState.value = CatalogState(
                    scope = activeScope,
                    nearby = nearby,
                    loading = false,
                    places = page.items,
                    hint = fallbackHint,
                    hasActiveFilters = activeFilters
                )
                refreshFavorite()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                _catalogState.value = CatalogState(
                    scope = activeScope,
                    nearby = nearby,
                    loading = false,
                    error = true,
                    hint = fallbackHint,
                    hasActiveFilters = activeFilters
                )
            }
        }
    }

    suspend fun regions(forceRefresh: Boolean = false): List<CatalogRegion> = catalog.regions(forceRefresh)

    fun selectRegion(region: CatalogRegion?) {
        if (region == null) catalog.setNationwide() else catalog.setManualRegion(region.id, region.name)
        loadCatalog()
    }

    fun search(text: String, index: Int = _selectedInterest.value ?: -1) {
        val validIndex = if (index in CATEGORY_CODES.indices) index else -1
        query = text.trim()
        category = CATEGORY_CODES.getOrNull(validIndex)
        destinations.selectCategory(validIndex)
        _selectedInterest.value = validIndex
        loadCatalog()
    }

    fun toggleInterest(index: Int, currentQuery: String) {
        val nextIndex = if (_selectedInterest.value == index) -1 else index
        search(currentQuery, nextIndex)
    }

    fun clearFilters() {
        query = ""
        category = null
        destinations.selectCategory(-1)
        _selectedInterest.value = -1
        loadCatalog()
    }

    fun startNearby() {
        query = ""
        loadCatalog(useLocation = true)
    }

    fun retry() {
        val current = _catalogState.value
        loadCatalog(useLocation = current?.nearby == true)
    }

    private fun refreshFavorite() {
        _isFavorite.value = _catalogState.value?.places?.firstOrNull()?.let {
            destinations.isFavorite(it.savedStateId)
        } ?: false
    }

    fun toggleFavorite(): Pair<String, Boolean>? {
        val place = _catalogState.value?.places?.firstOrNull() ?: return null
        val saved = destinations.toggleFavorite(place.savedStateId)
        _isFavorite.value = saved
        return place.name to saved
    }

    private companion object {
        val CATEGORY_CODES = listOf("beach", "nature", "food", "culture")
    }
}
