package com.example.travelmate.ui.trip

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.PerformException
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.Visibility
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.toTripStop
import kotlinx.coroutines.CompletableDeferred
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class AiTripPlannerFlowInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val trips get() = TripRepository.from(context)

    private val daNang = CatalogRegion("da_nang", "Đà Nẵng", "VN")
    private val myKhe = CatalogPlace(
        id = "my_khe",
        name = "Biển Mỹ Khê",
        description = "Bãi biển đẹp tại Đà Nẵng",
        category = "beach",
        regionId = "da_nang",
        regionName = "Đà Nẵng",
        countryCode = "VN",
        latitude = 16.0598,
        longitude = 108.2468,
        sourceUrl = "https://example.org/my-khe",
        verifiedOn = "2026-11-29"
    )
    private val sonTra = myKhe.copy(id = "son_tra", name = "Bán đảo Sơn Trà", category = "nature")

    @Before
    fun ensureLocalGuestScope() {
        assumeFalse(trips.isFirebaseSessionActive())
        AiTripPlannerViewModel.debugSource = null
    }

    @After
    fun clearDebugSource() {
        AiTripPlannerViewModel.debugSource = null
    }

    @Test
    fun failureShowsLocalizedErrorAllowsManualFallbackAndRetryHandsOffUnsavedDraft() {
        val generateCalls = AtomicInteger(0)
        val returnedStops = listOf(
            myKhe.toTripStop().copy(day = 0, time = "09:00"),
            sonTra.toTripStop().copy(day = 1, time = "14:00")
        )
        val failureMessage = "Dịch vụ lập lịch trình AI hiện chưa sẵn sàng."
        AiTripPlannerViewModel.debugSource = AiTripPlannerViewModel.Source(
            regions = { listOf(daNang) },
            generate = { regionId, days, people, budget, pace, interests ->
                assertEquals("da_nang", regionId)
                assertEquals(3, days)
                assertEquals(1, people)
                assertEquals(5_000_000L, budget)
                assertEquals("balanced", pace)
                assertEquals(listOf("beach"), interests)
                if (generateCalls.incrementAndGet() == 1) {
                    throw IOException(failureMessage)
                }
                returnedStops
            }
        )

        val beforeCount = trips.allTrips().size
        val draftIntent = launchPlanner().use {
            advanceToReview()

            // First attempt fails with localized message and saves nothing.
            clickVisible("✦  Tạo lịch trình của tôi")
            waitForScrollText(failureMessage)
            waitForVisibleText("Thử tạo lại")
            assertEquals(1, generateCalls.get())
            assertEquals(beforeCount, trips.allTrips().size)

            // Manual fallback opens a blank manual editor without a draft.
            val manualIntent = captureLaunch { scrollAndClick("Tự lên lịch trình") }
            assertEquals(ManualTripActivity::class.java.name, manualIntent.component?.className)
            assertFalse(manualIntent.hasExtra("trip_draft"))

            // Explicit retry succeeds and hands off an unsaved draft to ManualTripActivity.
            val handoff = captureLaunch { clickVisible("Thử tạo lại") }
            assertEquals(2, generateCalls.get())
            handoff
        }

        assertEquals(ManualTripActivity::class.java.name, draftIntent.component?.className)
        assertTrue(draftIntent.hasExtra("trip_draft"))
        assertEquals(beforeCount, trips.allTrips().size)

        ActivityScenario.launch<ManualTripActivity>(
            draftIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ).use {
            waitForScrollText("Lịch trình AI đề xuất")
            waitForScrollText(myKhe.name)
            waitForVisibleText("Lưu chuyến đi")
            // Still unsaved until the user explicitly taps Save.
            assertEquals(beforeCount, trips.allTrips().size)

            val id = requireNotNull(TripStore.decode(draftIntent.getStringExtra("trip_draft").orEmpty())).id
            assertNull(trips.findTrip(id))
            try {
                clickVisible("Lưu chuyến đi")
                val deadline = SystemClock.uptimeMillis() + 5_000L
                while (trips.findTrip(id) == null && SystemClock.uptimeMillis() < deadline) {
                    SystemClock.sleep(100)
                }
                val saved = trips.findTrip(id)
                assertEquals(beforeCount + 1, trips.allTrips().size)
                assertEquals("catalog:da_nang", saved?.destinationId)
                assertEquals(listOf("catalog:my_khe", "catalog:son_tra"), saved?.stops?.map { it.placeId })
            } finally {
                if (trips.findTrip(id) != null) trips.deleteTrip(id)
            }
        }
    }

    @Test
    fun recreationWhileGeneratingDoesNotDuplicateRequestAndCompletesHandoff() {
        val generateCalls = AtomicInteger(0)
        val gate = CompletableDeferred<List<TripStop>>()
        val returnedStops = listOf(myKhe.toTripStop().copy(day = 0, time = "09:00"))
        AiTripPlannerViewModel.debugSource = AiTripPlannerViewModel.Source(
            regions = { listOf(daNang) },
            generate = { _, _, _, _, _, _ ->
                generateCalls.incrementAndGet()
                gate.await()
            }
        )

        val beforeCount = trips.allTrips().size
        launchPlanner().use { scenario ->
            advanceToReview()
            clickVisible("✦  Tạo lịch trình của tôi")
            waitForActivityText(scenario, "Đang tạo lịch trình từ danh mục đã xác minh…")
            assertEquals(1, generateCalls.get())

            // Rotate/recreate while in-flight: must retain the single request and never duplicate it.
            scenario.recreate()
            waitForActivityText(scenario, "Đang tạo lịch trình từ danh mục đã xác minh…")
            assertEquals(1, generateCalls.get())

            val handoff = captureLaunch { gate.complete(returnedStops) }
            assertEquals(1, generateCalls.get())
            assertEquals(ManualTripActivity::class.java.name, handoff.component?.className)
            assertTrue(handoff.hasExtra("trip_draft"))
            assertEquals(beforeCount, trips.allTrips().size)
        }
    }

    @Test
    fun manualTripRejectsDraftForDifferentScope() {
        val start = TripDates.iso(Calendar.getInstance())
        val draft = ManualTrip(
            name = "Bản nháp khác tài khoản",
            destinationId = "catalog:da_nang",
            destinationName = "Đà Nẵng",
            startDate = start,
            endDate = TripDates.plus(start, 1),
            budget = 3_000_000L,
            people = 2,
            travelType = "Cặp đôi",
            interests = listOf("Biển"),
            pace = "Cân bằng",
            stops = listOf(myKhe.toTripStop().copy(day = 0, time = "09:00"))
        )
        val wrongScopeIntent = ManualTripActivity.intentForDraft(context, draft, "uid_other_account")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        ActivityScenario.launch<ManualTripActivity>(wrongScopeIntent).use { scenario ->
            val deadline = SystemClock.uptimeMillis() + 5_000L
            while (scenario.state != Lifecycle.State.DESTROYED && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(100)
            }
            assertEquals(Lifecycle.State.DESTROYED, scenario.state)
            assertNull(trips.findTrip(draft.id))
        }
    }

    private fun launchPlanner(): ActivityScenario<AiTripPlannerActivity> =
        ActivityScenario.launch(
            AiTripPlannerActivity.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )

    private fun advanceToReview() {
        scrollAndClick("Chưa chọn điểm đến")
        scrollAndClick(daNang.name)
        clickVisible("Xác nhận điểm đến  →")

        scrollAndClick("Ngày đi")
        scrollAndClick("3 ngày")
        clickVisible("Xác nhận ngày đi  →")

        scrollAndClick("5 triệu")
        clickVisible("Tiếp theo · Gu du lịch  →")

        scrollAndClick("Biển")
        clickVisible("Tiếp theo · Xem lại yêu cầu  →")
        waitForVisibleText("✦  Tạo lịch trình của tôi")
    }

    private fun captureLaunch(action: () -> Unit): Intent {
        val launched = CompletableFuture<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.packageName != context.packageName) return null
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

    private fun waitForVisibleText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        while (true) {
            try {
                onView(withText(text)).check(matches(isDisplayed()))
                return
            } catch (error: Throwable) {
                if (!isRetryable(error) || SystemClock.uptimeMillis() >= deadline) throw error
                SystemClock.sleep(100)
            }
        }
    }

    private fun waitForScrollText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        val matcher = allOf(withText(text), withEffectiveVisibility(Visibility.VISIBLE))
        while (true) {
            try {
                onView(matcher).perform(scrollTo()).check(matches(isDisplayed()))
                return
            } catch (error: Throwable) {
                if (!isRetryable(error) || SystemClock.uptimeMillis() >= deadline) throw error
                SystemClock.sleep(100)
            }
        }
    }

    private fun clickVisible(text: String) {
        waitForVisibleText(text)
        onView(withText(text)).perform(click())
    }

    private fun scrollAndClick(text: String) {
        waitForScrollText(text)
        onView(allOf(withText(text), withEffectiveVisibility(Visibility.VISIBLE)))
            .perform(scrollTo(), click())
    }

    private fun waitForActivityText(scenario: ActivityScenario<AiTripPlannerActivity>, text: String) {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        while (true) {
            var found = false
            scenario.onActivity { activity ->
                found = hasVisibleText(activity.window.decorView, text)
            }
            if (found) return
            if (SystemClock.uptimeMillis() >= deadline) {
                throw AssertionError("Timed out waiting for text: $text")
            }
            SystemClock.sleep(100)
        }
    }

    private fun hasVisibleText(view: View, expected: String): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view is TextView && view.text?.toString() == expected) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasVisibleText(view.getChildAt(i), expected)) return true
            }
        }
        return false
    }

    private fun isRetryable(error: Throwable): Boolean =
        error is NoMatchingViewException || error is AssertionError || error is PerformException
}
