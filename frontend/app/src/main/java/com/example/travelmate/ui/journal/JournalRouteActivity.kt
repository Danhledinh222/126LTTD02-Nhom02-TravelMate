package com.example.travelmate.ui.journal

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.R
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.ui.profile.ProfileUi

/** Both readers share one stable route section; refreshes replace text, never the map view hierarchy. */
abstract class JournalRouteActivity : AppCompatActivity() {
    private lateinit var trips: TripRepository
    private var scope: String? = null
    internal lateinit var routeSection: JournalRouteSection
    internal lateinit var body: LinearLayout
    internal lateinit var refreshStatus: LinearLayout
    internal lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        trips = TripRepository.from(this)
        scope = savedInstanceState?.getString(SCOPE) ?: intent.getStringExtra(SCOPE) ?: trips.storageScopeKey
    }

    internal fun mountReader(ui: ProfileUi, topBar: View, state: Bundle?, rootId: Int = View.NO_ID, openEntry: (String) -> Unit) {
        val root = ui.column().apply {
            id = rootId
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        root.addView(topBar)
        body = ui.column()
        refreshStatus = ui.column()
        routeSection = JournalRouteSection(this, state, ::checkReaderScope, openEntry)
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
        if (trips.storageScopeKey == scope && trips.isScopeCurrent()) return true
        window.decorView.visibility = View.INVISIBLE
        finish()
        return false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::trips.isInitialized) checkReaderScope()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(SCOPE, scope)
        routeSection.save(outState)
        super.onSaveInstanceState(outState)
    }

    companion object {
        private const val SCOPE = "journal_storage_scope"
        internal fun Intent.bindReaderScope(context: Context): Intent =
            putExtra(SCOPE, TripRepository.from(context).storageScopeKey)
    }
}
