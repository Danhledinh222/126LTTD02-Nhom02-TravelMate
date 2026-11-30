package com.example.travelmate.ui.trip

import com.example.travelmate.R
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.CatalogPage
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.catalogPlaceId
import com.example.travelmate.ui.explore.DiscoveryCatalogSearch
import com.example.travelmate.ui.explore.DiscoveryCategory
import com.example.travelmate.ui.explore.DiscoveryRegion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.Normalizer
import java.util.Locale

/** Retains the two public catalog lists across editor recreation, without a bundled fallback. */
internal class ManualTripCatalog(
    private val scope: CoroutineScope,
    private val fetchRegions: suspend (forceRefresh: Boolean) -> List<CatalogRegion>,
    fetchPlaces: suspend (DiscoveryCatalogSearch.Criteria, page: Int) -> CatalogPage
) {
    sealed interface RegionsState {
        object Idle : RegionsState
        object Loading : RegionsState
        object Error : RegionsState
        data class Ready(val regions: List<CatalogRegion>) : RegionsState
    }

    private val _regions = MutableStateFlow<RegionsState>(RegionsState.Idle)
    val regions = _regions.asStateFlow()
    private val search = DiscoveryCatalogSearch(scope, fetchPlaces)
    val places = search.state

    fun loadRegions(forceRefresh: Boolean = false) {
        if (_regions.value == RegionsState.Loading || (!forceRefresh && _regions.value != RegionsState.Idle)) return
        _regions.value = RegionsState.Loading
        scope.launch {
            _regions.value = try {
                RegionsState.Ready(fetchRegions(forceRefresh).distinctBy(CatalogRegion::id))
            } catch (_: IOException) {
                RegionsState.Error
            }
        }
    }

    fun browseStops(destination: TripDestination?, query: String, category: DiscoveryCategory?, debounce: Boolean = false) {
        val criteria = stopCriteria(destination, query, category)
        // A redraw or rotation must not restart an in-flight request or auto-retry a failed page.
        if (places.value?.criteria != criteria) search.submit(criteria, debounce)
    }

    fun loadMoreStops() = search.loadNext()

    fun retryStops() = search.retry()
}

internal fun CatalogRegion.toManualDestination() =
    TripDestination(CatalogPlace.SAVED_STATE_PREFIX + id, name, R.drawable.bg_place_placeholder, "")

internal fun TripDestination?.explicitCatalogRegionId(): String? = this?.id
    ?.takeIf { it.startsWith(CatalogPlace.SAVED_STATE_PREFIX) }
    ?.removePrefix(CatalogPlace.SAVED_STATE_PREFIX)
    ?.takeIf { it.isNotBlank() }

internal fun stopCriteria(destination: TripDestination?, query: String, category: DiscoveryCategory?) =
    DiscoveryCatalogSearch.Criteria(
        query = query,
        category = category,
        region = destination.explicitCatalogRegionId()?.let { DiscoveryRegion(it, destination?.name) }
    ).normalized()

internal fun List<CatalogRegion>.matchingManualRegions(query: String): List<CatalogRegion> {
    val words = normalizeRegionSearch(query).split(' ').filter { it.isNotEmpty() }
    return filter { region ->
        val name = normalizeRegionSearch(region.name)
        val compact = name.replace(" ", "")
        words.all { it in name || it in compact }
    }
}

private fun normalizeRegionSearch(value: String) =
    Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('đ', 'd')
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

internal fun List<TripStop>.selectedCatalogStop(place: CatalogPlace): TripStop? =
    firstOrNull { it.placeId == place.savedStateId }

/** The catalog has no prices. Zero is only its storage default, not a claim of free admission. */
internal val TripStop.hasUnknownCatalogCost: Boolean get() = catalogPlaceId != null && cost == 0L

internal const val UNKNOWN_PLANNED_COST = "Chưa có thông tin chi phí"

internal fun TripStop.plannedCostLabel(): String = when {
    hasUnknownCatalogCost -> UNKNOWN_PLANNED_COST
    cost == 0L -> "Miễn phí"
    else -> TripDates.money(cost)
}

internal fun List<TripStop>.plannedCostTotal(): Long? =
    if (any { it.hasUnknownCatalogCost }) null else sumOf { it.cost }

/** Explicit local identity prevents older draft/Room readers from treating a custom title as a legacy place. */
internal fun TripStop.withLocalPlaceIdentity(): TripStop =
    if (!placeId.isNullOrBlank()) this else copy(placeId = if (id.startsWith("custom_")) id else "custom_$id")

/** Assign times only to newly picked suggestions, keeping custom and previously edited times intact. */
internal fun List<TripStop>.scheduleNewStops(ids: Set<String>, days: Int): List<TripStop> {
    val times = listOf("08:30", "11:30", "15:00", "18:30", "20:00")
    var index = 0
    return map { stop ->
        if (stop.id !in ids) stop else {
            val day = index % days
            val time = times[(index / days).coerceAtMost(times.lastIndex)]
            index++
            stop.copy(day = day, time = time)
        }
    }
}
