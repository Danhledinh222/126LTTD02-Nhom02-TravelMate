package com.example.travelmate.ui.destination

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.mapper.toDestinationSpec
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop

/** Intent entry point for public places, private places, and explicitly recorded stops. */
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
        const val EXTRA_DESTINATION = "destination_id"
        const val EXTRA_EDITOR = "extra_editor"
        const val EXTRA_SELECTED_PLACE = "extra_selected_place"
        internal const val EXTRA_SELECTED_CATALOG_PLACE = "extra_selected_catalog_place"
        const val EXTRA_ALREADY_SELECTED = "extra_already_selected"
        const val EXTRA_CONTEXT_TRIP = "extra_context_trip"
        internal const val EXTRA_CATALOG_PLACE_ID = "extra_catalog_place_id"
        internal const val EXTRA_STOP_SNAPSHOT = "extra_stop_snapshot"
        internal const val EXTRA_STORAGE_SCOPE = "extra_place_storage_scope"

        fun catalogIntent(context: Context, id: String): Intent =
            Intent(context, DestinationDetailActivity::class.java).putExtra(EXTRA_CATALOG_PLACE_ID, id)

        fun intent(context: Context, id: String): Intent =
            Intent(context, DestinationDetailActivity::class.java)
                .putExtra(EXTRA_DESTINATION, id)
                .putExtra(EXTRA_STORAGE_SCOPE, TripRepository.from(context).storageScopeKey)

        fun tripIntent(context: Context, trip: ManualTrip, stop: TripStop): Intent =
            snapshotIntent(context, stop, trip.destinationName, trip.destinationId)
                .putExtra(EXTRA_CONTEXT_TRIP, trip.id)

        fun editorIntent(context: Context, stop: TripStop, area: String, areaId: String, selected: Boolean): Intent =
            (if (!selected && stop.catalogPlaceId != null) catalogIntent(context, requireNotNull(stop.catalogPlaceId))
             else snapshotIntent(context, stop, area, areaId))
                .putExtra(EXTRA_EDITOR, true)
                .putExtra(EXTRA_ALREADY_SELECTED, selected)

        private fun snapshotIntent(context: Context, stop: TripStop, area: String, areaId: String): Intent =
            snapshotIntent(context, stop.toDestinationSpec(area, areaId))

        internal fun snapshotIntent(
            context: Context, spec: DestinationSpec, scope: String? = TripRepository.from(context).storageScopeKey
        ): Intent = Intent(context, DestinationDetailActivity::class.java)
            .putExtra(EXTRA_DESTINATION, spec.id).withRecordedPlace(spec, scope)
    }
}
