package com.example.travelmate.ui.review

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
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
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.profile.ProfileCollectionActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReviewsAndCollectionPreservationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun stateOnlyFavoriteCanOpenReviewsAndSavePersonalReviewWithoutInventingPlace() {
        val trips = TripRepository.from(context)
        assumeFalse(trips.isFirebaseSessionActive())
        val destinations = DestinationRepository.from(context)
        val reviews = ReviewRepository.from(context)
        val id = "state_only_${UUID.randomUUID()}"
        val neutralLabel = context.getString(R.string.recorded_place_unavailable)
        val reviewText = "Lưu kỷ niệm cho nơi đã đánh dấu"
        try {
            destinations.setFavorite(id, true)
            ActivityScenario.launch<ReviewsActivity>(
                ReviewsActivity.intent(context, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(neutralLabel, activity.text(R.id.reviews_destination))
                    assertEquals(activity.getString(R.string.reviews_write), activity.text(R.id.reviews_write))
                    assertTrue(activity.findViewById<View>(R.id.reviews_write).performClick())
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val sheet = activity.supportFragmentManager.findFragmentByTag("write_review") as? WriteReviewSheet
                    val sheetView = requireNotNull(sheet?.view)
                    assertEquals(neutralLabel, sheetView.findViewById<TextView>(R.id.review_sheet_destination).text.toString())
                    assertTrue(sheetView.findViewById<View>(R.id.star_5).performClick())
                    sheetView.findViewById<AppCompatEditText>(R.id.input_review_text).setText(reviewText)
                    assertTrue(sheetView.findViewById<View>(R.id.btn_submit_review).performClick())
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals(reviewText, activity.text(R.id.review_body))
                    assertEquals(activity.getString(R.string.reviews_edit), activity.text(R.id.reviews_write))
                }
            }
            assertEquals(reviewText, reviews.ownReview(id)?.text)
            assertNull(destinations.findLocalPlace(id))
        } finally {
            cleanupPlaceRecords(trips, id)
        }
    }

    @Test fun reviewsActivityWithMismatchedStorageScopeFinishesImmediately() {
        val trips = TripRepository.from(context)
        assumeFalse(trips.isFirebaseSessionActive())
        val destinations = DestinationRepository.from(context)
        val id = "scoped_review_${UUID.randomUUID()}"
        try {
            destinations.setVisited(id, true)
            val staleIntent = ReviewsActivity.intent(context, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE, "uid_other_account")
            ActivityScenario.launch<ReviewsActivity>(staleIntent).use { scenario ->
                instrumentation.waitForIdleSync()
                assertEquals(Lifecycle.State.DESTROYED, scenario.state)
            }
        } finally {
            cleanupPlaceRecords(trips, id)
        }
    }

    @Test fun collectionReviewsResolveLocalStopAndOrphanRowsAndEditOrphanReview() {
        val trips = TripRepository.from(context)
        assumeFalse(trips.isFirebaseSessionActive())
        val destinations = DestinationRepository.from(context)
        val reviews = ReviewRepository.from(context)
        val localId = "col_local_${UUID.randomUUID()}"
        val stopId = "col_stop_${UUID.randomUUID()}"
        val orphanId = "col_orphan_${UUID.randomUUID()}"
        val tripId = "col_trip_${UUID.randomUUID()}"
        val neutralLabel = context.getString(R.string.recorded_place_unavailable)
        val updatedOrphanReview = "Cập nhật đánh giá không còn metadata"
        try {
            destinations.saveLocalPlace(
                DestinationSpec(
                    id = localId,
                    name = "Địa điểm cục bộ riêng",
                    locationArea = "Đà Nẵng",
                    locationTitle = "Địa điểm cục bộ riêng",
                    category = "Khám phá"
                )
            )
            assertTrue(
                trips.saveTrip(
                    ManualTrip(
                        id = tripId,
                        name = "Chuyến đi test",
                        destinationId = "da_nang",
                        destinationName = "Đà Nẵng",
                        startDate = "2026-12-10",
                        endDate = "2026-12-11",
                        budget = 1_000_000,
                        people = 2,
                        travelType = "Bạn bè",
                        interests = emptyList(),
                        pace = "Cân bằng",
                        stops = listOf(
                            TripStop(
                                title = "Điểm dừng trong lịch trình",
                                category = "Ẩm thực",
                                image = R.drawable.bg_place_placeholder,
                                placeId = stopId
                            )
                        )
                    )
                )
            )
            reviews.save(localId, 5, "Review địa điểm riêng")
            reviews.save(stopId, 4, "Review điểm dừng")
            reviews.save(orphanId, 3, "Review mồ côi ban đầu")

            val intent = ProfileCollectionActivity.intent(context, "reviews")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<ProfileCollectionActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    val root = activity.findViewById<View>(android.R.id.content)
                    val texts = root.collectTexts()
                    assertTrue(texts.contains("Địa điểm cục bộ riêng"))
                    assertTrue(texts.contains("Điểm dừng trong lịch trình"))
                    assertTrue(texts.contains(neutralLabel))
                    assertTrue(texts.contains("Review mồ côi ban đầu"))

                    val editButtons = root.findViewsWithText("Chỉnh sửa đánh giá")
                    assertTrue(editButtons.isNotEmpty())
                    val orphanIndex = reviews.ownReviews().indexOfFirst { it.first.id == orphanId }
                    assertTrue(orphanIndex >= 0)
                    assertTrue(editButtons[orphanIndex].performClick())
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val sheet = activity.supportFragmentManager.findFragmentByTag("write_review") as? WriteReviewSheet
                    val sheetView = requireNotNull(sheet?.view)
                    assertEquals(neutralLabel, sheetView.findViewById<TextView>(R.id.review_sheet_destination).text.toString())
                    sheetView.findViewById<AppCompatEditText>(R.id.input_review_text).setText(updatedOrphanReview)
                    assertTrue(sheetView.findViewById<View>(R.id.btn_submit_review).performClick())
                    activity.supportFragmentManager.executePendingTransactions()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val texts = activity.findViewById<View>(android.R.id.content).collectTexts()
                    assertTrue(texts.contains(updatedOrphanReview))
                }
            }
            assertEquals(updatedOrphanReview, reviews.ownReview(orphanId)?.text)
        } finally {
            trips.deleteTrip(tripId)
            cleanupPlaceRecords(trips, localId)
            cleanupPlaceRecords(trips, stopId)
            cleanupPlaceRecords(trips, orphanId)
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

    private fun Activity.text(id: Int): String = findViewById<TextView>(id).text.toString()

    private fun View.collectTexts(): List<String> {
        val out = mutableListOf<String>()
        fun walk(node: View) {
            if (node is TextView) node.text?.toString()?.let(out::add)
            if (node is ViewGroup) {
                for (index in 0 until node.childCount) walk(node.getChildAt(index))
            }
        }
        walk(this)
        return out
    }

    private fun View.findViewsWithText(label: String): List<View> {
        val matches = mutableListOf<View>()
        fun walk(node: View) {
            if (node is TextView && node.text?.toString() == label) matches += node
            if (node is ViewGroup) {
                for (index in 0 until node.childCount) walk(node.getChildAt(index))
            }
        }
        walk(this)
        return matches
    }
}
