package com.example.travelmate.ui.trip

import com.example.travelmate.R
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.domain.model.CatalogPage
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.TripDestination
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.CatalogTripSeed
import com.example.travelmate.ui.destination.catalogPlaceId
import com.example.travelmate.ui.explore.DiscoveryCatalogSearch
import com.example.travelmate.ui.explore.DiscoveryCategory
import com.example.travelmate.ui.explore.DiscoveryRegion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

/** Retains the two public catalog lists across editor recreation, without a bundled fallback. */
internal class ManualTripCatalog(
    private val scope: CoroutineScope,
    private val fetchRegions: suspend (forceRefresh: Boolean) -> List<CatalogRegion>,
    private val fetchPlaces: suspend (DiscoveryCatalogSearch.Criteria, page: Int) -> CatalogPage
) {
    data class RegionPhoto(val url: String, val placeName: String)
    data class RegionPreview(val photo: RegionPhoto? = null, val categoryCodes: Set<String> = emptySet()) {
        fun including(place: CatalogPlace): RegionPreview {
            val imageUrl = place.imageUrl?.trim()?.takeIf(TripRemoteGateway::isValidPublicHttpsUrl)
            return copy(
                photo = photo ?: imageUrl?.let { RegionPhoto(it, place.name) },
                categoryCodes = categoryCodes + listOfNotNull(DiscoveryCategory.fromCode(place.category)?.code)
            )
        }
    }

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
    private val _regionPreviews = MutableStateFlow<Map<String, RegionPreview>>(emptyMap())
    val regionPreviews = _regionPreviews.asStateFlow()
    private var previewsJob: Job? = null

    fun loadRegions(forceRefresh: Boolean = false) {
        if (_regions.value == RegionsState.Loading || (!forceRefresh && _regions.value != RegionsState.Idle)) return
        previewsJob?.cancel()
        _regionPreviews.value = emptyMap()
        _regions.value = RegionsState.Loading
        scope.launch {
            _regions.value = try {
                RegionsState.Ready(fetchRegions(forceRefresh).distinctBy(CatalogRegion::id))
            } catch (_: IOException) {
                RegionsState.Error
            }
            val regions = (_regions.value as? RegionsState.Ready)?.regions.orEmpty()
            if (regions.isNotEmpty()) loadRegionPreviews(regions.map(CatalogRegion::id).toSet())
        }
    }

    private fun loadRegionPreviews(regionIds: Set<String>) {
        previewsJob = scope.launch {
            // Browse the public catalog in batches, not one request per card or keystroke.
            // Previews are optional: a slow/failing photo request never blocks selecting a region.
            val previews = mutableMapOf<String, RegionPreview>()
            for (page in 1..MAX_REGION_PREVIEW_PAGES) {
                val result = try {
                    fetchPlaces(DiscoveryCatalogSearch.Criteria(), page)
                } catch (_: IOException) {
                    break
                }
                ensureActive()
                for (place in result.items) {
                    val regionId = place.regionId
                    if (regionId !in regionIds) continue
                    previews[regionId] = (previews[regionId] ?: RegionPreview()).including(place)
                }
                _regionPreviews.value = previews.toMap()
                if (!result.hasMore || regionIds.all { previews[it]?.photo != null }) break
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

    private companion object {
        // At most 100 places with the repository's 20-place pages. Never scan the entire catalog just for thumbnails.
        const val MAX_REGION_PREVIEW_PAGES = 5
    }
}

internal fun CatalogRegion.toManualDestination() =
    TripDestination(CatalogPlace.SAVED_STATE_PREFIX + id, name, R.drawable.bg_place_placeholder, "")

private const val CUSTOM_DESTINATION_PREFIX = "custom-destination:"
// The server permits 200 characters for both names, so leave room for the default trip title.
internal const val MAX_CUSTOM_DESTINATION_NAME_LENGTH = 180

internal val TripDestination?.isCustomDestination: Boolean
    get() = this?.id?.startsWith(CUSTOM_DESTINATION_PREFIX) == true

internal fun customTripDestination(name: String, existing: TripDestination? = null): TripDestination? {
    val trimmed = name.trim().takeIf { it.isNotEmpty() && it.length <= MAX_CUSTOM_DESTINATION_NAME_LENGTH }
        ?: return null
    val id = if (existing.isCustomDestination) requireNotNull(existing).id
        else "$CUSTOM_DESTINATION_PREFIX${UUID.randomUUID()}"
    return TripDestination(id, trimmed, R.drawable.bg_place_placeholder, "")
}

/** A place without region metadata is still a real stop, but its ID is not a region filter. */
internal fun CatalogTripSeed.manualSeedDestination(): TripDestination? =
    if (regionId.isNotBlank() && regionName.isNotBlank()) {
        destination().takeIf { it.id.length <= 100 }
    } else null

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
    if (placeId == stablePlaceId) this else copy(placeId = stablePlaceId)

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
