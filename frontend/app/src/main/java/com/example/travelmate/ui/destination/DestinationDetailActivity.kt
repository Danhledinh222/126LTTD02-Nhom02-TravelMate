package com.example.travelmate.ui.destination

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop

/** Điểm vào tương thích với các intent và kết quả chỉnh sửa hiện có. Giao diện chi tiết nằm trong fragment. */
class DestinationDetailActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_destination_detail_host)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.destination_detail_container, DestinationDetailFragment())
                .commitNow()
        }
    }

    companion object {
        const val PREFS_NAME = "travelmate_destinations"
        const val KEY_FAVORITE = "favorite_da_nang"
        const val KEY_VISITED = "visited_da_nang"
        const val KEY_USER_REVIEW_STARS = "user_review_stars_da_nang"
        const val KEY_USER_REVIEW_TEXT = "user_review_text_da_nang"
        const val KEY_SAVED_TRIPS = "saved_trips_da_nang"

        const val EXTRA_EDITOR = "extra_editor"
        const val EXTRA_SELECTED_PLACE = "extra_selected_place"
        internal const val EXTRA_SELECTED_CATALOG_PLACE = "extra_selected_catalog_place"
        const val EXTRA_ALREADY_SELECTED = "extra_already_selected"
        const val EXTRA_CONTEXT_TRIP = "extra_context_trip"
        const val EXTRA_AREA = "extra_area"
        const val EXTRA_AREA_ID = "extra_area_id"
        internal const val EXTRA_CATALOG_PLACE_ID = "extra_catalog_place_id"

        fun catalogIntent(context: Context, id: String): Intent =
            Intent(context, DestinationDetailActivity::class.java)
                .putExtra(EXTRA_CATALOG_PLACE_ID, id)

        fun intent(context: Context, id: String): Intent =
            Intent(context, DestinationDetailActivity::class.java)
                .putExtra(DestinationCatalog.EXTRA_DESTINATION, id)

        fun tripIntent(context: Context, trip: ManualTrip, stop: TripStop): Intent {
            val target = stop.catalogPlaceId?.let { catalogIntent(context, it) } ?: run {
                val spec = DestinationCatalog.resolveStop(trip, stop)
                DestinationRepository.from(context).rememberStopIfMissing(spec)
                intent(context, spec.id)
            }
            return target.putExtra(EXTRA_CONTEXT_TRIP, trip.id)
                .putExtra(EXTRA_AREA, trip.destinationName)
                .putExtra(EXTRA_AREA_ID, trip.destinationId)
        }

        fun editorIntent(context: Context, stop: TripStop, area: String, areaId: String, selected: Boolean): Intent {
            stop.catalogPlaceId?.let {
                return catalogIntent(context, it)
                    .putExtra(EXTRA_EDITOR, true)
                    .putExtra(EXTRA_ALREADY_SELECTED, selected)
            }
            val spec = DestinationCatalog.fromStop(stop, area, areaId)
            DestinationRepository.from(context).rememberStopIfMissing(spec)
            return editorIntent(context, spec.id, area, areaId, selected)
        }

        fun editorIntent(context: Context, placeId: String, area: String, areaId: String?, selected: Boolean = false): Intent =
            Intent(context, DestinationDetailActivity::class.java)
                .putExtra(DestinationCatalog.EXTRA_DESTINATION, placeId)
                .putExtra(EXTRA_EDITOR, true)
                .putExtra(EXTRA_ALREADY_SELECTED, selected)
                .putExtra(EXTRA_AREA, area)
                .putExtra(EXTRA_AREA_ID, areaId)
    }
}
