package com.example.travelmate.ui.destination

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.ui.review.ReviewsActivity
import com.example.travelmate.ui.review.WriteReviewSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DestinationDetailLegacyAndReviewsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun missingBlankUnknownAndUnstoredFormerSeedIdsFinishWithoutFallback() {
        for (id in listOf(null, " ", "my_khe", "da_nang", "unknown_${UUID.randomUUID()}")) {
            assertFinishes<DestinationDetailActivity>(destinationIntent(DestinationDetailActivity::class.java, id))
            assertFinishes<ReviewsActivity>(destinationIntent(ReviewsActivity::class.java, id))
        }
    }

    @Test fun customPlaceKeepsSavedStateNotesAndOnlyItsPersonalReview() {
        val trips = TripRepository.from(context)
        assumeFalse(trips.isFirebaseSessionActive())
        val destinations = DestinationRepository.from(context)
        val reviews = ReviewRepository.from(context)
        val id = "legacy_test_${UUID.randomUUID()}"
        val place = DestinationSpec(
            id = id,
            name = "Điểm dừng riêng",
            regionBadge = "Khu vực thử nghiệm",
            image = R.drawable.bg_place_placeholder,
            highlights = "Khám phá",
            description = "Ghi chú hành trình thực tế",
            time = "18:30",
            budget = "Từ 90.000đ",
            locationArea = "Khu vực thử nghiệm",
            locationTitle = "Điểm dừng riêng",
            locationSubtitle = "Ghi chú vị trí riêng",
            mapArea = "Khu vực thử nghiệm",
            mapFeature = "Khám phá",
            category = "Khám phá",
            areaId = null,
            latitude = null,
            longitude = null,
            hasExplicitCoordinates = false
        )
        val expectedInitial = context.getString(R.string.review_you).take(1)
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
                    assertEquals(expectedInitial, activity.text(R.id.review_avatar))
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
                    assertEquals(expectedInitial, activity.text(R.id.detail_preview_avatar))
                    assertEquals(activity.getString(R.string.review_edit_title), activity.text(R.id.detail_write_review))
                    assertFalse(activity.findViewById<View>(R.id.detail_map).hasOnClickListeners())
                    assertFalse(activity.findViewById<View>(R.id.detail_location).hasOnClickListeners())
                }
            }
        } finally {
            cleanupPlaceRecords(trips, id)
        }
    }

    @Test fun orphanStateAndReviewRemainReadableAndEditableWithNeutralLabel() {
        val trips = TripRepository.from(context)
        assumeFalse(trips.isFirebaseSessionActive())
        val destinations = DestinationRepository.from(context)
        val reviews = ReviewRepository.from(context)
        val id = "orphan_test_${UUID.randomUUID()}"
        val neutralLabel = context.getString(R.string.recorded_place_unavailable)
        val initialText = "Ghi chú riêng khi chưa có thông tin địa điểm"
        val updatedText = "Ghi chú riêng đã chỉnh sửa"
        try {
            destinations.setFavorite(id, true)
            destinations.setVisited(id, true)
            reviews.save(id, 4, initialText)

            assertEquals(neutralLabel, destinations.saved().single { it.id == id }.title)
            assertEquals(neutralLabel, destinations.visited().single { it.id == id }.title)
            val listedReview = reviews.ownReviews().single { it.first.id == id }
            assertEquals(neutralLabel, listedReview.first.name)
            assertEquals(initialText, listedReview.second.text)

            ActivityScenario.launch<ReviewsActivity>(destinationIntent(ReviewsActivity::class.java, id)).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(neutralLabel, activity.text(R.id.reviews_destination))
                    assertEquals(initialText, activity.text(R.id.review_body))
                    assertEquals(activity.getString(R.string.reviews_edit), activity.text(R.id.reviews_write))
                    assertTrue(activity.findViewById<View>(R.id.reviews_write).performClick())
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val sheet = activity.supportFragmentManager.findFragmentByTag("write_review") as? WriteReviewSheet
                    assertNotNull(sheet)
                    val sheetView = requireNotNull(sheet).requireView()
                    assertEquals(neutralLabel, sheetView.findViewById<TextView>(R.id.review_sheet_destination).text.toString())
                    assertEquals(activity.getString(R.string.review_edit_title), sheetView.findViewById<TextView>(R.id.review_sheet_title).text.toString())
                    val input = sheetView.findViewById<AppCompatEditText>(R.id.input_review_text)
                    assertEquals(initialText, input.text.toString())
                    input.setText(updatedText)
                    assertTrue(sheetView.findViewById<View>(R.id.btn_submit_review).performClick())
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals(updatedText, activity.text(R.id.review_body))
                }
            }
            assertEquals(updatedText, reviews.ownReview(id)?.text)

            ActivityScenario.launch<DestinationDetailActivity>(destinationIntent(DestinationDetailActivity::class.java, id)).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(neutralLabel, activity.text(R.id.detail_title))
                    assertTrue(activity.findViewById<View>(R.id.detail_favorite).isSelected)
                    assertTrue(activity.findViewById<View>(R.id.detail_visited).isSelected)
                    assertEquals(updatedText, activity.text(R.id.detail_preview_body))
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.detail_add).visibility)
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.detail_bottom_action_bar).visibility)
                }
            }
        } finally {
            cleanupPlaceRecords(trips, id)
        }
    }

    @Test fun writeReviewSheetWithoutDestinationIdDismissesWithoutDaNangFallback() {
        val trips = TripRepository.from(context)
        assumeFalse(trips.isFirebaseSessionActive())
        val destinations = DestinationRepository.from(context)
        val reviews = ReviewRepository.from(context)
        val hostId = "sheet_host_${UUID.randomUUID()}"
        val previousDaNangReview = reviews.ownReview("da_nang")
        try {
            destinations.saveLocalPlace(DestinationSpec(id = hostId, name = "Host", locationTitle = "Host"))
            ActivityScenario.launch<ReviewsActivity>(destinationIntent(ReviewsActivity::class.java, hostId)).use { scenario ->
                scenario.onActivity { activity ->
                    WriteReviewSheet().show(activity.supportFragmentManager, "missing_id")
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val sheet = activity.supportFragmentManager.findFragmentByTag("missing_id") as? WriteReviewSheet
                    assertTrue(sheet == null || !sheet.isAdded)
                }
            }
            assertEquals(previousDaNangReview, reviews.ownReview("da_nang"))
            if (previousDaNangReview == null) assertNull(reviews.ownReview("da_nang"))
        } finally {
            cleanupPlaceRecords(trips, hostId)
        }
    }

    private fun cleanupPlaceRecords(trips: TripRepository, id: String) {
        val db = (context.applicationContext as TravelMateApplication).container.database
        trips.runOnIo {
            db.openHelper.writableDatabase.apply {
                execSQL("DELETE FROM destination_reviews WHERE destinationId = ?", arrayOf(id))
                execSQL("DELETE FROM destination_states WHERE destinationId = ?", arrayOf(id))
                execSQL("DELETE FROM local_places WHERE id = ?", arrayOf(id))
            }
        }
    }

    private fun destinationIntent(activity: Class<out Activity>, id: String?): Intent =
        Intent(context, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
            if (id != null) putExtra(DestinationDetailActivity.EXTRA_DESTINATION, id)
        }

    private fun <A : Activity> assertFinishes(intent: Intent) {
        ActivityScenario.launch<A>(intent).use { scenario ->
            instrumentation.waitForIdleSync()
            assertEquals(Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    private fun Activity.text(id: Int): String = findViewById<TextView>(id).text.toString()
}
