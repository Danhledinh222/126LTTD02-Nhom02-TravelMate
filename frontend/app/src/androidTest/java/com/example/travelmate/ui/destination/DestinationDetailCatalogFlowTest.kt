package com.example.travelmate.ui.destination

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.remote.TravelMateApiClient
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import android.widget.TextView
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.trip.ManualTripActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DestinationDetailCatalogFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val trips get() = TripRepository.from(context)
    private val place = CatalogPlace("my_khe", "Tên từ API", "Mô tả riêng từ API", "culture",
        "da_nang", "Vùng từ API", "VN", 20.75, 106.25, "", "")

    @Volatile private var status = 200
    @Volatile private var coordinates = place.latitude to place.longitude
    private val requests = AtomicInteger()
    private lateinit var catalog: CatalogRepository

    @Before fun installCatalogTransport() {
        assumeFalse(trips.isFirebaseSessionActive())
        val transport = object : TravelMateApiClient.HttpTransport {
            override fun execute(method: String, url: String, idToken: String, body: String?): TravelMateApiClient.ApiResponse {
                check(method == "GET" && url == "https://example.org/api/places/${place.id}" && idToken.isEmpty())
                requests.incrementAndGet()
                val code = status
                if (code == 0) throw java.io.IOException("Offline test transport")
                val json = if (code == 200) JSONObject().apply {
                    put("id", place.id)
                    put("name", place.name)
                    put("description", place.description)
                    put("category", place.category)
                    put("regionId", place.regionId)
                    put("regionName", place.regionName)
                    put("countryCode", place.countryCode)
                    val (latitude, longitude) = coordinates
                    put("latitude", latitude)
                    put("longitude", longitude)
                }.toString() else "{}"
                return TravelMateApiClient.ApiResponse(code, json)
            }

            override fun executeMultipart(method: String, url: String, idToken: String,
                file: TravelMateApiClient.MultipartFile, fields: Map<String, String>): Nothing = error("Unexpected upload")
        }
        catalog = CatalogRepository(context, TravelMateApiClient("https://example.org", transport))
        DestinationDetailViewModel.catalogSourceForTest = { catalog }
    }

    @After fun removeCatalogTransport() {
        DestinationDetailViewModel.catalogSourceForTest = null
    }

    private fun detail() = ActivityScenario.launch<DestinationDetailActivity>(
        DestinationDetailActivity.catalogIntent(context, place.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    private fun captureLaunch(action: () -> Unit): Intent {
        val launched = CompletableFuture<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.packageName != context.packageName && intent.action != Intent.ACTION_VIEW) return null
                launched.complete(Intent(intent))
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            action()
            return launched.get(5, TimeUnit.SECONDS)
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun waitForText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        while (true) {
            try {
                onView(org.hamcrest.Matchers.allOf(withText(text), isDisplayed())).check(matches(isDisplayed()))
                return
            } catch (error: Throwable) {
                if ((error !is NoMatchingViewException && error !is AssertionError) ||
                    SystemClock.uptimeMillis() >= deadline
                ) throw error
                SystemClock.sleep(100)
            }
        }
    }

    private fun clickText(text: String) {
        waitForText(text)
        onView(withText(text)).perform(click())
    }

    private fun assertDetailLoaded() {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        while (true) {
            try {
                onView(org.hamcrest.Matchers.allOf(withId(R.id.detail_title), withText(place.name))).check(matches(isDisplayed()))
                break
            } catch (e: Throwable) {
                if ((e !is NoMatchingViewException && e !is AssertionError) ||
                    SystemClock.uptimeMillis() >= deadline
                ) throw e
                SystemClock.sleep(50)
            }
        }
        onView(withId(R.id.detail_add)).check(matches(isDisplayed()))
        onView(withText("Từ 250.000đ")).check(doesNotExist())
    }

    @Test fun bothMapTargetsLaunchInternalMapWithOnlyCatalogIdAfterRecreation() {
        detail().use { scenario ->
            assertDetailLoaded()
            scenario.recreate()
            assertDetailLoaded()
            for (target in listOf(R.id.detail_map, R.id.detail_location)) {
                val intent = captureLaunch {
                    scenario.onActivity { activity ->
                        assertEquals(place.name, activity.title.toString())
                        assertTrue(activity.findViewById<View>(target).performClick())
                    }
                }
                assertEquals(InteractiveMapActivity::class.java.name, intent.component?.className)
                assertEquals(place.id, intent.getStringExtra(InteractiveMapActivity.EXTRA_CATALOG_PLACE_ID))
                assertFalse(intent.hasExtra(InteractiveMapActivity.EXTRA_PLACE_ID))
            }
        }
    }

    @Test fun invalidCatalogCoordinatesRejectPayloadAndShowError() {
        coordinates = 95.0 to 200.0
        detail().use { scenario ->
            waitForText("Thông tin địa điểm từ máy chủ không hợp lệ.")
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.detail_scroll).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.detail_bottom_action_bar).visibility)
            }
        }
    }

    @Test fun hiddenCatalogPlaceReturns404AndEvictsCache() {
        detail().use {
            assertDetailLoaded()
            assertEquals(place.id, catalog.cachedPlace(place.id)?.id)
        }
        status = 404
        detail().use { scenario ->
            waitForText("Thử lại")
            assertEquals(null, catalog.cachedPlace(place.id))
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.detail_scroll).visibility)
            }
        }
    }

    @Test fun restoredChooserStartsNewTripWithExactSeedEvenWithoutCache() {
        val newTrip = detail().use { scenario ->
            assertDetailLoaded()
            scenario.onActivity { it.findViewById<View>(R.id.detail_add).performClick() }
            waitForText("Tạo chuyến đi mới")
            scenario.recreate()
            waitForText("Tạo chuyến đi mới")
            captureLaunch { clickText("Tạo chuyến đi mới") }
        }
        assertEquals(ManualTripActivity::class.java.name, newTrip.component?.className)
        catalog.invalidateCache()
        status = 404
        lateinit var reopen: Intent
        ActivityScenario.launch<ManualTripActivity>(newTrip.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { editor ->
            waitForText("  ${place.regionName}")
            editor.recreate()
            waitForText("  ${place.regionName}")
            editor.onActivity { activity ->
                val saved = Bundle()
                instrumentation.callActivityOnSaveInstanceState(activity, saved)
                val draft = requireNotNull(TripStore.decode(saved.getString("draft")!!))
                assertEquals("catalog:da_nang", draft.destinationId)
                assertEquals(place.regionName, draft.destinationName)
                val stop = draft.stops.single()
                assertEquals(place.savedStateId, stop.placeId)
                assertEquals(place.name, stop.title)
                assertEquals(place.description, stop.description)
                assertEquals("Văn hóa", stop.category)
                reopen = DestinationDetailActivity.tripIntent(context, draft, stop)
                assertFalse(reopen.hasExtra(DestinationDetailActivity.EXTRA_CATALOG_PLACE_ID))
                assertEquals(place.savedStateId, reopen.getStringExtra(DestinationDetailActivity.EXTRA_DESTINATION))
                assertEquals(draft.id, reopen.getStringExtra(DestinationDetailActivity.EXTRA_CONTEXT_TRIP))
            }
        }
        val requestsBeforeReopen = requests.get()
        ActivityScenario.launch<DestinationDetailActivity>(reopen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { reopened ->
            reopened.onActivity { activity ->
                assertEquals(place.name, activity.findViewById<TextView>(R.id.detail_title).text.toString())
                assertEquals(place.description, activity.findViewById<TextView>(R.id.detail_description).text.toString())
            }
            assertEquals(requestsBeforeReopen, requests.get())
        }
    }

    @Test fun reservedOriginCoordinatesDisableBothMapTargets() {
        // The gateway accepts (0.0, 0.0), which detail treats as an absent coordinate pair.
        coordinates = 0.0 to 0.0
        detail().use { scenario ->
            assertDetailLoaded()
            scenario.onActivity { activity ->
                for (target in listOf(R.id.detail_map, R.id.detail_location)) {
                    assertFalse(activity.findViewById<View>(target).hasOnClickListeners())
                    assertFalse(activity.findViewById<View>(target).performClick())
                }
            }
        }
    }

    @Test fun offlinePublicDetailDoesNotSubstituteSavedStopSnapshot() {
        val localStop = place.toTripStop().copy(description = "Saved stop snapshot only")
        val start = TripDates.plus(TripDates.iso(Calendar.getInstance()), 2)
        val trip = ManualTrip(
            name = "Offline check ${localStop.id.take(8)}",
            destinationId = "catalog:da_nang",
            destinationName = place.regionName,
            startDate = start,
            endDate = TripDates.plus(start, 1),
            budget = 2_000_000,
            people = 1,
            travelType = "Một mình",
            interests = emptyList(),
            pace = "Cân bằng",
            stops = listOf(localStop)
        )
        assertTrue(trips.saveTrip(trip))
        status = 0
        try {
            detail().use { scenario ->
                waitForText("Không thể kết nối máy chủ TravelMate. Vui lòng kiểm tra mạng.")
                scenario.onActivity { activity ->
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.detail_scroll).visibility)
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.detail_bottom_action_bar).visibility)
                }
            }
        } finally {
            trips.deleteTrip(trip.id)
        }
    }

    @Test fun restoredDayChoiceAddsExactlyOnceAlongsideLegacyStopWithSameIdAndTitle() {
        val legacyStop = place.toTripStop().copy(placeId = place.id, description = "Legacy stop")
        val start = TripDates.plus(TripDates.iso(Calendar.getInstance()), 2)
        val trip = ManualTrip(name = "Wave 2 ${legacyStop.id.take(8)}", destinationId = "da_nang", destinationName = "Đà Nẵng",
            startDate = start, endDate = TripDates.plus(start, 1), budget = 5_000_000, people = 1,
            travelType = "Một mình", interests = emptyList(), pace = "Cân bằng", stops = listOf(legacyStop))
        assertTrue(trips.saveTrip(trip))
        try {
            detail().use { scenario ->
                assertDetailLoaded()
                scenario.onActivity { it.findViewById<View>(R.id.detail_add).performClick() }
                clickText(trip.name)
                waitForText("Ngày 2")
                scenario.recreate()
                clickText("Ngày 2")
                waitForText("Đã thêm ${place.name} vào ${trip.name}, ngày 2")
                val actions = PlaceTripActions(context)
                val repeated = CompletableFuture<PlaceTripActions.Outcome>()
                actions.addAsync(trip.id, place, 1) { repeated.complete(it) }
                assertEquals(PlaceTripActions.Result.DUPLICATE, repeated.get(5, TimeUnit.SECONDS).result)
                val saved = trips.findTrip(trip.id)!!.stops
                assertEquals(2, saved.size)
                assertEquals("Legacy stop", saved.single { it.placeId == place.id }.description)
                val added = saved.single { it.placeId == place.savedStateId }
                assertEquals(place.description, added.description)
                assertEquals(1, added.day)
            }
        } finally {
            trips.deleteTrip(trip.id)
        }
    }
}
