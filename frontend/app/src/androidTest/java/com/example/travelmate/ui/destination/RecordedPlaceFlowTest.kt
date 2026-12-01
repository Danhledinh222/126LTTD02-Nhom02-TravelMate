package com.example.travelmate.ui.destination

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.mapper.toDestinationSpec
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.trip.ManualTripActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RecordedPlaceFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val container get() = (context.applicationContext as TravelMateApplication).container
    private val trips get() = container.tripRepository
    private val destinations get() = DestinationRepository.from(context)
    private val placeId = "recorded_${UUID.randomUUID()}"
    private val occurrence = TripStop(
        title = "Điểm dừng trong lịch trình", category = "Tham quan", image = 0, time = "08:30",
        description = "Ghi chú từ lịch trình", placeId = placeId, imageUrl = "https://example.invalid/stop.jpg",
        latitude = 0.0, longitude = 108.24
    )
    private val trip = ManualTrip(
        name = "Lịch trình thử nghiệm", destinationId = "recorded_area", destinationName = "Khu vực lịch trình",
        startDate = TripDates.plus(TripDates.iso(Calendar.getInstance()), 2),
        endDate = TripDates.plus(TripDates.iso(Calendar.getInstance()), 3), budget = 2_000_000L,
        people = 1, travelType = "Một mình", interests = emptyList(), pace = "Cân bằng",
        stops = listOf(occurrence), coverImageUrl = "https://example.invalid/cover.jpg"
    )
    private val spec = occurrence.toDestinationSpec(trip.destinationName, trip.destinationId)
    private val local = occurrence.copy(
        title = "Địa điểm lưu riêng", description = "Ghi chú của địa điểm lưu riêng",
        latitude = 21.03, longitude = 105.85, imageUrl = "https://example.invalid/local.jpg"
    ).toDestinationSpec("Khu vực lưu riêng", "local_area")

    @Test fun privateDetailMapAndNewTripUseDisplayedOccurrenceNotSameIdLocalRow() {
        assumeFalse(trips.isFirebaseSessionActive())
        val scope = requireNotNull(trips.storageScopeKey)
        val db = container.database
        try {
            destinations.saveLocalPlace(local)
            val before = requireNotNull(destinations.findLocalPlace(placeId))
            val mapIntent = ActivityScenario.launch<DestinationDetailActivity>(
                DestinationDetailActivity.tripIntent(context, trip, occurrence)
            ).use { detail ->
                detail.recreate()
                captureLaunch {
                    detail.onActivity { activity ->
                        assertOccurrenceDetail(activity)
                        assertTrue(activity.findViewById<View>(R.id.detail_location).performClick())
                    }
                }
            }
            assertEquals(InteractiveMapActivity::class.java.name, mapIntent.component?.className)
            assertEquals(placeId, mapIntent.getStringExtra(InteractiveMapActivity.EXTRA_PLACE_ID))
            assertEquals(spec, mapIntent.recordedPlace(placeId, scope))
            assertFalse(mapIntent.hasExtra(InteractiveMapActivity.EXTRA_CATALOG_PLACE_ID))

            val detailIntent = ActivityScenario.launch<InteractiveMapActivity>(mapIntent).use { map ->
                map.recreate()
                waitForText("Chỉ đường")
                val directions = captureLaunch { onView(withText("Chỉ đường")).perform(click()) }
                assertEquals(Intent.ACTION_VIEW, directions.action)
                assertEquals("/maps/dir/", directions.data?.path)
                assertEquals("${occurrence.latitude},${occurrence.longitude}", directions.data?.getQueryParameter("destination"))
                waitForText("Xem chi tiết")
                captureLaunch { onView(withText("Xem chi tiết")).perform(click()) }
            }
            assertEquals(DestinationDetailActivity::class.java.name, detailIntent.component?.className)
            assertEquals(placeId, detailIntent.getStringExtra(DestinationDetailActivity.EXTRA_DESTINATION))
            assertEquals(spec, detailIntent.recordedPlace(placeId, scope))

            val editorIntent = ActivityScenario.launch<DestinationDetailActivity>(detailIntent).use { detail ->
                detail.onActivity { activity ->
                    assertOccurrenceDetail(activity)
                    assertTrue(activity.findViewById<View>(R.id.detail_add).performClick())
                }
                waitForText("Tạo chuyến đi mới")
                captureLaunch { onView(withText("Tạo chuyến đi mới")).perform(click()) }
            }
            assertEquals(ManualTripActivity::class.java.name, editorIntent.component?.className)
            assertEquals(spec, editorIntent.recordedPlace(placeId, scope))
            ActivityScenario.launch<ManualTripActivity>(editorIntent).use { editor ->
                val initialDraft = draftOf(editor)
                editor.recreate()
                val draft = draftOf(editor)
                assertEquals(trip.destinationId, draft.destinationId)
                assertEquals(trip.destinationName, draft.destinationName)
                assertEquals(occurrence.imageUrl, draft.coverImageUrl)
                val stop = draft.stops.single()
                assertEquals(initialDraft.stops.single().id, stop.id)
                assertEquals(placeId, stop.placeId)
                assertEquals(occurrence.title, stop.title)
                assertEquals(occurrence.description, stop.description)
                assertEquals(occurrence.category, stop.category)
                assertEquals(occurrence.time, stop.time)
                assertEquals(occurrence.imageUrl, stop.imageUrl)
                assertEquals(occurrence.latitude to occurrence.longitude, stop.latitude to stop.longitude)
            }
            assertEquals(before, destinations.findLocalPlace(placeId))
        } finally {
            trips.runOnIo { db.openHelper.writableDatabase.execSQL("DELETE FROM local_places WHERE id = ?", arrayOf(placeId)) }
        }
    }

    @Test fun invalidSnapshotsAreRejectedEvenWhenTheRequestedLocalPlaceExists() {
        assumeFalse(trips.isFirebaseSessionActive())
        val scope = requireNotNull(trips.storageScopeKey)
        val db = container.database
        try {
            destinations.saveLocalPlace(local)
            assertEquals(local.name, destinations.findLocalPlace(placeId)?.name)
            for ((snapshot, snapshotScope) in listOf(
                spec.copy(id = "different_$placeId") to scope,
                spec to null,
                spec to "   ",
                spec to "wrong_$scope"
            )) {
                val detail = DestinationDetailActivity.intent(context, placeId).applySnapshot(snapshot, snapshotScope)
                val map = InteractiveMapActivity.placeIntent(context, placeId).applySnapshot(snapshot, snapshotScope)
                val editor = ManualTripActivity.intentForPlace(context, placeId, local.areaId).applySnapshot(snapshot, snapshotScope)
                assertFinishes<DestinationDetailActivity>(detail)
                assertFinishes<InteractiveMapActivity>(map)
                assertFinishes<ManualTripActivity>(editor)
            }
            ActivityScenario.launch<DestinationDetailActivity>(DestinationDetailActivity.intent(context, placeId)).use { detail ->
                detail.onActivity { assertEquals(local.name, it.findViewById<TextView>(R.id.detail_title).text.toString()) }
            }
            ActivityScenario.launch<ManualTripActivity>(ManualTripActivity.intentForPlace(context, placeId, local.areaId)).use { editor ->
                val draft = draftOf(editor)
                assertEquals(local.imageUrl, draft.stops.single().imageUrl)
                assertEquals(local.areaId, draft.destinationId)
            }
        } finally {
            trips.runOnIo { db.openHelper.writableDatabase.execSQL("DELETE FROM local_places WHERE id = ?", arrayOf(placeId)) }
        }
    }

    @Test fun renamingAndResavingKeepsTheAreaCoverAndPhotosForBothOccurrences() {
        val repository = trips
        assumeFalse(repository.isFirebaseSessionActive())
        val db = container.database
        val second = occurrence.copy(
            id = UUID.randomUUID().toString(), title = "Lượt tham quan thứ hai", day = 1,
            imageUrl = "https://example.invalid/second.jpg", latitude = 16.079, longitude = 108.249
        )
        val original = trip.copy(stops = listOf(occurrence, second))
        val newName = "Lịch trình đã đổi tên"
        try {
            assertTrue(repository.saveTrip(original))
            ActivityScenario.launch<ManualTripActivity>(ManualTripActivity.intent(context, original.id)).use { editor ->
                editor.recreate()
                waitForText("···")
                onView(withText("···")).perform(click())
                waitForText("Đổi tên chuyến đi")
                onView(withText("Đổi tên chuyến đi")).perform(click())
                onView(isAssignableFrom(EditText::class.java)).perform(replaceText(newName))
                onView(withText("Lưu")).perform(click())
                onView(withContentDescription("Lưu thay đổi")).perform(click())
                waitForText("Kế hoạch của bạn đã được lưu thành công.")
            }
            // A fresh repository re-reads Room and the scoped media preferences, not the editor's cache.
            val reader = TripRepository(
                context = context, database = db, legacyImporter = container.legacyImporter,
                ioExecutor = container.ioExecutor, scopeKey = repository.storageScopeKey,
                firebaseSession = container.firebaseSession
            )
            assertEquals(original.copy(name = newName), reader.findTrip(original.id))
        } finally {
            repository.deleteTrip(original.id)
            repository.runOnIo { db.tripDao().removeDeletedTrip(original.id) }
        }
    }

    private fun Intent.applySnapshot(snapshot: com.example.travelmate.domain.model.DestinationSpec, snapshotScope: String?): Intent {
        withRecordedPlace(snapshot, snapshotScope)
        if (snapshotScope == null) removeExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE)
        return this
    }

    private fun assertOccurrenceDetail(activity: DestinationDetailActivity) {
        assertEquals(occurrence.title, activity.findViewById<TextView>(R.id.detail_title).text.toString())
        assertEquals(trip.destinationName, activity.findViewById<TextView>(R.id.detail_location_area).text.toString())
        assertEquals(occurrence.description, activity.findViewById<TextView>(R.id.detail_description).text.toString())
    }

    private fun draftOf(editor: ActivityScenario<ManualTripActivity>): ManualTrip {
        lateinit var draft: ManualTrip
        editor.onActivity { activity ->
            val state = Bundle()
            instrumentation.callActivityOnSaveInstanceState(activity, state)
            draft = requireNotNull(state.getString("draft")?.let(TripStore::decode))
        }
        return draft
    }

    private fun <A : Activity> assertFinishes(intent: Intent) {
        ActivityScenario.launch<A>(intent).use { scenario ->
            instrumentation.waitForIdleSync()
            assertEquals(intent.component?.className, Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    private fun waitForText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 5_000L
        while (true) {
            try {
                onView(withText(text)).check(matches(isDisplayed()))
                return
            } catch (error: Throwable) {
                if ((error !is NoMatchingViewException && error !is AssertionError) ||
                    SystemClock.uptimeMillis() >= deadline
                ) throw error
                SystemClock.sleep(100)
            }
        }
    }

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
}
