package com.example.travelmate.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.DestinationStateEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.R
import com.example.travelmate.data.mapper.toDestinationSpec
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.TravelPlace
import java.util.concurrent.Callable

/**
 * Kho lưu trữ thống nhất cho danh mục điểm đến, địa điểm tự tạo và trạng thái yêu thích/đã ghé trong Room.
 */
class DestinationRepository(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val tripRepository: TripRepository,
    private val prefsScope: String? = null,
    private val legacyPrefsEnabled: Boolean = true
) {
    constructor(context: Context) : this(
        context.applicationContext,
        TravelMateDatabase.getInstance(context.applicationContext),
        LegacyPreferencesImporter(
            context.applicationContext,
            TravelMateDatabase.getInstance(context.applicationContext)
        ),
        TripRepository.from(context.applicationContext)
    )

    private val appContext = context.applicationContext
    private val localPlaceDao = database.localPlaceDao()
    private val stateDao = database.destinationStateDao()
    private val discoveryPrefs: SharedPreferences by lazy {
        val name = if (prefsScope.isNullOrBlank()) PREFS_DISCOVERY else "${PREFS_DISCOVERY}_$prefsScope"
        appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    }
    private val destPrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_DESTINATIONS, Context.MODE_PRIVATE)
    }

    fun getDestination(id: String): DestinationSpec? =
        if (id.isBlank()) null else findLocalPlace(id) ?: recordedStops(setOf(id))[id]

    fun findLocalPlace(id: String): DestinationSpec? {
        if (id.isBlank()) return null
        return withLocalPlaces {
            localPlaceDao.find(id)?.let { RoomMappers.toDomain(appContext, it) }
        }
    }

    fun saveLocalPlace(spec: DestinationSpec) {
        if (spec.id.isBlank()) return
        withLocalPlaces {
            localPlaceDao.upsert(RoomMappers.toEntity(appContext, spec))
        }
    }

    /** Opening a stop is not an edit. Only store its snapshot if there is no detail to open yet. */
    internal fun rememberStopIfMissing(spec: DestinationSpec) {
        if (spec.id.isBlank()) return
        withLocalPlaces {
            localPlaceDao.insertMissing(listOf(RoomMappers.toEntity(appContext, spec)))
        }
    }

    fun localPlaces(): List<DestinationSpec> = withLocalPlaces {
        localPlaceDao.getAll().map { RoomMappers.toDomain(appContext, it) }
    }

    /** Only explicitly recorded trip stops, and only for the requested identities. */
    private fun recordedStops(ids: Set<String>): Map<String, DestinationSpec> {
        if (ids.isEmpty()) return emptyMap()
        return buildMap {
            for (trip in tripRepository.allTrips()) for (stop in trip.stops) {
                val id = stop.stablePlaceId ?: continue
                if (id in ids && id !in this) put(id, stop.toDestinationSpec(trip.destinationName, trip.destinationId))
            }
        }
    }

    /** Collection rows remain actionable even when only the user's state/review survives. */
    internal fun recordedPlaces(ids: Set<String>): List<DestinationSpec> {
        if (ids.isEmpty()) return emptyList()
        val local = localPlaces().associateBy { it.id }
        val stops = recordedStops(ids - local.keys)
        return ids.map { id -> local[id] ?: stops[id] ?: unavailablePlace(id) }
    }

    internal fun unavailablePlace(id: String) = DestinationSpec(
        id = id, name = appContext.getString(R.string.recorded_place_unavailable), image = R.drawable.bg_place_placeholder
    )

    fun places(): List<TravelPlace> = withLocalPlaces { placesInternal() }

    fun isFavorite(id: String): Boolean {
        if (id.isBlank()) return false
        return withDestinationState { stateDao.find(id)?.isFavorite == true }
    }

    fun setFavorite(id: String, favorite: Boolean): Boolean {
        if (id.isBlank()) return false
        return withDestinationState {
            database.runInTransaction(Callable {
                val current = stateDao.find(id)
                stateDao.upsert(
                    DestinationStateEntity(
                        destinationId = id,
                        isFavorite = favorite,
                        isVisited = current?.isVisited ?: false,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                true
            })
        }
    }

    fun toggleFavorite(id: String): Boolean {
        if (id.isBlank()) return false
        return withDestinationState {
            database.runInTransaction(Callable {
                val current = stateDao.find(id)
                val next = !(current?.isFavorite ?: false)
                stateDao.upsert(
                    DestinationStateEntity(
                        destinationId = id,
                        isFavorite = next,
                        isVisited = current?.isVisited ?: false,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                next
            })
        }
    }

    fun isVisited(id: String): Boolean {
        if (id.isBlank()) return false
        return withDestinationState { stateDao.find(id)?.isVisited == true }
    }

    fun setVisited(id: String, visited: Boolean): Boolean {
        if (id.isBlank()) return false
        return withDestinationState {
            database.runInTransaction(Callable {
                val current = stateDao.find(id)
                stateDao.upsert(
                    DestinationStateEntity(
                        destinationId = id,
                        isFavorite = current?.isFavorite ?: false,
                        isVisited = visited,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                true
            })
        }
    }

    fun toggleVisited(id: String): Boolean {
        if (id.isBlank()) return false
        return withDestinationState {
            database.runInTransaction(Callable {
                val current = stateDao.find(id)
                val next = !(current?.isVisited ?: false)
                stateDao.upsert(
                    DestinationStateEntity(
                        destinationId = id,
                        isFavorite = current?.isFavorite ?: false,
                        isVisited = next,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                next
            })
        }
    }

    fun favoriteIds(): Set<String> = withDestinationState { stateDao.getFavoriteIds().toSet() }

    fun savedCatalogIds(): List<String> = withDestinationState {
        stateDao.getFavoriteIds().mapNotNull { id ->
            if (id.startsWith(com.example.travelmate.domain.model.CatalogPlace.SAVED_STATE_PREFIX)) {
                id.removePrefix(com.example.travelmate.domain.model.CatalogPlace.SAVED_STATE_PREFIX)
                    .trim()
                    .takeIf { it.isNotEmpty() }
            } else {
                null
            }
        }
    }

    fun visitedIds(): Set<String> = withDestinationState { stateDao.getVisitedIds().toSet() }

    // Public favorites resolve through CatalogRepository, not a local snapshot.
    fun saved(): List<TravelPlace> = recordedPlaces(favoriteIds().filterNot { it.startsWith(CatalogPlace.SAVED_STATE_PREFIX) }.toSet())
        .map { it.asTravelPlace() }

    fun visited(): List<TravelPlace> = recordedPlaces(visitedIds()).map { it.asTravelPlace() }

    fun selectedCategory(): Int = discoveryPrefs.getInt(KEY_LAST_CATEGORY, -1)

    fun selectCategory(category: Int) {
        discoveryPrefs.edit().putInt(KEY_LAST_CATEGORY, category).apply()
    }

    fun legacyTripNames(): Set<String> {
        if (!legacyPrefsEnabled) return emptySet()
        return destPrefs.all.asSequence().filter { it.key.startsWith("saved_trips_") }
            .flatMap { (it.value as? Set<*>)?.filterIsInstance<String>().orEmpty().asSequence() }
            .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun DestinationSpec.asTravelPlace() = TravelPlace(
        id = id,
        title = name,
        subtitle = highlights,
        image = image.takeIf { it != 0 } ?: R.drawable.bg_place_placeholder,
        categoryId = 0,
        imageUrl = imageUrl
    )

    private fun placesInternal() = localPlaceDao.getAll().map { RoomMappers.toDomain(appContext, it).asTravelPlace() }

    private fun <T> withLocalPlaces(block: () -> T): T = tripRepository.runOnIo {
        legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.LOCAL_PLACES)
        block()
    }

    private fun <T> withDestinationState(block: () -> T): T = tripRepository.runOnIo {
        legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.DESTINATION_STATE)
        block()
    }

    companion object {
        const val PREFS_DISCOVERY = "discovery_preferences"
        const val PREFS_DESTINATIONS = "travelmate_destinations"
        const val KEY_LAST_CATEGORY = "last_category"

        fun from(context: Context): DestinationRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.destinationRepository
            val database = TravelMateDatabase.getInstance(appContext)
            return DestinationRepository(
                context = appContext,
                database = database,
                legacyImporter = LegacyPreferencesImporter(appContext, database),
                tripRepository = TripRepository.from(appContext)
            )
        }
    }
}
