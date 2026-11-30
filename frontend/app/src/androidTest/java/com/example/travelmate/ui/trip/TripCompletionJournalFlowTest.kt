package com.example.travelmate.ui.trip

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.journal.TripJournalActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripCompletionJournalFlowTest {
    @Test fun confirmingCompletionOpensExactlyOneJournalAndDoesNotCreateVisits() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        AuthRepository.from(context).enterGuest()
        val trips = TripRepository.from(context)
        val today = TripHistoryData.today()
        val trip = ManualTrip(name = "Kiểm tra mở nhật ký", destinationId = "custom", destinationName = "Chuyến riêng",
            startDate = today, endDate = TripDates.plus(today, 2), budget = 100_000, people = 1, travelType = "", interests = emptyList(), pace = "",
            stops = listOf(TripStop(title = "Điểm đã ghé", category = "", image = 0), TripStop(title = "Điểm dự kiến", category = "", image = 0)))
        assertTrue(trips.saveTrip(trip))
        val journalMonitor = instrumentation.addMonitor(TripJournalActivity::class.java.name, null, false)
        try {
            trips.recordVisit(trip.id, trip.stops.first().id, today)
            val launch = TripDetailActivity.intent(context, trip.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<TripDetailActivity>(launch).use { scenario ->
                onView(withText("Kết thúc sớm")).perform(scrollTo(), click())
                onView(withText("Hủy")).inRoot(isDialog()).perform(click())
                assertNull(trips.findTrip(trip.id)?.endedOn)
                assertEquals(0, journalMonitor.hits)

                onView(withText("Kết thúc sớm")).perform(scrollTo(), click())
                onView(withText("Kết thúc")).inRoot(isDialog()).perform(click())
                assertNotNull(instrumentation.waitForMonitorWithTimeout(journalMonitor, 10_000))
                onView(withId(R.id.journal_browse_trip_root)).check(matches(isDisplayed()))
                onView(withId(R.id.journal_route_section)).check(matches(isDisplayed()))
                assertEquals(today, trips.findTrip(trip.id)?.endedOn)
                assertEquals(setOf(trip.stops.first().id), trips.visitedIds(trip.id))

                // Returning to, or rotating, the detail screen must not consume the same completion twice.
                pressBack()
                scenario.recreate()
                scenario.onActivity { assertTrue(!it.isFinishing) }
                assertEquals(1, journalMonitor.hits)
            }
        } finally {
            instrumentation.removeMonitor(journalMonitor)
            trips.markVisited(trip.id, trip.stops.first().id, false, null)
            trips.deleteTrip(trip.id) // Only the UUID created above; no other guest data is reset.
        }
    }
}
