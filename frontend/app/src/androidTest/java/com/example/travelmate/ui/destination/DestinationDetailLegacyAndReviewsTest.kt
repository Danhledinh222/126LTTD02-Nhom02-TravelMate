package com.example.travelmate.ui.destination

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.ui.review.ReviewsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DestinationDetailLegacyAndReviewsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun missingBlankAndUnknownIdsFinishWithoutDaNangFallback() {
        for (id in listOf(null, " ", "unknown_${UUID.randomUUID()}")) {
            assertFinishes<DestinationDetailActivity>(destinationIntent(DestinationDetailActivity::class.java, id))
            assertFinishes<ReviewsActivity>(destinationIntent(ReviewsActivity::class.java, id))
        }
    }

    @Test fun seededLegacyPlaceDoesNotDisplaySampleMetricsReviewsOrSuggestions() {
        val intent = destinationIntent(DestinationDetailActivity::class.java, DestinationCatalog.ID_MY_KHE)
        ActivityScenario.launch<DestinationDetailActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals("Biển Mỹ Khê", activity.text(R.id.detail_title))
                assertEquals(View.GONE, (activity.findViewById<View>(R.id.detail_hero_rating).parent as View).visibility)
                assertEquals(View.GONE, (activity.findViewById<View>(R.id.detail_time).parent.parent as View).visibility)
                assertEquals(View.GONE, (activity.findViewById<View>(R.id.detail_budget).parent as View).visibility)
                assertEquals(View.GONE, (activity.findViewById<View>(R.id.detail_review_rating).parent as View).visibility)
                for (id in listOf(R.id.detail_suggestions_header, R.id.detail_suggestions_row,
                    R.id.detail_review_one, R.id.detail_review_two)) {
                    assertEquals(View.GONE, activity.findViewById<View>(id).visibility)
                }
            }
        }
    }

    @Test fun customPlaceKeepsSavedStateNotesAndOnlyItsPersonalReview() {
        val trips = TripRepository.from(context)
        assumeFalse(trips.isFirebaseSessionActive())
        val destinations = DestinationRepository.from(context)
        val reviews = ReviewRepository.from(context)
        val db = (context.applicationContext as TravelMateApplication).container.database
        val id = "legacy_test_${UUID.randomUUID()}"
        val place = requireNotNull(DestinationCatalog.find(DestinationCatalog.ID_MY_KHE)).copy(
            id = id, name = "Điểm dừng riêng", description = "Ghi chú hành trình thực tế",
            time = "18:30", budget = "Từ 90.000đ", latitude = null, longitude = null, areaId = null
        )
        try {
            destinations.saveLocalPlace(place)
            destinations.setFavorite(id, true)
            destinations.setVisited(id, true)
            ActivityScenario.launch<ReviewsActivity>(destinationIntent(ReviewsActivity::class.java, id)).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(place.name, activity.text(R.id.reviews_destination))
                    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.reviews_empty).visibility)
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.reviews_card).visibility)
                    assertEquals(activity.getString(R.string.reviews_write), activity.text(R.id.reviews_write))
                }
                reviews.save(id, 4, "Không gian yên tĩnh")
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.reviews_empty).visibility)
                    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.reviews_card).visibility)
                    assertEquals("Không gian yên tĩnh", activity.text(R.id.review_body))
                    assertEquals(activity.getString(R.string.reviews_edit), activity.text(R.id.reviews_write))
                }
            }
            val detail = destinationIntent(DestinationDetailActivity::class.java, id)
            ActivityScenario.launch<DestinationDetailActivity>(detail).use { scenario ->
                scenario.onActivity { activity ->
                    assertTrue(activity.findViewById<View>(R.id.detail_favorite).isSelected)
                    assertTrue(activity.findViewById<View>(R.id.detail_visited).isSelected)
                    assertEquals(place.description, activity.text(R.id.detail_description))
                    assertEquals(place.time, activity.text(R.id.detail_time))
                    assertEquals(place.budget, activity.text(R.id.detail_cost))
                    assertEquals("Không gian yên tĩnh", activity.text(R.id.detail_preview_body))
                    assertEquals(activity.getString(R.string.review_edit_title), activity.text(R.id.detail_write_review))
                }
            }
        } finally {
            trips.runOnIo {
                db.openHelper.writableDatabase.apply {
                    execSQL("DELETE FROM destination_reviews WHERE destinationId = ?", arrayOf(id))
                    execSQL("DELETE FROM destination_states WHERE destinationId = ?", arrayOf(id))
                    execSQL("DELETE FROM local_places WHERE id = ?", arrayOf(id))
                }
            }
        }
    }

    private fun destinationIntent(activity: Class<out Activity>, id: String?): Intent =
        Intent(context, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
            if (id != null) putExtra(DestinationCatalog.EXTRA_DESTINATION, id)
        }

    private fun <A : Activity> assertFinishes(intent: Intent) {
        ActivityScenario.launch<A>(intent).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertEquals(Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    private fun Activity.text(id: Int): String = findViewById<TextView>(id).text.toString()
}
