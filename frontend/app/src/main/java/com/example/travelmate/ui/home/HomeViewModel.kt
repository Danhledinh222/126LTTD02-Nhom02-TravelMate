package com.example.travelmate.ui.home

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.travelmate.R
import com.example.travelmate.core.location.ForegroundLocation
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.validation.TripLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Calendar

class HomeViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val catalog = CatalogRepository.from(application)
    private val location = ForegroundLocation(application)
    private val auth = AuthRepository.from(application)
    private val destinations get() = DestinationRepository.from(getApplication())
    private val trips get() = TripRepository.from(getApplication())
    private val owner get() = auth.activeStorageScopeKey()
    private var request: Job? = null
    private var loadedPreference: CatalogRepository.BrowseScope? = null
    private var loadedOwner: String? = null
    private var visibleOwner: String? = null
    private var pendingPermissionHint: Pair<String, Int>? = null
    private val catalogLoader = HomeCatalogLoader(
        resolveLocation = location::resolve,
        fetchNearby = { point, radiusKm ->
            catalog.nearby(point.latitude, point.longitude, radiusKm = radiusKm, pageSize = 3).items
        },
        fetchRegion = { regionId -> catalog.places(regionId = regionId, pageSize = 3).items },
        fetchFeatured = { catalog.places(homeFeaturedOnly = true, pageSize = 3).items }
    )

    data class CatalogState(
        val scope: CatalogRepository.BrowseScope,
        val nearby: Boolean = false,
        val locating: Boolean = false,
        val loading: Boolean = true,
        val places: List<CatalogPlace> = emptyList(),
        val error: Boolean = false,
        @StringRes val hint: Int? = null
    )

    data class UpcomingTripSummary(
        val trip: ManualTrip,
        val spent: Long,
        val isUnderway: Boolean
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
        _upcomingTrip.value = TripLifecycle.currentOrNext(items, today)?.let { trip ->
            val spent = repository.expenses(trip.id).sumOf { it.amount }
            UpcomingTripSummary(trip, spent, isUnderway = trip.startDate <= today)
        }
    }

    fun preferredScope(): CatalogRepository.BrowseScope = catalog.currentBrowseScope(owner)

    internal fun pendingLocationConsent(manualRequest: Boolean = false): String? {
        val current = visibleOwner?.takeIf { it == owner } ?: return null
        return current.takeIf {
            manualRequest || catalog.shouldOfferHomeLocationConsent(it) ||
                (savedState.get<String>(PENDING_CONSENT) == it && catalog.isHomeLocationConsentPending(it))
        }
    }

    internal fun onConsentShown(consentOwner: String) {
        if (visibleOwner != consentOwner || owner != consentOwner) return
        savedState[PENDING_CONSENT] = consentOwner
        // Suppress a fresh prompt on later entries, but restore an open dialog across recreation.
        catalog.markHomeLocationConsentOffered(consentOwner)
        if (loadedPreference?.mode == CatalogRepository.LocationPreferenceMode.DEVICE_LOCATION) {
            loadCatalog(consentOwner, catalog.nonDeviceBrowseScope(consentOwner))
        }
    }

    internal fun answerLocationConsent(consentOwner: String, accepted: Boolean): Boolean {
        if (owner != consentOwner || savedState.get<String>(PENDING_CONSENT) != consentOwner) return false
        savedState.remove<String>(PENDING_CONSENT)
        if (!catalog.isHomeLocationConsentPending(consentOwner)) {
            retry() // Another Home instance changed the scope; ignore this stale answer.
            return false
        }
        catalog.recordHomeLocationConsent(consentOwner, accepted)
        if (!accepted) retry()
        return accepted
    }

    private fun hasLocationPermission(): Boolean = location.hasPermission()

    internal fun nearbyAction(showRationale: Boolean): NearbyPermissionAction? {
        val current = visibleOwner?.takeIf { it == owner && catalog.hasHomeLocationConsent(it) } ?: return null
        val action = nearbyPermissionAction(
            granted = hasLocationPermission(),
            previouslyDenied = catalog.wasNearbyPermissionDenied(),
            showRationale = showRationale
        )
        if (action == NearbyPermissionAction.REQUEST_PERMISSION) savedState[PENDING_PERMISSION] = current
        return action
    }

    internal fun onPermissionResult(granted: Boolean, canAskAgain: Boolean) {
        val requestingOwner = savedState.remove<String>(PENDING_PERMISSION) ?: return
        catalog.recordNearbyPermissionResult(granted)
        if (owner != requestingOwner || !catalog.hasHomeLocationConsent(requestingOwner)) return
        if (granted) startNearby(requestingOwner) else showPermissionFallback(canAskAgain)
    }

    internal fun onLocationSettingsOpened(): Boolean {
        val current = visibleOwner?.takeIf { it == owner && catalog.hasHomeLocationConsent(it) } ?: return false
        savedState[PENDING_SETTINGS] = current
        return true
    }

    internal fun onLocationSettingsResult(allowNearby: Boolean = true) {
        val requestingOwner = savedState.remove<String>(PENDING_SETTINGS) ?: return
        if (allowNearby && owner == requestingOwner && catalog.hasHomeLocationConsent(requestingOwner) && hasLocationPermission()) {
            catalog.recordNearbyPermissionResult(granted = true)
            startNearby(requestingOwner)
        }
    }

    fun showPermissionFallback(canAskAgain: Boolean) {
        val current = owner
        catalog.stopUsingDeviceLocation(current)
        val hint = if (canAskAgain) R.string.home_location_denied else R.string.home_location_blocked
        // A failed opt-in must not override an existing manual region or nationwide choice.
        if (visibleOwner == current) loadCatalog(current, catalog.nonDeviceBrowseScope(current), hint)
        else pendingPermissionHint = current to hint
    }

    fun onHomeResumed() {
        val current = owner
        visibleOwner = current
        if (pendingLocationConsent() != null) {
            // Await the choice: if the user says yes, nearby should be the first catalog query.
            request?.cancel()
            loadedPreference = null
            _catalogState.value = CatalogState(scope = catalog.nonDeviceBrowseScope(current))
            return
        }
        val scope = catalog.currentBrowseScope(current)
        val hint = pendingPermissionHint?.takeIf { it.first == current }?.second
        pendingPermissionHint = null
        if (loadedOwner != current || loadedPreference != scope || hint != null) loadCatalog(current, scope, hint)
    }

    fun onHomePaused() {
        visibleOwner = null
        // Re-read the nationwide selection when returning from Admin; never retain a stale pick.
        // Cancel any foreground location fix as soon as Home is no longer visible.
        if (loadedPreference?.mode != CatalogRepository.LocationPreferenceMode.MANUAL_REGION) {
            request?.cancel()
            loadedPreference = null
        }
    }

    private fun loadCatalog(owner: String, preference: CatalogRepository.BrowseScope, @StringRes hint: Int? = null) {
        request?.cancel()
        loadedOwner = owner
        loadedPreference = preference
        val initial = CatalogState(
            scope = preference,
            locating = preference.mode == CatalogRepository.LocationPreferenceMode.DEVICE_LOCATION && hasLocationPermission(),
            hint = hint
        )
        _catalogState.value = initial
        request = viewModelScope.launch {
            var current = initial
            try {
                val places = catalogLoader.load(preference, catalog.nonDeviceBrowseScope(owner)) { query ->
                    current = CatalogState(
                        scope = query.browse,
                        nearby = query.nearby,
                        hint = hint ?: when (query.note) {
                            HomeCatalogLoader.Note.PERMISSION_DENIED -> R.string.home_location_denied
                            HomeCatalogLoader.Note.LOCATION_UNAVAILABLE -> R.string.home_location_unavailable
                            HomeCatalogLoader.Note.NO_LOCAL_PLACES -> R.string.home_location_no_matches
                            null -> if (query.nearby) R.string.home_nearby_distance_explainer else null
                        }
                    )
                    _catalogState.value = current
                }
                _catalogState.value = current.copy(loading = false, places = places)
                refreshFavorite()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                _catalogState.value = current.copy(loading = false, error = true)
            }
        }
    }

    suspend fun regions(forceRefresh: Boolean = false): List<CatalogRegion> = catalog.regions(forceRefresh)

    fun selectRegion(region: CatalogRegion?) {
        val current = visibleOwner?.takeIf { it == owner } ?: return
        savedState.remove<String>(PENDING_CONSENT)
        savedState.remove<String>(PENDING_PERMISSION)
        savedState.remove<String>(PENDING_SETTINGS)
        if (region == null) catalog.setNationwide(current) else catalog.setManualRegion(current, region.id, region.name)
        retry()
    }

    fun rememberInterest(index: Int): String? {
        val validIndex = if (index in CATEGORY_CODES.indices) index else -1
        destinations.selectCategory(validIndex)
        _selectedInterest.value = validIndex
        return CATEGORY_CODES.getOrNull(validIndex)
    }

    fun startNearby() {
        startNearby(owner)
    }

    private fun startNearby(acceptedOwner: String) {
        if (owner != acceptedOwner) return
        catalog.setUseDeviceLocation(acceptedOwner)
        retry()
    }

    fun retry() {
        val current = visibleOwner?.takeIf { it == owner } ?: return
        val scope = catalog.currentBrowseScope(current)
        loadCatalog(current, scope)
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
        const val PENDING_CONSENT = "home_pending_location_consent"
        const val PENDING_PERMISSION = "home_pending_location_permission"
        const val PENDING_SETTINGS = "home_pending_location_settings"
        val CATEGORY_CODES = listOf("beach", "nature", "food", "culture")
    }
}
