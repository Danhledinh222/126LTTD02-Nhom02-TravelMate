package com.example.travelmate.data.repository

import android.widget.ImageView
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.DeletedTripEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseSession.Identity
import com.example.travelmate.data.remote.FirebaseUserInfo
import com.example.travelmate.data.remote.GatewayResult
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.data.repository.TripRepository.RemoteOpResult
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.trip.TripImages
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TripRepositoryWave2RegressionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val databases = mutableListOf<TravelMateDatabase>()
    private val auth = FakeAuthGateway()
    private val session = FirebaseSession(auth)

    @After
    fun tearDown() {
        networkExecutor.shutdownNow()
        ioExecutor.shutdownNow()
        databases.forEach { it.close() }
    }

    @Test
    fun guestAndDemoNeverInjectOrMaterializeMissingSamples() {
        for (identity in listOf(Identity.Guest, Identity.Demo("Demo"))) {
            session.switchTo(identity)
            val (trips, journals) = createScope(identity)
            val sample = legacyIdTrip()
            val planningId = "initial_planning_da_lat"

            assertTrue(trips.allIncludingDefaults().isEmpty())
            val dashboard = trips.dashboard("2026-09-01")
            assertTrue(dashboard.trips.isEmpty())
            assertTrue(dashboard.upcoming.isEmpty())
            assertTrue(dashboard.past.isEmpty())
            assertTrue(dashboard.planning.isEmpty())
            assertTrue(trips.upcoming().isEmpty())
            assertTrue(trips.inPlanning().isEmpty())
            assertTrue(trips.past("2099-01-01").isEmpty())
            assertEquals(RemoteOpResult.Success(emptyList<ManualTrip>()), awaitResult(trips::refreshTripsAsync))

            assertNull(trips.resolveTrip(planningId))
            assertNull(trips.resolveTrip(sample.id))
            assertTrue((awaitResult { trips.loadTripDetailAsync(sample.id, it) } as RemoteOpResult.Error).isNotFound)
            assertTrue((awaitResult { trips.renameTripAsync(planningId, "New name", it) } as RemoteOpResult.Error).isNotFound)
            assertFalse(trips.deleteTrip(planningId))
            assertTrue(awaitResult { trips.deleteTripAsync(sample.id, it) } is RemoteOpResult.Error)
            assertTrue(trips.storedTripIds().isEmpty())
            assertTrue(trips.deletedTripIds().isEmpty())

            val review = TripHistoryData.review(sample, trips, journals)
            assertTrue(review.visitedStops.isEmpty())
            assertNull(review.actualEnd)
            assertTrue(review.expenses.isEmpty())
        }
    }

    @Test
    fun persistedTripWinsOverSampleIdAndLegacyTombstone() {
        session.switchTo(Identity.Guest)
        val (trips, journals, database) = createScope(Identity.Guest)
        val trip = legacyIdTrip().copy(
            name = "My saved trip",
            startDate = "2025-05-01",
            endDate = "2025-05-03",
            endedOn = "2025-05-02",
            stops = listOf(stop("saved-stop"), stop("sample_hdn_1"))
        )
        val (row, stops) = RoomMappers.toEntity(context, trip, sortOrder = 0L)
        database.tripDao().saveTripWithStops(row, stops)
        database.tripDao().upsertDeletedTrip(DeletedTripEntity(trip.id, 1L))
        trips.markVisited(trip.id, "saved-stop", true, "2025-05-01")
        val expense = ExpenseItem("Ticket", 150_000L, "01/05/2025", stopId = "saved-stop")
        trips.saveExpense(trip.id, expense)

        val resolved = requireNotNull(trips.resolveTrip(trip.id))
        assertEquals(trip.name, resolved.name)
        assertEquals(trip.stops, resolved.stops)
        assertEquals(listOf(resolved), trips.past("2026-01-01"))
        val detail = awaitResult { trips.loadTripDetailAsync(trip.id, it) }
        assertEquals(RemoteOpResult.Success(TripRepository.TripDetailSnapshot(resolved, listOf(expense))), detail)
        val review = TripHistoryData.review(resolved, trips, journals)
        assertEquals(listOf("saved-stop"), review.visitedStops.map { it.id })
        assertEquals(trip.endedOn, review.actualEnd)
        assertEquals(listOf(expense), review.expenses)

        val rename = awaitResult { trips.renameTripAsync(trip.id, "Renamed", it) }
        assertTrue(rename is RemoteOpResult.Success)
        val renamed = requireNotNull(trips.resolveTrip(trip.id))
        assertEquals(trip.stops, renamed.stops)
        assertEquals(listOf("saved-stop"), TripHistoryData.review(renamed, trips, journals).visitedStops.map { it.id })

        assertEquals(RemoteOpResult.Success(Unit), awaitResult { trips.deleteTripAsync(trip.id, it) })
        assertNull(trips.resolveTrip(trip.id))
        assertTrue(trips.allIncludingDefaults().isEmpty())
        assertFalse(trips.deleteTrip(trip.id))
    }

    @Test
    fun firebaseUsesServerResultsAndDoesNotExposeGuestOrDemoRecords() {
        val (guest, _, guestDb) = createScope(Identity.Guest)
        val (demo, _, demoDb) = createScope(Identity.Demo("Demo"))
        val sample = legacyIdTrip()
        guestDb.tripDao().upsertTrip(RoomMappers.toEntity(context, sample.copy(name = "Guest trip"), 0L).first)
        demoDb.tripDao().upsertTrip(RoomMappers.toEntity(context, sample.copy(name = "Demo trip"), 0L).first)

        val identity = Identity.Online(UUID.randomUUID().toString(), "user@example.com", "User")
        auth.user = FirebaseUserInfo(identity.uid, identity.email, identity.name, null)
        session.switchTo(identity)
        val api = TravelMateApiClient("https://api.travelmate.example", object : TravelMateApiClient.HttpTransport {
            override fun execute(method: String, url: String, idToken: String, body: String?): TravelMateApiClient.ApiResponse {
                assertEquals("fake-token", idToken)
                assertEquals("GET", method)
                return TravelMateApiClient.ApiResponse(200, "[]")
            }

            override fun executeMultipart(
                method: String,
                url: String,
                idToken: String,
                file: TravelMateApiClient.MultipartFile,
                fields: Map<String, String>
            ): TravelMateApiClient.ApiResponse = error("Unexpected upload")
        })
        val (online, _) = createScope(identity, TripRemoteGateway(api, session))
        assertTrue(online.isScopeCurrent())
        assertEquals(RemoteOpResult.Success(emptyList<Any>()), awaitResult(online::refreshTripsAsync))
        assertNull(online.resolveTrip(sample.id))
        assertTrue((awaitResult { online.loadTripDetailAsync(sample.id, it) } as RemoteOpResult.Error).isNotFound)
        assertTrue((awaitResult { online.deleteTripAsync(sample.id, it) } as RemoteOpResult.Error).isNotFound)
        assertTrue(guest.allTrips().isEmpty())
        assertTrue(demo.allTrips().isEmpty())
        assertFalse(guest.deleteTrip(sample.id))

        session.switchTo(Identity.Demo("Demo"))
        assertFalse(online.isScopeCurrent())
        assertTrue((awaitResult(online::refreshTripsAsync) as RemoteOpResult.Error).isUnauthorized)
        assertNull(guest.resolveTrip(sample.id))
        assertEquals("Demo trip", demo.resolveTrip(sample.id)?.name)

        session.switchTo(Identity.Guest)
        assertNull(demo.resolveTrip(sample.id))
        assertEquals("Guest trip", guest.resolveTrip(sample.id)?.name)
    }

    @Test
    fun journalSnapshotHeldAcrossUidSwitchCannotReadOrDeleteTheOtherAccountsMemories() {
        val owner = Identity.Online("owner", "owner@example.test", "Owner")
        val other = Identity.Online("other", "other@example.test", "Other")
        fun switch(identity: Identity.Online) {
            auth.user = FirebaseUserInfo(identity.uid, identity.email, identity.name, null)
            session.switchTo(identity)
        }
        switch(owner)
        val (_, ownerJournal, db) = createScope(owner)
        val entry = JournalEntry(id = "same-entry", tripId = "same-trip", body = "Only owner may view this")
        db.journalDao().upsert(RoomMappers.toEntity(entry))
        assertEquals(entry.body, ownerJournal.forTrip(entry.tripId).single().body)

        switch(other)
        val (_, otherJournal, otherDb) = createScope(other)
        val otherEntry = entry.copy(body = "Other account's own memory")
        otherDb.journalDao().upsert(RoomMappers.toEntity(otherEntry))
        assertTrue(ownerJournal.all().isEmpty())
        assertTrue(ownerJournal.forTrip(entry.tripId).isEmpty())
        assertNull(ownerJournal.find(entry.tripId, entry.id))
        assertFalse(ownerJournal.hasEntries(entry.tripId))
        assertFalse(ownerJournal.delete(entry.tripId, entry.id))
        assertFalse(ownerJournal.save(entry.copy(body = "Not the owner")))
        assertEquals(otherEntry.body, otherJournal.forTrip(entry.tripId).single().body)
        switch(owner)
        assertTrue(otherJournal.forTrip(entry.tripId).isEmpty())
        assertEquals(entry.body, ownerJournal.find(entry.tripId, entry.id)?.body)
    }

    @Test
    fun imagesUseNeutralFallbackButKeepPersistedStopImages() {
        val sampleId = legacyIdTrip().id
        val noPhoto = stop("no-photo", imageName = "not_a_real_drawable")
        val trip = legacyIdTrip().copy(id = sampleId, stops = listOf(noPhoto))
        val placeholder = R.drawable.bg_place_placeholder
        val savedDrawable = R.drawable.ic_calendar

        assertEquals(placeholder, TripImages.coverFallback(trip))
        assertEquals(placeholder, TripImages.coverFallback(trip.copy(id = "other-id")))
        assertEquals(placeholder, TripImages.stopFallback(context, noPhoto))
        assertEquals(savedDrawable, TripImages.stopFallback(context, noPhoto.copy(imageName = "ic_calendar")))
        assertEquals(savedDrawable, TripImages.coverFallback(trip.copy(stops = listOf(noPhoto.copy(image = savedDrawable)))))

        instrumentation.runOnMainSync {
            val image = object : ImageView(context) {
                var resourceId = 0
                override fun setImageResource(resId: Int) {
                    resourceId = resId
                    super.setImageResource(resId)
                }
            }
            TripImages.load(image, url = null, fallbackRes = 0)
            assertEquals(placeholder, image.resourceId)
            image.setImageResource(savedDrawable)
            TripImages.loadCover(image, trip)
            assertEquals(placeholder, image.resourceId)
            image.setImageResource(savedDrawable)
            TripImages.loadStop(image, noPhoto)
            assertEquals(placeholder, image.resourceId)
        }
    }

    private fun createScope(identity: Identity, remote: TripRemoteGateway? = null): Scope {
        val database = Room.inMemoryDatabaseBuilder(context, TravelMateDatabase::class.java)
            .addMigrations(TravelMateDatabase.MIGRATION_1_2).build()
        databases += database
        val importer = LegacyPreferencesImporter(context, database, importLegacySharedPrefs = false)
        val trips = TripRepository(
            context = context,
            database = database,
            legacyImporter = importer,
            ioExecutor = ioExecutor,
            scopeKey = TripScope.key(identity),
            networkExecutor = networkExecutor,
            remoteGateway = remote,
            firebaseSession = session,
            deliverOnMain = { it() }
        )
        return Scope(trips, JournalRepository(database, importer, trips), database)
    }

    private fun <T> awaitResult(request: ((RemoteOpResult<T>) -> Unit) -> Unit): RemoteOpResult<T> {
        val result = CompletableFuture<RemoteOpResult<T>>()
        request { result.complete(it) }
        return result.get(5, TimeUnit.SECONDS)
    }

    // Keep the *historical keys* in the migration regression, not a dependency on a runtime example trip.
    private fun legacyIdTrip() = ManualTrip(
        id = "sample_hue_da_nang", name = "Saved itinerary", destinationId = "da_nang", destinationName = "My area",
        startDate = "2025-05-01", endDate = "2025-05-03", budget = 12_000L, people = 1,
        travelType = "", interests = emptyList(), pace = "", stops = listOf(stop("sample_hdn_1"))
    )

    private fun stop(id: String, imageName: String? = null) =
        TripStop(id = id, title = "Saved stop", category = "Visit", image = 0, imageName = imageName)

    private data class Scope(
        val trips: TripRepository,
        val journals: JournalRepository,
        val database: TravelMateDatabase
    )

    private class FakeAuthGateway : AuthGateway {
        var user: FirebaseUserInfo? = null
        override fun isConfigured() = true
        override fun currentUser() = user
        override fun signInWithEmail(email: String, password: String): GatewayResult<FirebaseUserInfo> = error("Unused")
        override fun createUserWithEmail(name: String, email: String, password: String): GatewayResult<FirebaseUserInfo> = error("Unused")
        override fun signInWithGoogleIdToken(idToken: String): GatewayResult<FirebaseUserInfo> = error("Unused")
        override fun sendPasswordResetEmail(email: String): GatewayResult<Unit> = error("Unused")
        override fun updateDisplayName(name: String): GatewayResult<Unit> = error("Unused")
        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean) =
            "fake-token".takeIf { user?.uid == expectedUid }
        override fun signOut() { user = null }
    }
}
