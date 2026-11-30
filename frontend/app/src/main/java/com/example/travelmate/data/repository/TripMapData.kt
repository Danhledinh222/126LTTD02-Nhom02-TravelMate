package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.StopCoordinates
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.validation.TripLifecycle
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.FileNotFoundException
import java.io.IOException

/** Read-only projection. A marker belongs to a stop occurrence, not to its place or title. */
object TripMapData {
    data class Point(val latitude: Double, val longitude: Double) {
        companion object {
            fun from(lat: Double?, lng: Double?): Point? =
                StopCoordinates.from(lat, lng)?.let { Point(it.latitude, it.longitude) }
        }
    }

    enum class Source { SNAPSHOT, CATALOG_CACHE, CATALOG, SAVED_PLACE }

    data class Stop(
        val stop: TripStop,
        val day: Int,
        val date: String,
        val visited: Boolean,
        val point: Point? = null,
        val source: Source? = null,
        val pendingCatalogId: String? = null,
        val lookupFailed: Boolean = false
    )

    data class Route(val stops: List<Stop>, val readFailed: Boolean = false) {
        // Never deduplicate by coordinate: two distinct visits can be at the same place.
        val points = stops.mapNotNull { it.point }
        val loading = stops.any { it.pendingCatalogId != null }
        val failed = stops.count { it.lookupFailed }
        val cached = stops.count { it.source == Source.CATALOG_CACHE }
        val canRetry = readFailed || failed > 0
    }

    fun stops(context: Context, trip: ManualTrip, visitedOnly: Boolean, selectedDay: Int = -1): List<Stop> =
        stops(TripRepository.from(context), trip, visitedOnly, selectedDay)

    internal fun stops(trips: TripRepository, trip: ManualTrip, visitedOnly: Boolean, selectedDay: Int): List<Stop> =
        timeline(trip, trips.visitDates(trip.id), visitedOnly, selectedDay, TripHistoryData.today())

    internal fun timeline(
        trip: ManualTrip, visits: Map<String, String?>, visitedOnly: Boolean, selectedDay: Int, today: String
    ): List<Stop> {
        val confirmedOnly = visitedOnly || TripLifecycle.isPast(trip, today)
        return trip.stops.mapNotNull { stop ->
            // A legacy visit with a null date is still a confirmed visit (membership, not the date value).
            val visited = stop.id in visits
            if (confirmedOnly && !visited) return@mapNotNull null
            val recorded = visits[stop.id]?.takeIf { confirmedOnly &&
                TripDates.parse(it) != null && it >= trip.startDate && it <= (trip.endedOn ?: trip.endDate)
            }
            val day = recorded?.let { TripDates.days(trip.startDate, it) - 1 } ?: stop.day
            if (selectedDay >= 0 && selectedDay != day) return@mapNotNull null
            Stop(stop, day, recorded ?: TripDates.plus(trip.startDate, stop.day), visited)
        }.sortedWith(compareBy<Stop> { it.day }.thenBy { it.stop.time }) // stable itinerary order for ties
    }

    fun dayCount(trip: ManualTrip): Int = TripDates.days(trip.startDate, trip.endDate)

    private fun stablePlaceId(stop: TripStop): String? = stop.placeId?.takeIf { it.isNotBlank() && it != "null" }
        // Legacy custom stop details are explicitly saved under this deterministic local-place key.
        ?: stop.id.takeIf { it.isNotBlank() }?.let { if (it.startsWith("custom_")) it else "custom_$it" }

    private fun verified(id: String, place: CatalogPlace?): Point? = place?.takeIf {
        it.id == id && TripDates.parse(it.verifiedOn) != null && it.sourceUrl.isNotBlank()
    }?.let { Point.from(it.latitude, it.longitude) }

    /** Uses only the caller's scoped local-place table, never a combined local/bundled destination lookup. */
    internal fun preview(
        stops: List<Stop>, cached: (String) -> CatalogPlace?, saved: (String) -> Point?
    ) = Route(stops.map { row ->
        val snapshot = Point.from(row.stop.latitude, row.stop.longitude)
        if (snapshot != null) return@map row.copy(point = snapshot, source = Source.SNAPSHOT)
        val stableId = stablePlaceId(row.stop) ?: return@map row
        if (stableId.startsWith(CatalogPlace.SAVED_STATE_PREFIX)) {
            val id = stableId.removePrefix(CatalogPlace.SAVED_STATE_PREFIX).takeIf { it.isNotBlank() } ?: return@map row
            val point = verified(id, cached(id))
            if (point == null) row.copy(pendingCatalogId = id) else row.copy(point = point, source = Source.CATALOG_CACHE)
        } else {
            saved(stableId)?.let { row.copy(point = it, source = Source.SAVED_PLACE) } ?: row
        }
    })

    internal suspend fun resolve(
        preview: Route, fetch: suspend (String) -> CatalogPlace, saved: (String) -> Point?
    ): Route = coroutineScope {
        val results = mutableMapOf<String, Pair<Point?, Boolean>>()
        // Only missing *place* lookups are coalesced. Preserve every stop instance and its order below.
        preview.stops.mapNotNull { it.pendingCatalogId }.distinct().chunked(4).forEach { batch ->
            batch.map { id -> async {
                id to try {
                    val point = verified(id, fetch(id))
                    (point to (point == null))
                } catch (_: FileNotFoundException) {
                    (null to false) // Deleted place: no verified location, not a connectivity failure.
                } catch (_: IOException) {
                    (null to true)
                }
            } }.awaitAll().forEach { (id, result) -> results[id] = result }
        }
        Route(preview.stops.map { row ->
            val id = row.pendingCatalogId ?: return@map row
            val (catalog, failed) = results.getValue(id)
            val local = if (catalog == null) saved(CatalogPlace.SAVED_STATE_PREFIX + id) else null
            row.copy(point = catalog ?: local, source = when {
                catalog != null -> Source.CATALOG
                local != null -> Source.SAVED_PLACE
                else -> null
            }, pendingCatalogId = null, lookupFailed = failed)
        }, preview.readFailed)
    }
}
