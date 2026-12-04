package com.example.travelmate.ui.explore

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.stateIn
import com.example.travelmate.data.remote.ExploreEditorialExperience
import com.example.travelmate.data.remote.ExploreEditorialRemoteGateway
import com.example.travelmate.data.remote.TravelMateApiClient
import java.io.IOException

internal class DiscoveryViewModel(application: Application) : AndroidViewModel(application) {
    data class RegionsState(
        val loading: Boolean = false,
        val regions: List<CatalogRegion> = emptyList(),
        val error: Boolean = false
    )

    private val catalog = CatalogRepository.from(application)
    private val destinations get() = DestinationRepository.from(getApplication())

    private val catalogSearch = DiscoveryCatalogSearch(viewModelScope) { criteria, page ->
        catalog.places(
            regionId = criteria.region?.id,
            query = criteria.query.takeIf { it.isNotBlank() },
            category = criteria.category?.code,
            page = page,
            pageSize = PAGE_SIZE,
            minStars = criteria.minStars,
            sort = criteria.sort.takeUnless { it == DiscoverySort.NAME }?.code
        )
    }

    val searchState: StateFlow<DiscoveryCatalogSearch.State?> = catalogSearch.state

    private val editorial = ExploreEditorialRemoteGateway(TravelMateApiClient.from(application))

    // Editorial suggestions belong to a category/region, not to arbitrary text search results.
    // A changed filter cancels the old fetch so a late response cannot show unrelated places.
    @OptIn(ExperimentalCoroutinesApi::class)
    val experiences = searchState.map { state ->
        state?.criteria?.takeIf { it.category != null && it.query.isBlank() && !it.hasRatingCriteria }
    }.distinctUntilChanged().transformLatest { criteria ->
        emit(emptyList<ExploreEditorialExperience>())
        if (criteria != null) {
            try {
                emit(editorial.fetch(criteria.region?.id, criteria.category?.code).experiences)
            } catch (_: IOException) {
                // A failed optional section must not replace successfully loaded catalog results.
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _regionsState = MutableStateFlow(RegionsState())
    val regionsState: StateFlow<RegionsState> = _regionsState.asStateFlow()

    private var initialized = false
    private var regionsJob: Job? = null

    fun initializeIfNeeded(
        category: DiscoveryCategory?,
        query: String,
        savedRegion: DiscoveryRegion?,
        useSavedRegion: Boolean,
        minStars: Int?,
        sort: DiscoverySort
    ) {
        if (initialized) return
        initialized = true
        val initialRegion = if (useSavedRegion) savedRegion else defaultRegionFromBrowseScope()
        catalogSearch.submit(
            DiscoveryCatalogSearch.Criteria(
                query = query,
                category = category,
                region = initialRegion,
                minStars = minStars,
                sort = sort
            ),
            debounce = false
        )
        loadRegions()
    }

    fun applyLaunch(category: DiscoveryCategory?, query: String) {
        initialized = true
        val current = catalogSearch.state.value
        val region = if (current != null) current.criteria.region else defaultRegionFromBrowseScope()
        catalogSearch.submit(
            DiscoveryCatalogSearch.Criteria(
                query = query,
                category = category,
                region = region
            ),
            debounce = false
        )
        loadRegions()
    }

    fun updateQuery(query: String, debounce: Boolean) {
        val current = catalogSearch.state.value?.criteria ?: DiscoveryCatalogSearch.Criteria()
        catalogSearch.submit(current.copy(query = query), debounce = debounce)
    }

    fun selectCategory(category: DiscoveryCategory?) {
        val current = catalogSearch.state.value?.criteria ?: DiscoveryCatalogSearch.Criteria()
        destinations.selectCategory(category?.ordinal ?: -1)
        catalogSearch.submit(current.copy(category = category), debounce = false)
    }

    fun selectRegion(region: DiscoveryRegion?) {
        val current = catalogSearch.state.value?.criteria ?: DiscoveryCatalogSearch.Criteria()
        catalogSearch.submit(current.copy(region = region), debounce = false)
    }

    fun applyFilters(draft: DiscoveryFilterDialogDraft) {
        val current = catalogSearch.state.value?.criteria ?: DiscoveryCatalogSearch.Criteria()
        val applied = draft.applyTo(current)
        destinations.selectCategory(applied.category?.ordinal ?: -1)
        catalogSearch.submit(applied, debounce = false)
    }

    fun resetFilters() {
        val current = catalogSearch.state.value?.criteria ?: DiscoveryCatalogSearch.Criteria()
        destinations.selectCategory(-1)
        catalogSearch.submit(DiscoveryCatalogSearch.Criteria(query = current.query), debounce = false)
    }

    fun resetAll() {
        destinations.selectCategory(-1)
        catalogSearch.submit(DiscoveryCatalogSearch.Criteria(), debounce = false)
    }

    fun loadNextPage() {
        catalogSearch.loadNext()
    }

    fun retry() {
        catalogSearch.retry()
    }

    fun loadRegions(forceRefresh: Boolean = false) {
        val current = _regionsState.value
        if (!forceRefresh && (current.loading || current.regions.isNotEmpty())) return
        regionsJob?.cancel()
        _regionsState.value = current.copy(loading = true, error = false)
        regionsJob = viewModelScope.launch {
            try {
                val list = catalog.regions(forceRefresh)
                _regionsState.value = RegionsState(loading = false, regions = list, error = false)
            } catch (_: IOException) {
                _regionsState.value = _regionsState.value.copy(loading = false, error = true)
            }
        }
    }

    fun defaultRegionFromBrowseScope(): DiscoveryRegion? {
        val scope = catalog.currentBrowseScope()
        return if (scope.mode == CatalogRepository.LocationPreferenceMode.MANUAL_REGION && !scope.regionId.isNullOrBlank()) {
            DiscoveryRegion(scope.regionId, scope.regionName?.takeIf { it.isNotBlank() })
        } else {
            null
        }
    }

    fun isFavorite(place: CatalogPlace): Boolean = destinations.isFavorite(place.savedStateId)

    fun toggleFavorite(place: CatalogPlace): Boolean = destinations.toggleFavorite(place.savedStateId)

    companion object {
        const val PAGE_SIZE = 20
    }
}
