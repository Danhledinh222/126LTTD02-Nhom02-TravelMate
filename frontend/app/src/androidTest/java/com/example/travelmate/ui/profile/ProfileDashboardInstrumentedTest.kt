package com.example.travelmate.ui.profile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.TripEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ProfileRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class ProfileDashboardInstrumentedTest {
    @Test fun guestDashboardShowsOnlyPersistedRecordsEvenWhenLegacyAndCatalogIdsOverlap() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val auth = AuthRepository.from(context)
        auth.logout()
        val database = Room.inMemoryDatabaseBuilder(context, TravelMateDatabase::class.java)
            .addMigrations(TravelMateDatabase.MIGRATION_1_2).build()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val importer = LegacyPreferencesImporter(context, database, importLegacySharedPrefs = false)
            val trips = TripRepository(context, database, importer, executor, scopeKey = "guest")
            val destinations = DestinationRepository(context, database, importer, trips, legacyPrefsEnabled = false)
            val reviews = ReviewRepository(context, database, importer, destinations, trips)
            val profiles = ProfileRepository(context, database, importer, auth, destinations, reviews, trips)

            val empty = profiles.dashboard()
            assertEquals(0, empty.tripCount)
            assertTrue(empty.completed.isEmpty() && empty.upcoming.isEmpty())
            assertEquals(0, empty.totalSavedCount)
            assertTrue(empty.location.isEmpty())
            assertTrue(empty.interests.isEmpty())
            profiles.saveInterests(setOf("culture"))
            assertEquals(setOf("culture"), profiles.dashboard().interests)
            assertNull(reviews.ownReview("my_khe"))
            assertTrue(reviews.reviews("my_khe").isEmpty())
            assertNull(reviews.ownReview("missing_destination"))
            assertTrue(reviews.reviews("missing_destination").isEmpty())

            // Saving an edited legacy itinerary made it user data, even if its ID looks like a sample.
            database.tripDao().upsertTrip(TripEntity(
                id = "sample_hue_da_nang", name = "My edited trip", destinationId = "legacy", destinationName = "Huế",
                startDate = "2001-01-01", endDate = "2001-01-02", endedOn = null, budget = 0L,
                people = 1, travelType = "", interestsJson = "[]", pace = "", sortOrder = 0L, updatedAt = 1L
            ))
            destinations.setFavorite("my_khe", true)
            destinations.setFavorite("catalog:my_khe", true)
            destinations.setVisited("my_khe", true)
            reviews.save("my_khe", 4, "My own review")
            val persisted = profiles.dashboard()
            assertEquals(1, persisted.tripCount)
            assertEquals("My edited trip", persisted.completed.single().name)
            assertTrue(persisted.upcoming.isEmpty())
            assertEquals("my_khe", persisted.saved.single().id)
            assertEquals(listOf("my_khe"), persisted.savedCatalogIds)
            assertEquals(2, persisted.totalSavedCount)
            assertEquals("my_khe", persisted.visited.single().id)
            assertEquals("My own review", persisted.reviews.single().second.text)
            val myKheReviews = reviews.reviews("my_khe")
            assertEquals(1, myKheReviews.size)
            assertTrue(myKheReviews.single().own)
            assertEquals("My own review", myKheReviews.single().text)
        } finally {
            database.close()
            executor.shutdownNow()
        }
    }
}
