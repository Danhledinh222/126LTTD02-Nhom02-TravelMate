package com.example.travelmate.ui.profile

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseSession.Identity
import com.example.travelmate.data.remote.FirebaseUserInfo
import com.example.travelmate.data.remote.GatewayResult
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.data.repository.TripScope
import com.example.travelmate.domain.model.CatalogPlace
import org.hamcrest.Matchers.containsString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class SavedWishlistInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val executor = Executors.newSingleThreadExecutor()
    private val databases = mutableListOf<TravelMateDatabase>()
    private val gateway = FakeAuthGateway()
    private val session = FirebaseSession(gateway)
    private val owner = Identity.Online("saved-owner", "owner@example.test", "Owner")
    private val other = Identity.Online("saved-other", "other@example.test", "Other")
    private val cached = place("cached", "Địa điểm đã tải trước")
    private val missing = place("missing", "Địa điểm không tìm thấy")
    private val recovered = place("recover", "Địa điểm vừa tải lại")
    private val unrelated = place("unrelated", "Địa điểm của tài khoản khác")

    @After fun tearDown() {
        ProfileCollectionActivity.savedSourcesFactoryForTest = null
        databases.forEach { it.close() }
        executor.shutdownNow()
    }

    @Test fun savedRetryRendersOfflineMissingAndRecoveredRowsWithoutChangingUidOrFavorites() {
        assertRetryFlow("saved", "Danh sách yêu thích", "Địa điểm đã lưu")
    }

    @Test fun wishlistRetryRendersOfflineMissingAndRecoveredRowsWithoutChangingUidOrFavorites() {
        assertRetryFlow("wishlist", "Những nơi muốn đến", "Cảm hứng cho chuyến đi")
    }

    @Test fun offlineFullyCachedWishlistShowsOfflineBannerWithoutRetry() {
        switchTo(owner)
        val (trips, destinations) = createScope(owner)
        assertTrue(destinations.setFavorite(cached.savedStateId, true))
        ProfileCollectionActivity.savedSourcesFactoryForTest = {
            ProfileCollectionActivity.SavedSources(
                trips, destinations,
                cached = { id -> cached.takeIf { it.id == id } },
                fetch = { error("No fetch expected when offline and cached") },
                isOffline = { true }
            )
        }

        launch("wishlist").use {
            onView(withText("Những nơi muốn đến")).check(matches(isDisplayed()))
            assertCount("Cảm hứng cho chuyến đi", 1)
            onView(withText(containsString("Đang hiển thị thông tin đã tải trước đó"))).check(matches(isDisplayed()))
            assertShown(cached.name)
            assertAbsent("Thử lại")
            assertEquals(setOf(cached.savedStateId), destinations.favoriteIds())
        }
    }

    private fun assertRetryFlow(page: String, title: String, section: String) {
        switchTo(other)
        val (_, otherDestinations) = createScope(other)
        assertTrue(otherDestinations.setFavorite(unrelated.savedStateId, true))
        switchTo(owner)
        val (trips, destinations) = createScope(owner)
        val ownerIds = listOf(cached, missing, recovered).map { it.savedStateId }.toSet()
        ownerIds.forEach { assertTrue(destinations.setFavorite(it, true)) }
        val offline = AtomicBoolean(true)
        val failOnce = AtomicBoolean(true)
        val calls = mutableListOf<Pair<String?, String>>() // Accessed on the Activity's main thread.
        ProfileCollectionActivity.savedSourcesFactoryForTest = {
            ProfileCollectionActivity.SavedSources(
                trips, destinations,
                cached = { id -> listOf(cached, unrelated).firstOrNull { it.id == id } },
                fetch = { id ->
                    calls += session.currentUid() to id
                    when (id) {
                        missing.id -> throw FileNotFoundException()
                        recovered.id -> if (failOnce.getAndSet(false)) throw IOException() else recovered
                        else -> error("Unexpected catalog request: $id")
                    }
                },
                isOffline = offline::get
            )
        }

        launch(page).use { scenario ->
            onView(withText(title)).check(matches(isDisplayed()))
            assertCount(section, 3)
            onView(withText(containsString("Cần kết nối mạng để tải 2 địa điểm đã lưu"))).check(matches(isDisplayed()))
            assertShown(cached.name, "Chưa có thông tin · ID: missing", "Chưa có thông tin · ID: recover")
            assertAbsent(missing.name, recovered.name, unrelated.name)
            scenario.onActivity { assertTrue(calls.isEmpty()) }

            offline.set(false)
            clickRetry()
            assertCount(section, 3)
            onView(withText(containsString("Không tìm thấy 1 địa điểm đã lưu"))).check(matches(isDisplayed()))
            onView(withText(containsString("Không thể tải thông tin của 1 địa điểm đã lưu"))).check(matches(isDisplayed()))
            assertShown(cached.name)
            assertAbsent(missing.name, recovered.name, unrelated.name)
            assertFavoritesUnchanged(destinations, ownerIds, otherDestinations)

            clickRetry()
            assertCount(section, 3)
            onView(withText(containsString("Không tìm thấy 1 địa điểm đã lưu"))).check(matches(isDisplayed()))
            onView(withText(containsString("Không thể tải thông tin"))).check(doesNotExist())
            assertShown(cached.name, recovered.name, "Thử lại")
            assertAbsent(missing.name, unrelated.name, "Chưa có thông tin · ID: recover")
            assertShown("Chưa có thông tin · ID: missing")
            assertFavoritesUnchanged(destinations, ownerIds, otherDestinations)
            scenario.onActivity {
                assertEquals(
                    mapOf((owner.uid to missing.id) to 2, (owner.uid to recovered.id) to 2),
                    calls.groupingBy { it }.eachCount()
                )
            }

            // The stale screen must close rather than retry with the second UID's repository.
            scenario.onActivity { activity ->
                switchTo(other)
                val retry = activity.findViewById<View>(android.R.id.content)
                    .findViewsWithText(label = "Thử lại")
                assertTrue(retry.performClick())
                assertTrue(activity.isFinishing)
                assertEquals(4, calls.size)
            }
            assertEquals(other.uid, session.currentUid())
            assertEquals(ownerIds, destinations.favoriteIds())
            assertEquals(setOf(unrelated.savedStateId), otherDestinations.favoriteIds())
        }
    }

    private fun createScope(identity: Identity.Online): Pair<TripRepository, DestinationRepository> {
        val database = Room.inMemoryDatabaseBuilder(context, TravelMateDatabase::class.java)
            .addMigrations(TravelMateDatabase.MIGRATION_1_2).build()
        databases += database
        val importer = LegacyPreferencesImporter(context, database, importLegacySharedPrefs = false)
        val trips = TripRepository(context, database, importer, executor, scopeKey = TripScope.key(identity), firebaseSession = session)
        return trips to DestinationRepository(context, database, importer, trips, legacyPrefsEnabled = false)
    }

    private fun switchTo(identity: Identity.Online) {
        gateway.user = FirebaseUserInfo(identity.uid, identity.email, identity.name, null)
        session.switchTo(identity)
    }

    private fun assertFavoritesUnchanged(destinations: DestinationRepository, ids: Set<String>, otherDestinations: DestinationRepository) {
        assertEquals(owner.uid, session.currentUid())
        assertEquals(ids, destinations.favoriteIds())
        assertEquals(setOf(unrelated.savedStateId), otherDestinations.favoriteIds())
    }

    private fun launch(page: String) = ActivityScenario.launch<ProfileCollectionActivity>(
        ProfileCollectionActivity.intent(context, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    private fun assertCount(section: String, count: Int) =
        onView(withContentDescription("$section: $count")).check(matches(withText(count.toString())))

    // Match mounted rows without assuming they all fit in the viewport.
    private fun assertShown(vararg labels: String) = labels.forEach { onView(withText(it)).check(matches(withText(it))) }
    private fun assertAbsent(vararg labels: String) = labels.forEach { onView(withText(it)).check(doesNotExist()) }

    private fun clickRetry() = onView(withText("Thử lại")).check { view, error ->
        error?.let { throw it }
        assertTrue(checkNotNull(view).performClick())
    }

    private fun View.findViewsWithText(label: String): View {
        val matches = mutableListOf<View>()
        fun collect(node: View) {
            if (node is TextView && node.text?.toString() == label) matches += node
            if (node is ViewGroup) {
                for (index in 0 until node.childCount) collect(node.getChildAt(index))
            }
        }
        collect(this)
        return matches.single()
    }

    private fun place(id: String, name: String) = CatalogPlace(id, name, "", "", "", "", "VN", 0.0, 0.0, "", "")

    private class FakeAuthGateway : AuthGateway {
        @Volatile var user: FirebaseUserInfo? = null
        override fun isConfigured() = true
        override fun currentUser() = user
        override fun signInWithEmail(email: String, password: String): GatewayResult<FirebaseUserInfo> = error("Unused")
        override fun createUserWithEmail(name: String, email: String, password: String): GatewayResult<FirebaseUserInfo> = error("Unused")
        override fun signInWithGoogleIdToken(idToken: String): GatewayResult<FirebaseUserInfo> = error("Unused")
        override fun sendPasswordResetEmail(email: String): GatewayResult<Unit> = error("Unused")
        override fun updateDisplayName(name: String): GatewayResult<Unit> = error("Unused")
        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): String? = error("Public catalog must not require a token")
        override fun signOut() { user = null }
    }
}
