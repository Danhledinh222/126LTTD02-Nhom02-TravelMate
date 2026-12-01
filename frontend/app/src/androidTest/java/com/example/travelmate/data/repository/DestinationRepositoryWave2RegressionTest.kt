package com.example.travelmate.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.LegacyImportEntity
import com.example.travelmate.data.local.preferences.DestinationLocalData
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class DestinationRepositoryWave2RegressionTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefsPrefix = "wave2_dest_test_${UUID.randomUUID()}"
    private val createdPrefs = mutableSetOf<String>()
    private val accessedPrefs = mutableSetOf<String>()
    private val context = object : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            accessedPrefs.add(name)
            val isolated = "${prefsPrefix}_$name"
            createdPrefs.add(isolated)
            return base.getSharedPreferences(isolated, mode)
        }
    }
    private val db = Room.inMemoryDatabaseBuilder(base, TravelMateDatabase::class.java)
        .addMigrations(TravelMateDatabase.MIGRATION_1_2, TravelMateDatabase.MIGRATION_2_3).build()
    private val importer = LegacyPreferencesImporter(context, db)
    private val executor = Executors.newSingleThreadExecutor()
    private val trips = TripRepository(context, db, importer, executor)
    private val destinations = DestinationRepository(context, db, importer, trips)
    private val reviews = ReviewRepository(context, db, importer, destinations, trips)
    private val legacy get() = context.getSharedPreferences(DestinationLocalData.PREFS_NAME, Context.MODE_PRIVATE)

    @After fun tearDown() {
        executor.shutdownNow()
        db.close()
        createdPrefs.forEach { base.deleteSharedPreferences(it) }
    }

    @Test fun v1UpgradeRecoversEveryValidPreferenceWithoutReplacingRoomEdits() {
        assertLegacyRecovery("local_places_v1")
    }

    @Test fun v2UpgradeAlsoRecoversEveryValidPreferenceWithoutReplacingRoomEdits() {
        assertLegacyRecovery("local_places_v1", "local_places_v2")
    }

    private fun assertLegacyRecovery(vararg previousSources: String) {
        val bundledId = "my_khe"
        val retiredId = "trip_quy_nhon_0"
        val editedId = "son_tra"
        val ordinaryId = "ordinary_legacy_id"
        val oldMarkers = previousSources.map { LegacyImportEntity(it, 123L, false) }
        oldMarkers.forEach { db.legacyImportDao().upsert(it) }
        val edited = DestinationSpec(
            id = editedId,
            name = "Renamed in Room",
            description = "My newer notes",
            locationArea = "My area",
            locationTitle = "Renamed in Room",
            category = "Visit"
        )
        val newerRow = RoomMappers.toEntity(context, edited)
        db.localPlaceDao().upsert(newerRow)
        assertTrue(legacy.edit()
            .putString(bundledId, legacyPlace("My own beach"))
            .putString(retiredId, legacyPlace("My own stop"))
            .putString(editedId, legacyPlace("Obsolete name"))
            .putString(ordinaryId, legacyPlace("My custom place"))
            .putString("invalid_json", "not a place")
            .putString(" ", legacyPlace("Blank ID"))
            .commit())
        val oldPrefs = legacy.all.toMap()

        assertFalse(importer.isImported(LegacyPreferencesImporter.Source.LOCAL_PLACES))
        assertEquals("My own beach", destinations.findLocalPlace(bundledId)?.name)
        assertEquals("My own stop", destinations.findLocalPlace(retiredId)?.name)
        assertEquals("My custom place", destinations.findLocalPlace(ordinaryId)?.name)
        assertEquals(newerRow, db.localPlaceDao().find(editedId))
        assertEquals(setOf(bundledId, retiredId, editedId, ordinaryId), destinations.localPlaces().map { it.id }.toSet())
        assertEquals(setOf(DestinationLocalData.PREFS_NAME), accessedPrefs)
        assertEquals(oldPrefs, legacy.all)
        oldMarkers.forEach { assertEquals(it, db.legacyImportDao().find(it.source)) }
        assertTrue(importer.isImported(LegacyPreferencesImporter.Source.LOCAL_PLACES))

        // A later read with a fresh importer must not replay the preference file.
        assertTrue(legacy.edit().putString("late_record", legacyPlace("Too late")).commit())
        LegacyPreferencesImporter(context, db).importIfNeeded(LegacyPreferencesImporter.Source.LOCAL_PLACES)
        assertNull(db.localPlaceDao().find("late_record"))
    }

    @Test fun freshScopeStartsEmptyWithoutBundledPlacesOrReviews() {
        val isolatedDb = Room.inMemoryDatabaseBuilder(base, TravelMateDatabase::class.java).build()
        val isolatedImporter = LegacyPreferencesImporter(context, isolatedDb, importLegacySharedPrefs = false)
        val isolatedTrips = TripRepository(context, isolatedDb, isolatedImporter, executor, scopeKey = "guest")
        val isolatedDestinations = DestinationRepository(
            context, isolatedDb, isolatedImporter, isolatedTrips, prefsScope = "guest_isolated", legacyPrefsEnabled = false
        )
        val isolatedReviews = ReviewRepository(context, isolatedDb, isolatedImporter, isolatedDestinations, isolatedTrips)
        try {
            assertTrue(isolatedTrips.isScopeCurrent())
            assertTrue(isolatedDestinations.localPlaces().isEmpty())
            assertTrue(isolatedDestinations.places().isEmpty())
            assertTrue(isolatedDestinations.saved().isEmpty())
            assertTrue(isolatedDestinations.visited().isEmpty())
            assertTrue(isolatedReviews.ownReviews().isEmpty())
            assertNull(isolatedDestinations.getDestination("my_khe"))
            assertNull(isolatedDestinations.getDestination("da_nang"))
            assertNull(isolatedDestinations.getDestination("trip_quy_nhon_0"))
            assertNull(isolatedReviews.reviewPlace("my_khe"))
        } finally {
            isolatedDb.close()
        }
    }

    @Test fun bareAndCatalogIdsStayDistinctAndInsertMissingProtectsNewerRoomEdits() {
        val bareId = "my_khe"
        val namespacedId = CatalogPlace.SAVED_STATE_PREFIX + bareId
        val custom = DestinationSpec(
            id = bareId,
            name = "My beach",
            regionBadge = "My area",
            description = "My notes",
            locationArea = "My area",
            locationTitle = "My beach",
            category = "Beach",
            latitude = 16.0,
            longitude = 108.2,
            hasExplicitCoordinates = false
        )
        destinations.saveLocalPlace(custom)
        val savedCustom = requireNotNull(destinations.findLocalPlace(bareId))
        assertNull(savedCustom.latitude)
        assertNull(savedCustom.longitude)

        val edited = savedCustom.copy(name = "My renamed beach", description = "Updated notes")
        destinations.saveLocalPlace(edited)
        destinations.rememberStopIfMissing(savedCustom.copy(name = "Stale stop snapshot"))
        assertEquals(edited, destinations.getDestination(bareId))
        assertEquals(edited.name, destinations.places().single { it.id == bareId }.title)

        val catalogStop = TripStop(
            title = "Catalog stop",
            category = "Biển",
            image = R.drawable.bg_place_placeholder,
            description = "Snapshot from catalog",
            placeId = namespacedId,
            imageUrl = "https://example.org/beach.jpg",
            latitude = 16.06,
            longitude = 108.24
        )
        val trip = ManualTrip(
            name = "Snapshot trip",
            destinationId = "catalog:da_nang",
            destinationName = "Đà Nẵng",
            startDate = "2026-12-05",
            endDate = "2026-12-06",
            budget = 1_000_000,
            people = 1,
            travelType = "Một mình",
            interests = emptyList(),
            pace = "Cân bằng",
            stops = listOf(catalogStop)
        )
        assertTrue(trips.saveTrip(trip))
        assertEquals("My renamed beach", destinations.getDestination(bareId)?.name)
        val resolvedCatalogStop = requireNotNull(destinations.getDestination(namespacedId))
        assertEquals("Catalog stop", resolvedCatalogStop.name)
        assertEquals("Snapshot from catalog", resolvedCatalogStop.description)
        assertEquals("https://example.org/beach.jpg", resolvedCatalogStop.imageUrl)
        assertEquals(16.06, requireNotNull(resolvedCatalogStop.latitude), 0.0)
        assertEquals(108.24, requireNotNull(resolvedCatalogStop.longitude), 0.0)

        val retired = edited.copy(id = "trip_quy_nhon_0", name = "My recovered stop")
        destinations.rememberStopIfMissing(retired)
        destinations.rememberStopIfMissing(retired.copy(name = "Stale itinerary snapshot"))
        assertEquals(retired, destinations.getDestination(retired.id))
    }

    @Test fun privateStateAndReviewsWithoutMetadataPreserveCountsAndNeutralLabels() {
        val neutralLabel = base.getString(R.string.recorded_place_unavailable)
        val missingBareId = "missing_local_${UUID.randomUUID()}"
        val visitedOnlyId = "visited_only_${UUID.randomUUID()}"
        val missingCatalogId = "public_place_42"
        val missingReviewId = "missing_review_${UUID.randomUUID()}"

        destinations.setFavorite(missingBareId, true)
        destinations.setVisited(missingBareId, true)
        destinations.setVisited(visitedOnlyId, true)
        destinations.setFavorite(CatalogPlace.SAVED_STATE_PREFIX + missingCatalogId, true)
        reviews.save(missingReviewId, 5, "Đánh giá vẫn còn nguyên vẹn")

        assertEquals(setOf(missingBareId, CatalogPlace.SAVED_STATE_PREFIX + missingCatalogId), destinations.favoriteIds())
        assertEquals(listOf(missingCatalogId), destinations.savedCatalogIds())
        assertEquals(listOf(missingBareId to neutralLabel), destinations.saved().map { it.id to it.title })
        assertEquals(
            mapOf(missingBareId to neutralLabel, visitedOnlyId to neutralLabel),
            destinations.visited().associate { it.id to it.title }
        )
        assertTrue(destinations.localPlaces().none { it.id == CatalogPlace.SAVED_STATE_PREFIX + missingCatalogId })

        val ownReviews = reviews.ownReviews()
        assertEquals(1, ownReviews.size)
        assertEquals(missingReviewId, ownReviews.single().first.id)
        assertEquals(neutralLabel, ownReviews.single().first.name)
        assertEquals("Đánh giá vẫn còn nguyên vẹn", ownReviews.single().second.text)
        assertEquals(neutralLabel, reviews.reviewPlace(missingReviewId)?.name)
        assertEquals(neutralLabel, reviews.reviewPlace(missingBareId)?.name)
        assertEquals(neutralLabel, reviews.reviewPlace(visitedOnlyId)?.name)
        assertNull(reviews.reviewPlace("never_recorded_${UUID.randomUUID()}"))
    }

    @Test fun exactIdResolutionPrefersLocalPlaceThenRecordedStopThenNeutralPlaceholder() {
        val neutralLabel = base.getString(R.string.recorded_place_unavailable)
        val localWinsId = "local_and_stop_${UUID.randomUUID()}"
        val stopOnlyId = "stop_only_${UUID.randomUUID()}"
        val orphanId = "orphan_${UUID.randomUUID()}"
        val unrelatedId = "unrelated_${UUID.randomUUID()}"

        val trip = ManualTrip(
            name = "Recorded trip",
            destinationId = "da_nang",
            destinationName = "Đà Nẵng",
            startDate = "2026-12-05",
            endDate = "2026-12-06",
            budget = 1_500_000,
            people = 2,
            travelType = "Bạn bè",
            interests = emptyList(),
            pace = "Cân bằng",
            stops = listOf(
                TripStop(
                    title = "Stop Snapshot Name",
                    category = "Khám phá",
                    image = R.drawable.bg_place_placeholder,
                    description = "From trip stop",
                    placeId = localWinsId
                ),
                TripStop(
                    title = "Stop Only Name",
                    category = "Ẩm thực",
                    image = R.drawable.bg_place_placeholder,
                    description = "Only in trip stop",
                    placeId = stopOnlyId
                )
            )
        )
        assertTrue(trips.saveTrip(trip))
        destinations.saveLocalPlace(
            DestinationSpec(
                id = localWinsId,
                name = "Edited Local Name",
                description = "From local_places",
                locationArea = "Đà Nẵng",
                locationTitle = "Edited Local Name",
                category = "Khám phá"
            )
        )

        for (id in listOf(localWinsId, stopOnlyId, orphanId)) {
            destinations.setFavorite(id, true)
            destinations.setVisited(id, true)
            reviews.save(id, 4, "Review for $id")
        }

        val expectedNames = mapOf(
            localWinsId to "Edited Local Name",
            stopOnlyId to "Stop Only Name",
            orphanId to neutralLabel
        )
        assertEquals(expectedNames, destinations.saved().associate { it.id to it.title })
        assertEquals(expectedNames, destinations.visited().associate { it.id to it.title })
        assertEquals(expectedNames, reviews.ownReviews().associate { it.first.id to it.first.name })
        assertNull(destinations.getDestination(unrelatedId))
        assertNull(reviews.reviewPlace(unrelatedId))
    }

    private fun legacyPlace(name: String) = JSONObject()
        .put("name", name).put("description", "Legacy notes").put("category", "Visit")
        .put("area", "My area").put("image", 0).put("budget", "120000").toString()
}
