package com.example.travelmate.ui.home

import com.example.travelmate.core.location.GeoPoint
import com.example.travelmate.core.location.LocationResolution
import com.example.travelmate.data.repository.CatalogRepository.BrowseScope
import com.example.travelmate.data.repository.CatalogRepository.LocationPreferenceMode
import com.example.travelmate.domain.model.CatalogPlace
import kotlin.math.round

/** Keeps the displayed scope separate from the user's saved choice, including temporary fallbacks. */
internal class HomeCatalogLoader(
    private val resolveLocation: suspend () -> LocationResolution,
    private val fetchNearby: suspend (GeoPoint, Double) -> List<CatalogPlace>,
    private val fetchRegion: suspend (regionId: String) -> List<CatalogPlace>,
    private val fetchFeatured: suspend () -> List<CatalogPlace>
) {
    enum class Note { PERMISSION_DENIED, LOCATION_UNAVAILABLE, NO_LOCAL_PLACES }

    data class Scope(val browse: BrowseScope, val note: Note? = null) {
        val nearby: Boolean get() = browse.mode == LocationPreferenceMode.DEVICE_LOCATION
    }

    suspend fun load(
        preference: BrowseScope,
        permissionFallback: BrowseScope = BrowseScope(LocationPreferenceMode.NATIONWIDE),
        onQuery: (Scope) -> Unit
    ): List<CatalogPlace> {
        if (preference.mode != LocationPreferenceMode.DEVICE_LOCATION) {
            onQuery(Scope(preference))
            return if (preference.mode == LocationPreferenceMode.MANUAL_REGION)
                fetchRegion(requireNotNull(preference.regionId)) else fetchFeatured()
        }
        val note = when (val location = resolveLocation()) {
            is LocationResolution.Available -> {
                onQuery(Scope(preference))
                val nearby = fetchNearby(approximate(location.point), NEARBY_RADIUS_KM)
                if (nearby.isNotEmpty()) return nearby
                Note.NO_LOCAL_PLACES
            }
            LocationResolution.PermissionDenied -> Note.PERMISSION_DENIED
            LocationResolution.ProviderDisabled,
            LocationResolution.TimedOut,
            LocationResolution.Unavailable -> Note.LOCATION_UNAVAILABLE
        }
        // Revocation should not erase a manual choice. Never infer a province from a failed fix.
        if (note == Note.PERMISSION_DENIED && permissionFallback.mode == LocationPreferenceMode.MANUAL_REGION) {
            onQuery(Scope(permissionFallback, note))
            return fetchRegion(requireNotNull(permissionFallback.regionId))
        }
        onQuery(Scope(BrowseScope(LocationPreferenceMode.NATIONWIDE), note))
        return fetchFeatured()
    }

    companion object {
        const val NEARBY_RADIUS_KM = 25.0
        // Even if an OS/device supplies a more precise fix, send only a ~2 km grid point.
        private const val GRID_STEPS_PER_DEGREE = 50.0

        private fun approximate(point: GeoPoint) = GeoPoint(
            latitude = round(point.latitude * GRID_STEPS_PER_DEGREE) / GRID_STEPS_PER_DEGREE,
            longitude = round(point.longitude * GRID_STEPS_PER_DEGREE) / GRID_STEPS_PER_DEGREE
        )
    }
}

internal enum class NearbyPermissionAction { USE_GRANTED_PERMISSION, REQUEST_PERMISSION, OFFER_SETTINGS }

/** Evaluated only after the user taps the nearby action, never on Home entry. */
internal fun nearbyPermissionAction(granted: Boolean, previouslyDenied: Boolean, showRationale: Boolean) = when {
    granted -> NearbyPermissionAction.USE_GRANTED_PERMISSION
    previouslyDenied && !showRationale -> NearbyPermissionAction.OFFER_SETTINGS
    else -> NearbyPermissionAction.REQUEST_PERMISSION
}
