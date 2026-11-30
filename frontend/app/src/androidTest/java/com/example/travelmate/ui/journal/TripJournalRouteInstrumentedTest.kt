package com.example.travelmate.ui.journal

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.trip.TripSummaryActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TripJournalRouteInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val first = TripStop(title = "Cùng địa điểm", category = "", image = 0, latitude = 16.06, longitude = 108.24)
    private val second = first.copy(id = java.util.UUID.randomUUID().toString(), time = "10:00", latitude = 16.1)
    private val missing = TripStop(title = "Không có vị trí", category = "", image = 0, time = "11:00")
    private val planned = first.copy(id = java.util.UUID.randomUUID().toString(), time = "12:00")
    private val trip = ManualTrip(name = "Journal route test", destinationId = "custom", destinationName = "Riêng",
        startDate = "2020-01-01", endDate = "2020-01-03", endedOn = "2020-01-02", budget = 1000,
        people = 1, travelType = "", interests = emptyList(), pace = "", stops = listOf(first, second, missing, planned))
    private lateinit var trips: TripRepository
    private lateinit var journals: JournalRepository
    private var photo: File? = null

    @Before fun setUp() {
        AuthRepository.from(context).enterGuest()
        trips = TripRepository.from(context)
        journals = JournalRepository.from(context)
        assertTrue(trips.saveTrip(trip))
    }

    @After fun cleanUp() {
        AuthRepository.from(context).enterGuest()
        for (entry in journals.forTrip(trip.id)) journals.delete(trip.id, entry.id)
        for (stop in trip.stops) trips.markVisited(trip.id, stop.id, false, null)
        trips.deleteTrip(trip.id)
        photo?.delete()
    }

    private fun visit(stop: TripStop) = trips.markVisited(trip.id, stop.id, true, trip.startDate)
    private fun entry(id: String, stop: TripStop? = null, photos: List<String> = emptyList()) = JournalEntry(
        id = id, tripId = trip.id, title = "Tiêu đề $id", body = "Nội dung $id", experienceDate = trip.startDate,
        photos = photos, isDraft = false, stopId = stop?.id
    )
    private fun journal() = ActivityScenario.launch<TripJournalActivity>(
        TripJournalActivity.intent(context, trip.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    private fun View.tagged(tag: String) = findViewWithTag<View>(tag)
    private fun View.stopChip(stop: TripStop) = tagged("journal_route_stop:${stop.id}")
    private fun View.texts(): List<String> = when (this) {
        is TextView -> listOf(text.toString())
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
        else -> emptyList()
    }

    @Test fun confirmedStopSelectionShowsItsOwnTextAndActualPhotoAfterRotationAndRefresh() {
        listOf(first, second, missing).forEach(::visit)
        val stored = requireNotNull(trips.findTrip(trip.id))
        val rows = TripMapData.stops(context, stored, visitedOnly = true)
        val geometry = TripMapData.preview(rows, cached = { null }, saved = { null })
        assertEquals(listOf(first.id, second.id), geometry.stops.filter { it.point != null }.map { it.stop.id })
        assertEquals(listOf(TripMapData.Point(16.06, 108.24), TripMapData.Point(16.1, 108.24)), geometry.points)
        val file = File.createTempFile("journal_real_", ".png", context.cacheDir).also { photo = it }
        val bitmap = Bitmap.createBitmap(12, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        val saved = entry("saved-photo", first, listOf(Uri.fromFile(file).toString()))
        assertTrue(journals.save(saved))
        assertTrue(journals.save(entry("same-name-other-stop", second)))
        assertTrue(journals.save(entry("unlinked-on-same-day")))
        assertTrue(journals.save(entry("planned-only", planned)))
        journal().use { scene ->
            scene.onActivity { activity ->
                val section = activity.findViewById<View>(R.id.journal_route_section)
                assertTrue(section.isShown)
                assertNotNull(section.findViewById<InlineGoogleMapView>(R.id.journal_route_map))
                assertNotNull(section.stopChip(missing))
                assertNull(section.stopChip(planned)) // writing about a planned stop does not confirm it
                assertTrue(requireNotNull(section.stopChip(first)).performClick())
            }
            // Check actual decoded pixels, not merely the presence of a photo-shaped view.
            val deadline = SystemClock.uptimeMillis() + 5_000
            var pixel: Int? = null
            while (pixel == null && SystemClock.uptimeMillis() < deadline) {
                scene.onActivity { activity ->
                    val photo = activity.findViewById<ImageView>(R.id.journal_route_memory_photo)
                    pixel = (photo.drawable as? BitmapDrawable)?.bitmap?.takeIf { it.width == 12 && it.height == 10 }?.getPixel(0, 0)
                }
                if (pixel == null) SystemClock.sleep(40)
            }
            assertEquals(Color.CYAN, pixel)
            scene.recreate()
            scene.onActivity { activity ->
                val section = activity.findViewById<View>(R.id.journal_route_section)
                val details = section.findViewById<View>(R.id.journal_route_details)
                assertTrue(requireNotNull(section.stopChip(first)).isSelected)
                assertTrue(saved.body in details.texts())
                assertFalse("Nội dung same-name-other-stop" in details.texts())
                assertFalse("Nội dung unlinked-on-same-day" in details.texts())
                assertTrue(requireNotNull(section.stopChip(missing)).performClick())
                assertNull(details.findViewById<ImageView>(R.id.journal_route_memory_photo))
                assertTrue(details.texts().any { "Chưa có ký ức" in it })
            }
            scene.moveToState(Lifecycle.State.CREATED)
            assertTrue(journals.save(entry("edited-while-away", missing)))
            scene.moveToState(Lifecycle.State.RESUMED)
            scene.onActivity { activity ->
                assertTrue("Nội dung edited-while-away" in activity.findViewById<View>(R.id.journal_route_details).texts())
            }
        }
        assertEquals(setOf(first.id, second.id, missing.id), trips.visitedIds(trip.id))
    }

    @Test fun emptySummaryAndReaderNeverInventAVisitEntryOrPhoto() {
        ActivityScenario.launch<TripSummaryActivity>(TripSummaryActivity.intent(context, trip.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { scene ->
            scene.onActivity { activity ->
                val root = activity.window.decorView
                val section = root.findViewById<View>(R.id.journal_route_section)
                assertTrue(section.isShown)
                assertTrue(section.texts().any { "Chưa ghi nhận địa điểm tham quan" in it })
                assertTrue(root.texts().any { "Chưa có trang ký ức đã viết" in it })
                assertNull(root.findViewById<View>(R.id.journal_route_map))
                assertNull(root.findViewById<View>(R.id.journal_route_memory_photo))
            }
        }
        journal().use { scene ->
            scene.onActivity { activity ->
                assertNotNull(activity.findViewById<View>(R.id.journal_browse_empty))
                assertNull(activity.findViewById<View>(R.id.journal_browse_photo))
            }
        }
        assertTrue(trips.visitedIds(trip.id).isEmpty())
        assertTrue(journals.forTrip(trip.id).isEmpty())
    }

    @Test fun readerClosesWhenItsWindowRegainsFocusInAnotherAccount() {
        val auth = AuthRepository.from(context)
        assertTrue(journals.save(entry("guest-private")))
        journal().use { scene ->
            assertTrue(auth.login(AuthRepository.DEMO_EMAIL, AuthRepository.DEMO_PASSWORD, remember = false))
            try {
                assertTrue(JournalRepository.from(context).forTrip(trip.id).isEmpty())
                scene.onActivity { activity ->
                    activity.onWindowFocusChanged(true)
                    assertEquals(View.INVISIBLE, activity.window.decorView.visibility)
                    assertTrue(activity.isFinishing)
                }
            } finally {
                auth.enterGuest()
            }
        }
    }
}
