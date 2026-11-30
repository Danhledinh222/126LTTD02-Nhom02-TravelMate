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
import com.example.travelmate.data.local.seed.DestinationCatalog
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

    // Seed only the process-local cache; these UI tests must not depend on a live API or Maps key.
    @Suppress("UNCHECKED_CAST")
    private val cache by lazy {
        CatalogRepository::class.java.getDeclaredField("placeCache").apply { isAccessible = true }
            .get(CatalogRepository.from(context)) as MutableMap<String, CatalogPlace>
    }
    private var previous: CatalogPlace? = null
    private var seeded = false

    @Before fun seedCache() {
        assumeFalse(trips.isFirebaseSessionActive())
        previous = cache.put(place.id, place)
        seeded = true
    }

    @After fun restoreCache() {
        if (seeded) previous?.let { cache[place.id] = it } ?: cache.remove(place.id)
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
                onView(withText(text)).check(matches(isDisplayed()))
                return
            } catch (error: NoMatchingViewException) {
                if (SystemClock.uptimeMillis() >= deadline) throw error
                SystemClock.sleep(100)
            }
        }
    }

    private fun clickText(text: String) {
        waitForText(text)
        onView(withText(text)).perform(click())
    }

    private fun assertDetailLoaded() =
        onView(withId(R.id.detail_title)).check(matches(withText(place.name)))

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

    @Test fun invalidCatalogCoordinatesDisableBothMapTargets() {
        cache[place.id] = place.copy(latitude = Double.NaN)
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
        cache.remove(place.id)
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
                val reopen = DestinationDetailActivity.tripIntent(context, draft, stop)
                assertEquals(place.id, reopen.getStringExtra(DestinationDetailActivity.EXTRA_CATALOG_PLACE_ID))
                assertFalse(reopen.hasExtra(DestinationCatalog.EXTRA_DESTINATION))
            }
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
