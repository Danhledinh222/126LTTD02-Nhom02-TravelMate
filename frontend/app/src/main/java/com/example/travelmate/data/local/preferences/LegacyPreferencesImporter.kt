package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.DeletedTripEntity
import com.example.travelmate.data.local.entity.DestinationReviewEntity
import com.example.travelmate.data.local.entity.DestinationStateEntity
import com.example.travelmate.data.local.entity.LegacyImportEntity
import com.example.travelmate.data.local.entity.TripVisitEntity
import com.example.travelmate.data.local.entity.UserProfileEntity
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.mapper.RoomMappers
import org.json.JSONArray

/** Nhập từng nhóm dữ liệu khi chuyển nhóm đó sang Room. Không sửa hay xóa SharedPreferences cũ. */
class LegacyPreferencesImporter(
    context: Context,
    private val database: TravelMateDatabase,
    private val importLegacySharedPrefs: Boolean = true
) {
    private val appContext = context.applicationContext

    enum class Source(internal val key: String) {
        TRIPS("trips_v1"),
        TRIP_HISTORY("trip_history_v1"),
        LOCAL_PLACES("local_places_v2"),
        DESTINATION_STATE("destination_state_v1"),
        DESTINATION_REVIEWS("destination_reviews_v1"),
        WEATHER_CACHE("weather_cache_v1"),
        AUTH("auth_v1"),
        PROFILE("profile_v1")
    }

    fun isImported(source: Source): Boolean = database.legacyImportDao().find(source.key) != null

    fun isJournalImportBlocked(): Boolean =
        database.legacyImportDao().find(Source.TRIP_HISTORY.key)?.journalReadOnly == true

    /** Gọi ngoài luồng giao diện; nếu ghi thất bại, dữ liệu và cờ đều được hoàn tác. */
    fun importIfNeeded(vararg sources: Source): Boolean = synchronized(importLock) {
        if (sources.all(::isImported)) return@synchronized true
        database.runInTransaction {
            for (source in sources) {
                if (isImported(source)) continue
                val now = System.currentTimeMillis()
                val journalReadOnly = if (!importLegacySharedPrefs) {
                    // Tài khoản mới/tách biệt không tự gán dữ liệu SharedPreferences cũ của thiết bị.
                    false
                } else {
                    when (source) {
                        Source.TRIPS -> {
                            importTrips(now)
                            false
                        }
                        Source.TRIP_HISTORY -> importTripHistory()
                        Source.LOCAL_PLACES -> {
                            importLocalPlaces()
                            false
                        }
                        Source.DESTINATION_STATE -> {
                            importDestinationState(now)
                            false
                        }
                        Source.DESTINATION_REVIEWS -> {
                            importDestinationReviews()
                            false
                        }
                        Source.WEATHER_CACHE -> {
                            importWeatherCache(now)
                            false
                        }
                        Source.AUTH -> {
                            importAuth(appContext, database)
                            false
                        }
                        Source.PROFILE -> {
                            importProfiles(now)
                            false
                        }
                    }
                }
                database.legacyImportDao().upsert(LegacyImportEntity(source.key, now, journalReadOnly))
            }
        }
        true
    }

    private fun importTrips(now: Long) {
        // Giữ nguyên thứ tự danh sách và các ID chuyến mẫu đã bị xóa.
        val tripsPrefs = appContext.getSharedPreferences(PREFS_TRIPS, Context.MODE_PRIVATE)
        val tripDao = database.tripDao()
        val rawTrips = tripsPrefs.all[KEY_TRIPS] as? String
        val array = rawTrips?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
        val tripIds = mutableSetOf<String>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val decoded = TripStore.decodeLegacyTrip(obj) ?: continue
            if (!tripIds.add(decoded.id)) continue
            val (tripEntity, stopEntities) = RoomMappers.toEntity(
                context = appContext,
                trip = decoded,
                sortOrder = index.toLong(),
                updatedAt = now
            )
            tripDao.saveTripWithStops(tripEntity, stopEntities.distinctBy { it.id })
        }
        val deletedIds = (tripsPrefs.all[KEY_DELETED_TRIPS] as? Set<*>)
            ?.filterIsInstance<String>()
            .orEmpty()
        deletedIds.filter { it.isNotBlank() }.forEach { tripId ->
            tripDao.upsertDeletedTrip(DeletedTripEntity(tripId = tripId, deletedAt = now))
        }
    }

    private fun importTripHistory(): Boolean {
        // Nhập chi phí chuyến đi (giữ ID legacy_$i và bảo toàn dữ liệu ngay cả khi tripId đã xóa).
        val expensesPrefs = appContext.getSharedPreferences(PREFS_EXPENSES, Context.MODE_PRIVATE)
        val expenseDao = database.tripExpenseDao()
        for ((key, value) in expensesPrefs.all) {
            if (!key.startsWith(PREFIX_EXPENSE) || value !is String) continue
            val tripId = key.removePrefix(PREFIX_EXPENSE)
            if (tripId.isBlank()) continue
            val items = TripExpenses.decodeLegacy(value)
            if (items.isNotEmpty()) {
                val reservedIds = items.mapTo(mutableSetOf()) { it.id }
                val importedIds = mutableSetOf<String>()
                val entities = items.mapIndexed { index, item ->
                    // Nếu khóa cũ bị trùng, giữ bản đầu và cấp khóa ổn định cho bản sau thay vì làm mất khoản chi.
                    val uniqueItem = if (importedIds.add(item.id)) item else {
                        var id = "legacy_${index}_duplicate"
                        while (!reservedIds.add(id)) id += "_"
                        item.copy(id = id)
                    }
                    RoomMappers.toEntity(tripId, uniqueItem, index)
                }
                expenseDao.upsertAll(entities)
            }
        }

        // Nhập trạng thái đã ghé thăm (chỉ lấy các stopId có trong visited_<tripId>).
        val visitedPrefs = appContext.getSharedPreferences(PREFS_VISITED, Context.MODE_PRIVATE).all
        val visitDao = database.tripVisitDao()
        for ((key, value) in visitedPrefs) {
            if (!key.startsWith(PREFIX_VISITED) || value !is Set<*>) continue
            val tripId = key.removePrefix(PREFIX_VISITED)
            if (tripId.isBlank()) continue
            val entities = value.mapNotNull { rawStopId ->
                val stopId = rawStopId as? String ?: return@mapNotNull null
                if (stopId.isBlank()) return@mapNotNull null
                val visitDate = (visitedPrefs["date_${tripId}_$stopId"] as? String)
                    ?.takeIf { TripDates.parse(it) != null }
                TripVisitEntity(tripId = tripId, stopId = stopId, visitedDate = visitDate)
            }
            if (entities.isNotEmpty()) visitDao.upsertAll(entities)
        }

        // Nhập nhật ký (giữ nguyên định danh không cắt khoảng trắng, giữ bài mồ côi & stopId cũ).
        val journalDao = database.journalDao()
        val journalSnapshot = JournalStore(appContext).legacySnapshot()
        if (journalSnapshot.entries.isNotEmpty()) {
            journalDao.upsertAll(journalSnapshot.entries.map(RoomMappers::toEntity))
        }
        return !journalSnapshot.writable
    }

    private fun importLocalPlaces() {
        val localPlaceDao = database.localPlaceDao()
        // v1 skipped bundled IDs, including some that are no longer in the catalog. On upgrade,
        // repair only those omissions; don't replay ordinary records already handled by v1.
        val upgradingFromV1 = database.legacyImportDao().find("local_places_v1") != null
        val localPlaces = DestinationLocalData.legacyAll(appContext).filter {
            !upgradingFromV1 || it.id in RETIRED_V1_BUNDLED_IDS || DestinationCatalog.supports(it.id)
        }
        if (localPlaces.isNotEmpty()) {
            localPlaceDao.insertMissing(localPlaces.map { RoomMappers.toEntity(appContext, it) })
        }
    }

    private fun importDestinationState(now: Long) {
        val discoveryPrefs = appContext.getSharedPreferences(PREFS_DISCOVERY, Context.MODE_PRIVATE).all
        val destPrefs = appContext.getSharedPreferences(PREFS_DESTINATIONS, Context.MODE_PRIVATE).all

        val favoriteIds = mutableSetOf<String>()
        if (destPrefs[KEY_FAVORITE_DA_NANG] as? Boolean == true) {
            favoriteIds.add(DestinationCatalog.ID_DA_NANG)
        }
        for ((key, value) in discoveryPrefs) {
            if (!key.startsWith(PREFIX_PLACE) || value !is Boolean || !value) continue
            val id = key.removePrefix(PREFIX_PLACE)
            // Khóa Đà Nẵng cũ chỉ đọc từ favorite_da_nang, không lấy place_da_nang.
            if (id.isNotBlank() && id != DestinationCatalog.ID_DA_NANG) {
                favoriteIds.add(id)
            }
        }

        val visitedIds = mutableSetOf<String>()
        for ((key, value) in destPrefs) {
            if (!key.startsWith(PREFIX_VISITED) || value !is Boolean || !value) continue
            val id = key.removePrefix(PREFIX_VISITED)
            if (id.isNotBlank()) visitedIds.add(id)
        }

        val allIds = favoriteIds + visitedIds
        if (allIds.isNotEmpty()) {
            database.destinationStateDao().upsertAll(
                allIds.map { id ->
                    DestinationStateEntity(
                        destinationId = id,
                        isFavorite = id in favoriteIds,
                        isVisited = id in visitedIds,
                        updatedAt = now
                    )
                }
            )
        }
    }

    private fun importDestinationReviews() {
        val destPrefs = appContext.getSharedPreferences(PREFS_DESTINATIONS, Context.MODE_PRIVATE).all
        val entities = mutableListOf<DestinationReviewEntity>()
        for ((key, value) in destPrefs) {
            if (!key.startsWith(PREFIX_REVIEW_TEXT) || value !is String) continue
            val id = key.removePrefix(PREFIX_REVIEW_TEXT)
            if (id.isBlank()) continue
            val text = value.trim()
            val stars = (destPrefs["$PREFIX_REVIEW_STARS$id"] as? Number)?.toInt() ?: 0
            if (text.isEmpty() || stars !in 1..5) continue
            val timestamp = (destPrefs["$PREFIX_REVIEW_TIME$id"] as? Number)?.toLong()?.takeIf { it > 0L } ?: 0L
            entities.add(
                DestinationReviewEntity(
                    destinationId = id,
                    stars = stars,
                    text = text,
                    timestamp = timestamp
                )
            )
        }
        if (entities.isNotEmpty()) {
            database.destinationReviewDao().upsertAll(entities)
        }
    }

    private fun importWeatherCache(now: Long) {
        val weatherPrefs = appContext.getSharedPreferences(PREFS_WEATHER_CACHE, Context.MODE_PRIVATE).all
        val entities = decodeLegacyWeatherCache(weatherPrefs, now)
        if (entities.isNotEmpty()) {
            database.weatherCacheDao().insertIfAbsent(entities)
        }
    }

    private fun importProfiles(now: Long) {
        val profilePrefs = appContext.getSharedPreferences(PREFS_PROFILES, Context.MODE_PRIVATE).all
        val accountKeys = linkedSetOf<String>()
        for (key in profilePrefs.keys) {
            val sep = key.lastIndexOf(':')
            if (sep <= 0) continue
            val accountKey = key.substring(0, sep)
            val field = key.substring(sep + 1)
            if (accountKey.isNotBlank() && field in PROFILE_FIELDS) {
                accountKeys.add(accountKey)
            }
        }
        if (accountKeys.isEmpty()) return
        val entities = accountKeys.map { accountKey ->
            val interests = (profilePrefs["$accountKey:interests"] as? Set<*>)
                ?.mapNotNull { it as? String }
                ?.filter { it in ProfileStore.INTERESTS }
                ?.sorted()
                ?.let { JSONArray(it).toString() }
            val notifications = (profilePrefs["$accountKey:notifications"] as? Set<*>)
                ?.mapNotNull { it as? String }
                ?.filter { it in ProfileStore.NOTIFICATIONS }
                ?.sorted()
                ?.let { JSONArray(it).toString() }
            UserProfileEntity(
                accountKey = accountKey,
                name = (profilePrefs["$accountKey:name"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                location = (profilePrefs["$accountKey:location"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                avatarUri = profilePrefs["$accountKey:avatar"] as? String,
                interestsJson = interests,
                notificationsJson = notifications,
                locale = (profilePrefs["$accountKey:locale"] as? String)?.takeIf { it == "vi" || it == "en" },
                updatedAt = now
            )
        }
        database.userProfileDao().upsertAll(entities)
    }

    companion object {

        // Historical IDs from the sample trips and stops that v1 treated as bundled. Use only
        // for recovering real preference records; these IDs don't seed or block any places.
        private val RETIRED_V1_BUNDLED_IDS = setOf(
            "hue_da_nang", "quy_nhon",
            "trip_hue_da_nang_0", "trip_hue_da_nang_1", "trip_hue_da_nang_2",
            "trip_hue_da_nang_4", "trip_hue_da_nang_5",
            "trip_quy_nhon_0", "trip_quy_nhon_1", "trip_quy_nhon_2", "trip_quy_nhon_3"
        )

        private const val PREFS_TRIPS = "travelmate_trips"
        private const val KEY_TRIPS = "trips"
        private const val KEY_DELETED_TRIPS = "deleted_trip_ids"
        private const val PREFS_EXPENSES = "travelmate_trip_expenses"
        private const val PREFIX_EXPENSE = "exp_"
        private const val PREFS_VISITED = "travelmate_trip_visited"
        private const val PREFIX_VISITED = "visited_"
        private const val PREFS_DISCOVERY = "discovery_preferences"
        private const val PREFIX_PLACE = "place_"
        private const val PREFS_DESTINATIONS = "travelmate_destinations"
        private const val KEY_FAVORITE_DA_NANG = "favorite_da_nang"
        private const val PREFIX_REVIEW_TEXT = "user_review_text_"
        private const val PREFIX_REVIEW_STARS = "user_review_stars_"
        private const val PREFIX_REVIEW_TIME = "user_review_time_"
        private const val PREFS_PROFILES = "travelmate_profiles"
        private val PROFILE_FIELDS = setOf("name", "location", "avatar", "interests", "notifications", "locale")

        private val importLock = Any()
    }
}
