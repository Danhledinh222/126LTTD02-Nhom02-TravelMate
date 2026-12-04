package com.example.travelmate.ui.journal

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.result.contract.ActivityResultContracts
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.common.SignedInActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.ui.profile.ProfileUi

/** Both readers share one stable route section; refreshes replace text, never the map view hierarchy. */
abstract class JournalRouteActivity : SignedInActivity() {
    private lateinit var trips: TripRepository
    internal var readerScope: String? = null
        private set
    internal lateinit var routeSection: JournalRouteSection
    internal lateinit var body: LinearLayout
    internal lateinit var refreshStatus: LinearLayout
    internal lateinit var scroll: ScrollView

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        trips = TripRepository.from(this)
        readerScope = when {
            savedInstanceState?.containsKey(SCOPE) == true -> savedInstanceState.getString(SCOPE)
            intent.hasExtra(SCOPE) -> intent.getStringExtra(SCOPE)
            else -> trips.storageScopeKey
        }
    }

    internal fun mountReader(ui: ProfileUi, topBar: View, state: Bundle?, tripId: String, rootId: Int = View.NO_ID, openEntry: (String) -> Unit) {
        val root = ui.column().apply {
            id = rootId
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        root.addView(topBar)
        body = ui.column()
        refreshStatus = ui.column()
        val map = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && checkReaderScope()) {
                InteractiveMapActivity.journalSelection(result.data, tripId, readerScope)?.let(routeSection::returnToStop)
            }
        }
        routeSection = JournalRouteSection(this, state, trips, { selected ->
            map.launch(InteractiveMapActivity.journalIntent(this, tripId, selected, readerScope))
        }, ::checkReaderScope, openEntry)
        val content = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(28))
            addView(refreshStatus)
            addView(routeSection.view)
            addView(body)
        }
        scroll = ScrollView(this).apply {
            id = R.id.journal_browse_scroll
            isSaveEnabled = false
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(JournalUi.PAGE)
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        ui.insets(root)
    }

    /** Never reinterpret an open trip/entry ID, even after process recreation, as another account's ID. */
    internal fun checkReaderScope(): Boolean {
        if (isFinishing || isDestroyed) return false
        if (trips.storageScopeKey == readerScope && trips.isScopeCurrent()) return true
        window.decorView.visibility = View.INVISIBLE
        finish()
        return false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::trips.isInitialized) checkReaderScope()
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putString(SCOPE, readerScope)
        routeSection.save(outState)
    }

    companion object {
        private const val SCOPE = "journal_storage_scope"
        internal fun Intent.bindReaderScope(context: Context, scope: String? = TripRepository.from(context).storageScopeKey): Intent =
            putExtra(SCOPE, scope)
    }
}
