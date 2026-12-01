package com.example.travelmate.ui.destination

import android.content.Intent
import androidx.core.content.IntentCompat
import com.example.travelmate.domain.model.DestinationSpec

/** A recorded occurrence can differ from another place row with exactly the same ID. */
internal fun Intent.withRecordedPlace(spec: DestinationSpec, scope: String?): Intent =
    putExtra(DestinationDetailActivity.EXTRA_STOP_SNAPSHOT, spec)
        .putExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE, scope)

internal fun Intent.recordedPlace(id: String?, scope: String?): DestinationSpec? {
    if (id.isNullOrBlank() || scope.isNullOrBlank() ||
        getStringExtra(DestinationDetailActivity.EXTRA_STORAGE_SCOPE) != scope) return null
    return IntentCompat.getSerializableExtra(this, DestinationDetailActivity.EXTRA_STOP_SNAPSHOT, DestinationSpec::class.java)
        ?.takeIf { it.id == id }
}
