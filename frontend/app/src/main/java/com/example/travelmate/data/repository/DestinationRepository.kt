package com.example.travelmate.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.DestinationStateEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.local.seed.DiscoveryCatalog
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.DiscoveryPlace
import com.example.travelmate.domain.model.TravelPlace
import com.example.travelmate.ui.destination.DestinationAdapters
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
        findLocalPlace(id) ?: DestinationCatalog.find(id)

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
        if (spec.id.isBlank() || DestinationCatalog.supports(spec.id)) return
        withLocalPlaces {
            localPlaceDao.insertMissing(listOf(RoomMappers.toEntity(appContext, spec)))
        }
    }

    fun localPlaces(): List<DestinationSpec> = withLocalPlaces {
        localPlaceDao.getAll().map { RoomMappers.toDomain(appContext, it) }
    }

    fun allDestinationSpecs(): List<DestinationSpec> =
        (localPlaces() + DestinationCatalog.entries).distinctBy { it.id }

    fun discoveryPlaces(): List<DiscoveryPlace> =
        DiscoveryCatalog.categories.flatMap { it.places }.distinctBy { it.id }

    fun resolveDiscoverySpec(place: DiscoveryPlace, categoryTitle: String): DestinationSpec =
        getDestination(place.id) ?: DestinationAdapters.fromDiscovery(place, categoryTitle)

    fun mapDestinations(areaId: String, categoryFilter: String): List<DestinationSpec> {
        val specs = allDestinationSpecs().associateBy { it.id }
        val discovery = DiscoveryCatalog.categories
            .filter { categoryFilter == "ALL" || it.title == categoryFilter }
            .flatMap { category -> category.places.mapNotNull { specs[it.id] } }
        val extraPlaces = specs.values.filter {
            it.latitude != null && it.longitude != null && (categoryFilter == "ALL" || it.category == categoryFilter)
        }
        return (discovery + extraPlaces)
            .filter { areaId.isBlank() || it.areaId == areaId }
            .distinctBy { it.id }
    }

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

    fun saved(): List<TravelPlace> = tripRepository.runOnIo {
        legacyImporter.importIfNeeded(
            LegacyPreferencesImporter.Source.LOCAL_PLACES,
            LegacyPreferencesImporter.Source.DESTINATION_STATE
        )
        val favoriteIds = stateDao.getFavoriteIds().toSet()
        placesInternal().filter { it.id in favoriteIds }
    }

    fun visited(): List<TravelPlace> = tripRepository.runOnIo {
        legacyImporter.importIfNeeded(
            LegacyPreferencesImporter.Source.LOCAL_PLACES,
            LegacyPreferencesImporter.Source.DESTINATION_STATE
        )
        val visitedIds = stateDao.getVisitedIds().toSet()
        placesInternal().filter { it.id in visitedIds }
    }

    fun selectedCategory(): Int = discoveryPrefs.getInt(KEY_LAST_CATEGORY, -1)

    fun selectCategory(category: Int) {
        discoveryPrefs.edit().putInt(KEY_LAST_CATEGORY, category).apply()
    }

    fun categoryFor(query: String, selectedCategory: Int): Int =
        DiscoveryCatalog.inferCategory(query, selectedCategory)

    fun legacyTripNames(): Set<String> {
        if (!legacyPrefsEnabled) return emptySet()
        return destPrefs.all.asSequence().filter { it.key.startsWith("saved_trips_") }
            .flatMap { (it.value as? Set<*>)?.filterIsInstance<String>().orEmpty().asSequence() }
            .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun placesInternal(): List<TravelPlace> {
        val categoryPlaces = DiscoveryCatalog.categories.flatMap { category ->
            category.places.map { TravelPlace(it.id, it.name, it.type, it.image, category.index) }
        }
        val local = localPlaceDao.getAll().map { RoomMappers.toDomain(appContext, it) }
        val localPlaces = local.map { TravelPlace(it.id, it.name, it.highlights, it.image, 0) }
        return (localPlaces + categoryPlaces + DestinationCatalog.entries.map { TravelPlace(it.id, it.name, it.highlights, it.image, 0) })
            .distinctBy { it.id }
    }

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
