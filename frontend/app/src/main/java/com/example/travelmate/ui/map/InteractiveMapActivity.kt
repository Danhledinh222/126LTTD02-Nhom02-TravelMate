package com.example.travelmate.ui.map

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import com.example.travelmate.ui.common.SignedInActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.ui.trip.plannedCostLabel
import com.example.travelmate.ui.common.AppChoiceSheet
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.destination.recordedPlace
import com.example.travelmate.ui.destination.withRecordedPlace
import com.example.travelmate.ui.journal.JournalImages
import com.example.travelmate.ui.journal.addStopMemories
import com.example.travelmate.ui.journal.TripJournalActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.ui.trip.StopJournalActions
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.trip.TripScreenRefresh
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import androidx.core.view.doOnLayout
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Bản đồ tương tác toàn màn hình cho 3 chế độ rõ ràng:
 * 1) Tuyến đường chuyến đi (`tripIntent`),
 * 2) Một địa điểm lưu nội bộ (`placeIntent`),
 * 3) Địa điểm danh mục thật từ backend (`catalogPlaceIntent` / `catalogIntent`).
 */
class InteractiveMapActivity : SignedInActivity() {
    private lateinit var ui: ProfileUi
    private var googleMap: GoogleMap? = null
    private var tripId: String? = null
    private var singlePlaceId: String? = null
    private var singlePlaceSnapshot: DestinationSpec? = null
    private var catalogPlaceId: String? = null
    private var hasCatalogIdsExtra = false
    private var suppliedCatalogIds: List<String> = emptyList()
    private var catalogRegionId: String? = null
    private var catalogBrowse = false
    private var catalogCategory: String? = null
    private var catalogQuery: String? = null
    private var catalogMinStars: Int? = null
    private var catalogSort: String? = null
    private var selectedDay = -1
    private var selectedFilter = "ALL"
    private var visitedOnly = false
    private var selectedKey: String? = null
    private var cardOpen = true
    private var trip: ManualTrip? = null
    private var allCatalogPlaces = emptyList<CatalogPlace>()
    private var catalogLoading = false
    private var catalogError: String? = null
    private var catalogPartialFailures = 0
    private var catalogLoadJob: Job? = null
    private var catalogLoadGeneration = 0
    private var items = emptyList<PlaceMarkerData>()
    private var selected: PlaceMarkerData? = null
    private val markers = mutableMapOf<String, Marker>()
    private val pinCache = MapFallbackPins()
    private val tileLoad = MapTileLoad(changed = ::renderTileStatus)
    private var mapAttempt = 0
    private lateinit var mapViewport: FrameLayout
    private lateinit var tileStatus: LinearLayout
    private lateinit var tileMessage: TextView
    private lateinit var tileRetry: TextView
    private lateinit var headerTitle: TextView
    private lateinit var headerSubtitle: TextView
    private lateinit var filterContainer: LinearLayout
    private lateinit var placesStripRow: LinearLayout
    private lateinit var bottomCard: LinearLayout
    private lateinit var cardScroll: ScrollView
    private lateinit var topOverlay: LinearLayout
    private lateinit var bottomOverlay: LinearLayout
    private lateinit var mapEmptyMessage: TextView
    private var systemTop = 0
    private var systemBottom = 0
    private var restoredCamera = false
    private var pendingCameraFit = false
    private val tripRefresher = TripScreenRefresh()
    private var mapDrawGeneration = 0
    private val routeLoader by lazy { TripRouteLoader(this) }
    private var route: TripMapData.Route? = null
    private var pendingFocus: String? = null
    private var journalMemories: JournalRepository? = null
    private val isJournalMap get() = intent.action == ACTION_JOURNAL_MAP && tripId != null
    private val completed get() = trip?.let { TripLifecycle.isPast(it, TripHistoryData.today()) } == true

    private fun scopeOk(): Boolean {
        if (isFinishing || isDestroyed) return false
        if (isCatalogMode || routeLoader.isCurrent) return true
        window.decorView.visibility = View.INVISIBLE
        finish()
        return false
    }

    private val isCatalogMode: Boolean
        get() = tripId == null && singlePlaceId == null

    private val isSinglePlaceMode: Boolean
        get() = singlePlaceId != null || catalogPlaceId != null

    companion object {
        const val EXTRA_TRIP_ID = "trip_id"
        const val EXTRA_PLACE_ID = "place_id"
        const val EXTRA_CATALOG_PLACE_ID = "catalog_place_id"
        const val EXTRA_CATALOG_PLACE_IDS = "catalog_place_ids"
        const val EXTRA_CATALOG_REGION_ID = "catalog_region_id"
        private const val EXTRA_CATALOG_BROWSE = "catalog_browse"
        private const val EXTRA_CATALOG_CATEGORY = "catalog_category"
        private const val EXTRA_CATALOG_QUERY = "catalog_query"
        private const val EXTRA_CATALOG_MIN_STARS = "catalog_min_stars"
        private const val EXTRA_CATALOG_SORT = "catalog_sort"
        private const val EXTRA_VISITED_ONLY = "visited_only"
        private const val EXTRA_DAY = "selected_day"

        private const val EXTRA_FOCUS_STOP = "focus_stop_id"
        private const val EXTRA_SCOPE = "route_scope"
        private const val ACTION_JOURNAL_MAP = "com.example.travelmate.JOURNAL_MAP"

        internal fun journalIntent(context: Context, tripId: String, stopId: String?, scope: String?) =
            tripIntent(context, tripId, visitedOnly = true, focusStopId = stopId, scope = scope).setAction(ACTION_JOURNAL_MAP)

        internal fun journalSelection(result: Intent?, tripId: String, scope: String?): String? =
            result?.takeIf { it.getStringExtra(EXTRA_TRIP_ID) == tripId && it.hasExtra(EXTRA_SCOPE) &&
                it.getStringExtra(EXTRA_SCOPE) == scope }?.getStringExtra(EXTRA_FOCUS_STOP)

        fun tripIntent(context: Context, tripId: String, visitedOnly: Boolean = false, day: Int = -1, focusStopId: String? = null,
                       scope: String? = TripRepository.from(context).storageScopeKey) =
            Intent(context, InteractiveMapActivity::class.java)
                .putExtra(EXTRA_TRIP_ID, tripId)
                .putExtra(EXTRA_VISITED_ONLY, visitedOnly)
                .putExtra(EXTRA_DAY, day)
                .putExtra(EXTRA_FOCUS_STOP, focusStopId)
                .putExtra(EXTRA_SCOPE, scope)

        fun placeIntent(context: Context, placeId: String) =
            Intent(context, InteractiveMapActivity::class.java)
                .putExtra(EXTRA_PLACE_ID, placeId)
                .putExtra(EXTRA_SCOPE, TripRepository.from(context).storageScopeKey)

        internal fun placeIntent(context: Context, spec: DestinationSpec, scope: String?) =
            Intent(context, InteractiveMapActivity::class.java)
                .putExtra(EXTRA_PLACE_ID, spec.id)
                .putExtra(EXTRA_SCOPE, scope)
                .withRecordedPlace(spec, scope)

        fun catalogPlaceIntent(context: Context, placeId: String) =
            Intent(context, InteractiveMapActivity::class.java)
                .putExtra(EXTRA_CATALOG_PLACE_ID, placeId)

        /** Full server result set, including later pages. A null region is explicitly nationwide. */
        fun catalogBrowseIntent(context: Context, regionId: String? = null, category: String? = null,
                               query: String? = null, minStars: Int? = null, sort: String? = null) =
            Intent(context, InteractiveMapActivity::class.java).apply {
                putExtra(EXTRA_CATALOG_BROWSE, true)
                putExtra(EXTRA_CATALOG_REGION_ID, regionId)
                putExtra(EXTRA_CATALOG_CATEGORY, category)
                putExtra(EXTRA_CATALOG_QUERY, query)
                minStars?.let { putExtra(EXTRA_CATALOG_MIN_STARS, it) }
                putExtra(EXTRA_CATALOG_SORT, sort)
            }

        /** Only the supplied IDs (e.g. a curated set or nearby results), never substituting other places. */
        fun catalogIntent(context: Context, placeIds: List<String>, regionId: String? = null) =
            Intent(context, InteractiveMapActivity::class.java).apply {
                putStringArrayListExtra(EXTRA_CATALOG_PLACE_IDS, ArrayList(placeIds))
                regionId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    putExtra(EXTRA_CATALOG_REGION_ID, it)
                }
            }
    }

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        ui = ProfileUi(this)
        tripId = intent.getStringExtra(EXTRA_TRIP_ID)?.takeIf { it.isNotBlank() }
        singlePlaceId = intent.getStringExtra(EXTRA_PLACE_ID)?.takeIf { it.isNotBlank() }
        catalogPlaceId = intent.getStringExtra(EXTRA_CATALOG_PLACE_ID)?.trim()
        hasCatalogIdsExtra = intent.hasExtra(EXTRA_CATALOG_PLACE_IDS)
        suppliedCatalogIds = intent.getStringArrayListExtra(EXTRA_CATALOG_PLACE_IDS)
            ?.let(CatalogMapData::normalizeIds)
            ?: emptyList()
        catalogRegionId = intent.getStringExtra(EXTRA_CATALOG_REGION_ID)?.trim()?.takeIf { it.isNotEmpty() }
        catalogBrowse = intent.getBooleanExtra(EXTRA_CATALOG_BROWSE, false)
        catalogCategory = intent.getStringExtra(EXTRA_CATALOG_CATEGORY)
        catalogQuery = intent.getStringExtra(EXTRA_CATALOG_QUERY)
        catalogMinStars = intent.getIntExtra(EXTRA_CATALOG_MIN_STARS, 0).takeIf { it in 1..5 }
        catalogSort = intent.getStringExtra(EXTRA_CATALOG_SORT)

        val scopeState = savedInstanceState ?: intent.extras
        if (!isCatalogMode && scopeState?.containsKey(EXTRA_SCOPE) == true &&
            scopeState.getString(EXTRA_SCOPE) != routeLoader.scopeKey) {
            finish()
            return
        }
        if (!scopeOk()) return
        if (isJournalMap) journalMemories = JournalRepository.from(this)
        if (intent.hasExtra(DestinationDetailActivity.EXTRA_STOP_SNAPSHOT)) {
            singlePlaceSnapshot = intent.recordedPlace(singlePlaceId, routeLoader.scopeKey)
            if (singlePlaceSnapshot == null) {
                finish()
                return
            }
        }
        trip = tripId?.let { routeLoader.trips.resolveTrip(it) }
        selectedDay = savedInstanceState?.getInt("day") ?: intent.getIntExtra(EXTRA_DAY, -1)
        selectedFilter = savedInstanceState?.getString("filter") ?: "ALL"
        visitedOnly = savedInstanceState?.getBoolean("visited_only") ?: (
            intent.getBooleanExtra(EXTRA_VISITED_ONLY, false) || trip?.let {
                TripLifecycle.isPast(it, TripHistoryData.today())
            } == true)
        pendingFocus = if (savedInstanceState != null) savedInstanceState.getString("pending_focus") else intent.getStringExtra(EXTRA_FOCUS_STOP)
        selectedKey = savedInstanceState?.getString("selected_key") ?: pendingFocus
        cardOpen = savedInstanceState?.getBoolean("card_open") ?: true
        cardWasSelected = savedInstanceState?.getBoolean("explicit_selection") ?: false
        restoredCamera = savedInstanceState != null && savedInstanceState.getInt("orientation") == resources.configuration.orientation
        pendingCameraFit = !restoredCamera

        buildLayout()
        if (!isCatalogMode) refreshData(fitCamera = false)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isJournalMap) {
                    closeMap()
                } else if (cardScroll.visibility == View.VISIBLE && !isSinglePlaceMode) {
                    cardOpen = false
                    cardScroll.visibility = View.GONE
                } else {
                    finish()
                }
            }
        })
        observeMapFragment()
    }

    private fun closeMap() {
        if (isJournalMap && scopeOk()) {
            // selectedKey survives a transient empty route while the trip is being refreshed.
            selectedKey?.let { id ->
                setResult(RESULT_OK, Intent().putExtra(EXTRA_TRIP_ID, tripId)
                    .putExtra(EXTRA_FOCUS_STOP, id).putExtra(EXTRA_SCOPE, routeLoader.scopeKey))
            }
        }
        finish()
    }

    private fun observeMapFragment(replace: Boolean = false) {
        if (!scopeOk()) return
        val fm = supportFragmentManager
        if (fm.isStateSaved) return
        val attempt = ++mapAttempt
        val existing = fm.findFragmentById(R.id.map_fragment_container) as? SupportMapFragment
        val issue = MapTileLoad.preflight(this)
        if (issue != null) {
            if (existing != null) fm.beginTransaction().remove(existing).commit()
            tileLoad.reset(issue)
            return
        }
        try {
            tileLoad.reset(if (items.any { it.latLng != null }) MapTileLoad.State.LOADING else MapTileLoad.State.IDLE)
            val fragment = existing?.takeUnless { replace } ?: SupportMapFragment.newInstance().also {
                fm.beginTransaction().replace(R.id.map_fragment_container, it).commit()
            }
            fragment.getMapAsync { map ->
                if (attempt == mapAttempt && scopeOk()) {
                    try { onMapReady(map) } catch (_: RuntimeException) { tileLoad.reset(MapTileLoad.State.UNAVAILABLE) }
                }
            }
        } catch (_: RuntimeException) {
            tileLoad.reset(MapTileLoad.State.UNAVAILABLE)
        }
    }

    private fun retryTiles() {
        if (!scopeOk() || supportFragmentManager.isStateSaved) return
        googleMap = null
        mapDrawGeneration++
        pendingCameraFit = true
        markers.clear()
        pinCache.clear()
        observeMapFragment(replace = true)
    }

    override fun onSignedInResume() {
        if (!::bottomCard.isInitialized) return
        tileLoad.active(true)
        if (isCatalogMode) {
            // Revalidate public pins on opening and returning to the map; another admin device may have hidden them.
            loadCatalogPlaces(fitCamera = catalogLoadGeneration == 0 && !restoredCamera)
            return
        }
        if (!scopeOk()) return
        val id = tripId
        if (id == null) refreshData(fitCamera = false)
        else refreshTrip(id, fitCamera = trip == null)
    }

    private fun refreshTrip(id: String, fitCamera: Boolean) {
        if (!scopeOk()) return
        tripRefresher.refresh(this, id) {
            if (!isFinishing && !isDestroyed && scopeOk()) refreshData(fitCamera)
        }
    }

    override fun onPause() {
        tileLoad.active(false)
        if (!hasVerifiedSession) {
            super.onPause()
            return
        }
        tripRefresher.invalidate()
        if (tripId != null) routeLoader.cancel()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && hasVerifiedSession) scopeOk()
    }

    override fun onDestroy() {
        mapAttempt++
        tileLoad.active(false)
        tileLoad.reset()
        if (hasVerifiedSession && tripId != null) routeLoader.cancel()
        catalogLoadJob?.cancel()
        catalogLoadGeneration++
        tripRefresher.invalidate()
        mapDrawGeneration++
        markers.clear()
        pinCache.clear()
        super.onDestroy()
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putInt("day", selectedDay)
        outState.putInt("orientation", resources.configuration.orientation)
        outState.putString("filter", selectedFilter)
        outState.putBoolean("visited_only", visitedOnly)
        outState.putString("selected_key", selectedKey)
        outState.putString("pending_focus", pendingFocus)
        if (!isCatalogMode) outState.putString(EXTRA_SCOPE, routeLoader.scopeKey)
        outState.putBoolean("card_open", cardOpen)
        outState.putBoolean("explicit_selection", cardWasSelected)
    }

    private fun buildLayout() {
        val root = FrameLayout(this).apply { setBackgroundColor(0xFFE4F2EE.toInt()) }
        mapViewport = FrameLayout(this).apply { id = R.id.map_fragment_container; visibility = View.INVISIBLE }
        root.addView(mapViewport, FrameLayout.LayoutParams(-1, -1))
        tileStatus = ui.column().apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
            background = ui.rounded(Color.WHITE, 16, ProfileUi.BORDER)
            visibility = View.GONE
        }
        tileMessage = ui.text("", 12f, color = ProfileUi.INK).apply {
            id = R.id.map_tile_message
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            gravity = Gravity.CENTER
        }
        tileRetry = action(getString(R.string.map_tiles_retry), onClick = ::retryTiles).apply { id = R.id.map_tile_retry }
        tileStatus.addView(tileMessage)
        tileStatus.addView(tileRetry)
        root.addView(tileStatus, FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = ui.dp(14)
            rightMargin = ui.dp(14)
        })
        mapEmptyMessage = ui.text(getString(R.string.catalog_map_no_coordinates), 14f, color = ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(24), ui.dp(20), ui.dp(24), ui.dp(20))
            background = ui.rounded(Color.WHITE, 18, ProfileUi.BORDER)
            elevation = ui.dp(3).toFloat()
            visibility = View.GONE
        }
        root.addView(mapEmptyMessage, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
            setMargins(ui.dp(24), 0, ui.dp(24), 0)
        })
        topOverlay = ui.column().apply { id = R.id.map_header_overlay }
        val bar = ui.row().apply {
            background = ui.rounded(Color.WHITE, 18)
            elevation = ui.dp(4).toFloat()
            setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        }
        bar.addView(ui.icon(R.drawable.ic_arrow_back, 22).apply {
            setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13))
            if (isJournalMap) id = R.id.journal_route_collapse
            contentDescription = if (isJournalMap) getString(R.string.journal_route_collapse) else "Quay lại"
            isFocusable = true
            setOnClickListener { closeMap() }
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        val heading = ui.column()
        headerTitle = ui.text(
            when {
                isJournalMap -> getString(R.string.journal_route_full_screen_title)
                tripId != null -> "Bản đồ hành trình chuyến đi"
                isSinglePlaceMode -> "Vị trí địa điểm"
                else -> getString(R.string.catalog_map_title)
            },
            15f,
            true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerSubtitle = ui.text("", 11f, color = ProfileUi.MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        heading.addView(headerTitle)
        heading.addView(headerSubtitle)
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(ui.icon(R.drawable.ic_map_pin, 22).apply {
            setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13))
            isFocusable = true
            contentDescription = "Mở bằng ứng dụng Google Maps"
            setOnClickListener { openExternalMap() }
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        topOverlay.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(6)) })
        filterContainer = ui.column()
        topOverlay.addView(filterContainer)
        val sidePanelWidth = minOf(ui.dp(350), (resources.displayMetrics.widthPixels * .46f).toInt())
        root.addView(
            topOverlay,
            FrameLayout.LayoutParams(
                if (isLandscape()) resources.displayMetrics.widthPixels - sidePanelWidth else -1,
                -2,
                Gravity.TOP or Gravity.START
            )
        )

        bottomOverlay = ui.column().apply { id = R.id.map_card_overlay }
        placesStripRow = ui.row()
        bottomOverlay.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(8))
            addView(placesStripRow)
        })
        bottomCard = ui.column().apply { setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14)) }
        cardScroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val fraction = if (isLandscape()) .50f else .42f
                val cap = ((resources.displayMetrics.heightPixels - systemTop - systemBottom) * fraction).toInt()
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
            }
        }.apply {
            background = ui.rounded(Color.WHITE, 22)
            elevation = ui.dp(8).toFloat()
            clipToOutline = true
            addView(bottomCard)
        }
        bottomOverlay.addView(cardScroll, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(14), 0, ui.dp(14), ui.dp(10)) })
        root.addView(
            bottomOverlay,
            FrameLayout.LayoutParams(if (isLandscape()) sidePanelWidth else -1, -2, Gravity.BOTTOM or Gravity.END)
        )
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            systemTop = bars.top
            systemBottom = bars.bottom
            topOverlay.setPadding(bars.left, bars.top, bars.right, 0)
            bottomOverlay.setPadding(bars.left, 0, bars.right, bars.bottom)
            updateMapPadding()
            insets
        }
        topOverlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val lp = tileStatus.layoutParams as FrameLayout.LayoutParams
            lp.topMargin = topOverlay.bottom
            lp.width = (topOverlay.width - lp.leftMargin - lp.rightMargin).coerceAtLeast(1)
            tileStatus.layoutParams = lp
            updateMapPadding()
        }
        bottomOverlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateMapPadding() }
        updateHeaderSubtitle()
    }

    private fun renderTileStatus(state: MapTileLoad.State) {
        if (!::tileStatus.isInitialized) return
        tileStatus.visibility = if (items.any { it.latLng != null } && state.message != 0) View.VISIBLE else View.GONE
        if (state.message != 0) tileMessage.setText(state.message)
        tileRetry.visibility = if (state.retryable) View.VISIBLE else View.GONE
    }

    private fun updateHeaderSubtitle() {
        val text = when {
            trip != null -> trip?.name.orEmpty()
            catalogPlaceId != null -> items.firstOrNull()?.stripMeta.orEmpty()
            isCatalogMode && (items.isNotEmpty() || (!catalogLoading && catalogError == null)) ->
                CatalogMapData.resultsSubtitle(items.map { it.stripMeta })
            else -> ""
        }
        headerSubtitle.text = text
        headerSubtitle.visibility = if (text.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun isLandscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun updateMapPadding() {
        val map = googleMap ?: return
        val availableHeight = resources.displayMetrics.heightPixels
        val top = topOverlay.height.coerceAtMost(availableHeight / 2)
        if (isLandscape()) map.setPadding(ui.dp(8), top, bottomOverlay.width, systemBottom + ui.dp(8))
        else map.setPadding(ui.dp(8), top, ui.dp(8), bottomOverlay.height.coerceAtMost((availableHeight * .55f).toInt()))
    }

    private fun chip(label: String, active: Boolean, action: () -> Unit): TextView =
        ui.text(label, 12f, true, if (active) Color.WHITE else ProfileUi.INK).apply {
            gravity = Gravity.CENTER
            minimumHeight = ui.dp(48)
            setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
            background = ui.rounded(if (active) ProfileUi.TEAL else Color.WHITE, 16, if (active) null else 0xFFD8E5E3.toInt())
            isSelected = active
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun filterRow(build: (LinearLayout) -> Unit) {
        val row = ui.row()
        build(row)
        filterContainer.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(6))
            addView(row)
        })
    }

    private fun buildFilters() {
        filterContainer.removeAllViews()
        val currentTrip = trip
        // The Journal expands its confirmed visits, not the planned itinerary or day-level entries.
        if (isJournalMap) return
        if (currentTrip != null) {
            filterRow { row ->
                if (!completed) {
                    row.addView(chip("Lịch trình", !visitedOnly) { visitedOnly = false; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                    ui.addGap(row, 8)
                }
                row.addView(chip("Đã tham quan", visitedOnly) { visitedOnly = true; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                ui.addGap(row, 8)
                row.addView(chip("Nhật ký theo ngày", false) { openDayJournals(currentTrip) }, LinearLayout.LayoutParams(-2, -2))
            }
            filterRow { row ->
                row.addView(chip("Tất cả", selectedDay == -1) { selectedDay = -1; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                for (day in 0 until TripMapData.dayCount(currentTrip)) {
                    ui.addGap(row, 8)
                    row.addView(chip("Ngày ${day + 1}", selectedDay == day) { selectedDay = day; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                }
            }
        } else if (isCatalogMode && catalogPlaceId == null && allCatalogPlaces.isNotEmpty()) {
            val filters = CatalogMapData.availableFilters(allCatalogPlaces)
            if (filters.none { it.second == selectedFilter }) {
                selectedFilter = "ALL"
            }
            if (filters.size > 1) {
                filterRow { row ->
                    filters.forEachIndexed { index, (label, key) ->
                        if (index > 0) ui.addGap(row, 8)
                        row.addView(
                            chip(label, selectedFilter == key) {
                                selectedFilter = key
                                selectFilter()
                            },
                            LinearLayout.LayoutParams(-2, -2)
                        )
                    }
                }
            }
        }
    }

    private fun selectFilter() {
        pendingFocus = null
        selectedKey = null
        cardWasSelected = false
        cardOpen = true
        refreshData(fitCamera = true)
    }

    private fun loadCatalogPlaces(fitCamera: Boolean) {
        val repository = CatalogRepository.from(this)
        val generation = ++catalogLoadGeneration
        catalogLoadJob?.cancel()
        catalogError = null
        catalogPartialFailures = 0

        val singleId = catalogPlaceId
        if (singleId != null) {
            if (singleId.isBlank()) {
                allCatalogPlaces = emptyList()
                catalogLoading = false
                refreshData(fitCamera = fitCamera)
                return
            }
            allCatalogPlaces = emptyList()
            catalogLoading = true
            refreshData(fitCamera = false)
            catalogLoadJob = lifecycleScope.launch {
                val result = try {
                    CatalogMapData.load(
                        ids = listOf(singleId),
                        cachedPlace = repository::cachedPlace,
                        fetchPlace = repository::place,
                        forceRefresh = true
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    CatalogMapData.Result(emptyList(), 1)
                }
                if (generation != catalogLoadGeneration || isFinishing || isDestroyed) return@launch
                catalogLoading = false
                allCatalogPlaces = result.places
                catalogError = if (result.places.isEmpty()) getString(R.string.catalog_map_error) else null
                refreshData(fitCamera = fitCamera)
            }
            return
        }

        if (hasCatalogIdsExtra) {
            if (suppliedCatalogIds.isEmpty()) {
                allCatalogPlaces = emptyList()
                catalogLoading = false
                refreshData(fitCamera = fitCamera)
                return
            }
            allCatalogPlaces = emptyList()
            catalogLoading = true
            refreshData(fitCamera = false)
            catalogLoadJob = lifecycleScope.launch {
                val result = try {
                    CatalogMapData.load(
                        ids = suppliedCatalogIds,
                        cachedPlace = repository::cachedPlace,
                        fetchPlace = repository::place,
                        forceRefresh = true
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    CatalogMapData.Result(emptyList(), suppliedCatalogIds.size)
                }
                if (generation != catalogLoadGeneration || isFinishing || isDestroyed) return@launch
                catalogLoading = false
                allCatalogPlaces = result.places
                if (result.places.isEmpty() && result.failedCount > 0) {
                    catalogError = getString(R.string.catalog_map_error)
                    catalogPartialFailures = 0
                } else {
                    catalogError = null
                    catalogPartialFailures = result.failedCount
                }
                refreshData(fitCamera = fitCamera)
            }
            return
        }

        // Chế độ xem bản đồ danh mục chung (không dùng tọa độ GPS hoặc dữ liệu mẫu Đà Nẵng):
        // lấy đúng khu vực được truyền hoặc tùy chọn khu vực hiện tại trên máy chủ.
        val scope = repository.currentBrowseScope()
        val effectiveRegionId = catalogRegionId
            ?: scope.takeIf { !catalogBrowse && it.mode == CatalogRepository.LocationPreferenceMode.MANUAL_REGION }?.regionId
        allCatalogPlaces = emptyList()
        catalogLoading = true
        refreshData(fitCamera = false)
        catalogLoadJob = lifecycleScope.launch {
            try {
                val places = CatalogMapData.browse { page ->
                    repository.places(regionId = effectiveRegionId, query = catalogQuery, category = catalogCategory,
                        page = page, pageSize = 100, minStars = catalogMinStars, sort = catalogSort)
                }
                if (generation != catalogLoadGeneration || isFinishing || isDestroyed) return@launch
                catalogLoading = false
                allCatalogPlaces = places
                catalogError = null
                catalogPartialFailures = 0
                refreshData(fitCamera = fitCamera)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                if (generation != catalogLoadGeneration || isFinishing || isDestroyed) return@launch
                catalogLoading = false
                allCatalogPlaces = emptyList()
                catalogError = getString(R.string.catalog_map_error)
                refreshData(fitCamera = false)
            }
        }
    }

    private data class PlaceMarkerData(
        val key: String,
        val id: String,
        val name: String,
        val category: String,
        val detail: String,
        val image: Int,
        val imageUrl: String? = null,
        val latLng: LatLng?,
        val routeStop: TripMapData.Stop? = null,
        val order: Int? = null,
        val locationQuery: String = name,
        val isCatalog: Boolean = false,
        val description: String = "",
        val stripMeta: String? = null
    )

    private fun coordinates(lat: Double?, lng: Double?): LatLng? =
        if (CatalogMapData.hasValidCoordinates(lat, lng)) LatLng(lat!!, lng!!) else null

    private fun refreshData(fitCamera: Boolean) {
        if (!scopeOk()) return
        if (fitCamera) pendingCameraFit = true
        trip = tripId?.let { routeLoader.trips.resolveTrip(it) }
        val currentTrip = trip
        if (tripId != null) {
            if (completed || isJournalMap) visitedOnly = true
            routeLoader.cancel()
            route = null
            if (currentTrip != null) {
                if (selectedDay !in 0 until TripMapData.dayCount(currentTrip)) selectedDay = -1
                routeLoader.load(lifecycleScope, currentTrip, visitedOnly, selectedDay) { result ->
                    if (!isFinishing && !isDestroyed && scopeOk()) {
                        route = result
                        // A deep-link focus or a manual selection wins over late catalog/trip refreshes.
                        renderData(fitCamera = !cardWasSelected && (fitCamera || (!restoredCamera && !result.loading)))
                    }
                }
            }
        }
        renderData(fitCamera)
    }

    private var cardWasSelected = false

    private fun renderData(fitCamera: Boolean) {
        val currentTrip = trip
        // A restored category may no longer be available; resolve it before deriving strip items.
        buildFilters()
        items = when {
            currentTrip != null -> route?.stops.orEmpty().mapIndexed { index, entry ->
                PlaceMarkerData(
                    key = entry.stop.id,
                    id = entry.stop.id,
                    name = "${index + 1}. ${entry.stop.title}",
                    category = "Ngày ${entry.day + 1} · ${entry.stop.time} · ${if (entry.visited) "Đã tham quan" else "Kế hoạch"}",
                    detail = entry.stop.plannedCostLabel(),
                    image = R.drawable.bg_place_placeholder,
                    imageUrl = entry.stop.imageUrl,
                    latLng = entry.point?.let { LatLng(it.latitude, it.longitude) },
                    routeStop = entry,
                    order = index + 1,
                    locationQuery = ""
                )
            }
            tripId != null -> emptyList()
            singlePlaceId != null -> listOfNotNull((singlePlaceSnapshot ?: singlePlaceId?.let(routeLoader.destinations::getDestination))?.let { spec ->
                PlaceMarkerData(
                    key = spec.id,
                    id = spec.id,
                    name = spec.name,
                    category = spec.category,
                    detail = spec.budget,
                    image = spec.image.takeIf { it != 0 } ?: R.drawable.bg_place_placeholder,
                    imageUrl = spec.imageUrl,
                    latLng = if (spec.hasExplicitCoordinates) coordinates(spec.latitude, spec.longitude) else null,
                    locationQuery = listOf(spec.locationTitle.ifBlank { spec.name }, spec.locationArea)
                        .filter { it.isNotBlank() }.joinToString(", ")
                )
            })
            else -> {
                val visiblePlaces = if (catalogPlaceId != null) {
                    allCatalogPlaces
                } else {
                    CatalogMapData.filterPlaces(allCatalogPlaces, selectedFilter)
                }
                visiblePlaces.map { place ->
                    PlaceMarkerData(
                        key = place.id,
                        id = place.id,
                        name = place.name,
                        category = CatalogMapData.placeMeta(place),
                        detail = CatalogMapData.formatDistance(place.distanceKm).orEmpty(),
                        image = R.drawable.bg_place_placeholder,
                        imageUrl = place.imageUrl,
                        latLng = coordinates(place.latitude, place.longitude),
                        locationQuery = CatalogMapData.locationQuery(place),
                        isCatalog = true,
                        description = place.description.trim(),
                        stripMeta = place.regionName.trim().takeIf { it.isNotEmpty() }
                    )
                }
            }
        }
        val showNoCoords = items.isNotEmpty() && items.none { it.latLng != null } && !catalogLoading
        mapEmptyMessage.visibility = if (showNoCoords || (!isCatalogMode && items.isEmpty())) View.VISIBLE else View.GONE
        if (showNoCoords) {
            mapEmptyMessage.text = if (isCatalogMode) {
                getString(R.string.catalog_map_no_coordinates)
            } else {
                "Chưa có vị trí cụ thể để hiển thị trên bản đồ"
            }
        } else if (!isCatalogMode && items.isEmpty()) {
            mapEmptyMessage.text = "Chưa có vị trí cụ thể để hiển thị trên bản đồ"
        }

        if (tripId != null) {
            mapEmptyMessage.visibility = if (items.none { it.latLng != null }) View.VISIBLE else View.GONE
            mapEmptyMessage.text = if (currentTrip != null) route.statusText(visitedOnly) else ""
        }
        updateHeaderSubtitle()
        renderPlaceStrip()
        // Keep an explicit selection by ID while data is revalidated, even if it is
        // temporarily absent. Only default to the first result before an explicit selection.
        val requestedKey = pendingFocus ?: selectedKey
        val keepSelection = pendingFocus != null || (cardWasSelected && (isCatalogMode || tripId != null))
        val chosen = items.firstOrNull { it.key == requestedKey }
            ?: items.firstOrNull()?.takeUnless { keepSelection }
        selected = chosen
        if (chosen != null) selectedKey = chosen.key
        if (chosen != null) showPlaceCard(chosen, reveal = false) else showEmptyCard()
        drawMap(fitCamera || pendingCameraFit)
    }

    private fun renderPlaceStrip() {
        placesStripRow.removeAllViews()
        items.forEachIndexed { index, item ->
            if (index > 0) ui.addGap(placesStripRow, 8)
            val pill = ui.row().apply {
                if (isJournalMap) tag = "journal_route_stop:${item.key}"
                minimumHeight = ui.dp(54)
                setPadding(ui.dp(6), ui.dp(5), ui.dp(12), ui.dp(5))
                background = ui.rounded(Color.WHITE, 18, 0xFFD8E5E3.toInt())
                isFocusable = true
                contentDescription = "${item.name}, ${item.category}"
                setOnClickListener {
                    showPlaceCard(item)
                    item.latLng?.let { googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(it, 15f)) }
                    markers[item.key]?.showInfoWindow()
                }
            }
            pill.addView(ImageView(this).apply {
                id = R.id.map_strip_photo
                TripImages.load(this, item.imageUrl, item.image, 160)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(Color.WHITE, 13)
                clipToOutline = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)))
            ui.addGap(pill, 8)
            val labels = ui.column()
            labels.addView(ui.text(item.name, 12f, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-2, -2))
            val sub = item.routeStop?.let {
                "Ngày ${it.day + 1} · ${if (it.visited) "Đã tham quan" else "Kế hoạch"}"
            } ?: item.stripMeta
            if (!sub.isNullOrBlank()) {
                labels.addView(ui.text(sub, 10f, color = ProfileUi.MUTED).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-2, -2))
            }
            pill.addView(labels, LinearLayout.LayoutParams(-2, -2))
            placesStripRow.addView(pill, LinearLayout.LayoutParams(-2, -2))
        }
    }

    private fun action(label: String, primary: Boolean = false, onClick: () -> Unit) = ui.text(label, 13f, true, if (primary) Color.WHITE else ProfileUi.TEAL).apply {
        minimumHeight = ui.dp(48)
        gravity = Gravity.CENTER
        setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
        background = ui.rounded(if (primary) ProfileUi.TEAL else 0xFFDEF2EF.toInt(), 14)
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun showPlaceCard(data: PlaceMarkerData, reveal: Boolean = true) {
        selected = data
        selectedKey = data.key
        if (reveal) {
            if (!scopeOk()) return
            pendingCameraFit = false
            cardOpen = true
            cardWasSelected = true
            pendingFocus = null
        }
        bottomCard.removeAllViews()
        val row = ui.row().apply { gravity = Gravity.TOP }
        row.addView(ImageView(this).apply {
            id = R.id.map_selected_photo
            TripImages.load(this, data.imageUrl, data.image, 220)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(Color.WHITE, 14)
            clipToOutline = true
            contentDescription = data.name
        }, LinearLayout.LayoutParams(ui.dp(66), ui.dp(66)))
        ui.addGap(row, 12)
        val info = ui.column()
        info.addView(ui.text(data.name, 15f, true).apply {
            id = R.id.map_selected_title
            tag = data.id
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        if (data.category.isNotBlank()) {
            ui.addGap(info, 4)
            info.addView(ui.text(data.category, 11.5f, color = ProfileUi.MUTED))
        }
        if (data.detail.isNotBlank()) {
            ui.addGap(info, 4)
            info.addView(ui.text(data.detail, 12f, true, ProfileUi.TEAL))
        }
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        bottomCard.addView(row)
        val journalTrip = trip
        val visit = data.routeStop
        if (isJournalMap && journalTrip != null && visit?.visited == true) {
            bottomCard.addStopMemories(this, routeLoader.trips, journalTrip, visit.stop,
                journalMemories?.forTrip(journalTrip.id).orEmpty(), ::scopeOk) { entryId ->
                startActivity(TripJournalActivity.intent(this, journalTrip.id, entryId, routeLoader.scopeKey))
            }
            showRouteStatus()
            cardScroll.visibility = if (cardOpen) View.VISIBLE else View.GONE
            if (reveal) cardScroll.scrollTo(0, 0)
            return
        }
        if (data.isCatalog && data.description.isNotBlank()) {
            ui.addGap(bottomCard, 8)
            bottomCard.addView(ui.text(data.description, 12f, color = ProfileUi.MUTED).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        ui.addGap(bottomCard, 10)
        val actions = ui.row()
        if (data.routeStop == null || data.latLng != null) {
            actions.addView(action(when {
                data.routeStop != null -> "Mở trên Google Maps"
                data.latLng == null -> "Tìm địa điểm"
                else -> "Chỉ đường"
            }) { directions(data) }, LinearLayout.LayoutParams(0, -2, 1f))
            ui.addGap(actions, 8)
        }
        actions.addView(action("Xem chi tiết", true) {
            if (!scopeOk()) return@action
            val route = data.routeStop
            val currentTrip = trip
            when {
                route != null && currentTrip != null -> startActivity(DestinationDetailActivity.tripIntent(this, currentTrip, route.stop))
                data.isCatalog -> startActivity(DestinationDetailActivity.catalogIntent(this, data.id))
                singlePlaceSnapshot?.id == data.id -> startActivity(
                    DestinationDetailActivity.snapshotIntent(this, requireNotNull(singlePlaceSnapshot), routeLoader.scopeKey)
                )
                else -> startActivity(DestinationDetailActivity.intent(this, data.id))
            }
        }.apply { id = R.id.map_selected_detail }, LinearLayout.LayoutParams(0, -2, 1f))
        bottomCard.addView(actions)
        if (data.latLng == null) {
            ui.addGap(bottomCard, 8)
            val noPin = when {
                data.routeStop?.pendingCatalogId != null -> "Đang tra cứu vị trí của điểm dừng này…"
                data.routeStop?.lookupFailed == true || route?.readFailed == true -> "Chưa tải được vị trí của điểm dừng này."
                else -> "Điểm này chưa có tọa độ để ghim trên bản đồ."
            }
            bottomCard.addView(ui.text(noPin, 11f, color = ProfileUi.MUTED))
        }
        if (data.routeStop != null) showRouteStatus()
        if (data.isCatalog && catalogPartialFailures > 0) {
            ui.addGap(bottomCard, 8)
            val partialRow = ui.row().apply { gravity = Gravity.CENTER_VERTICAL }
            partialRow.addView(
                ui.text(getString(R.string.catalog_map_partial_error, catalogPartialFailures), 11f, color = ProfileUi.MUTED),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            partialRow.addView(ui.text(getString(R.string.home_catalog_retry), 11.5f, true, ProfileUi.TEAL).apply {
                setPadding(ui.dp(10), ui.dp(6), ui.dp(4), ui.dp(6))
                isFocusable = true
                setOnClickListener { loadCatalogPlaces(fitCamera = true) }
            })
            bottomCard.addView(partialRow)
        }
        val route = data.routeStop
        val currentTrip = trip
        if (route != null && currentTrip != null) {
            ui.addGap(bottomCard, 12)
            if (route.visited) {
                val entries = StopJournalActions.entries(this, currentTrip, route.stop)
                bottomCard.addView(ui.text("Nhật ký · Ngày ${route.day + 1}", 12f, true))
                val preview = entries.firstOrNull { !it.isDraft } ?: entries.firstOrNull()
                if (preview != null) {
                    bottomCard.addView(ui.text(preview.title.ifBlank { "Bản nháp nhật ký" }, 13f, true).apply { maxLines = 1 })
                    if (preview.body.isNotBlank()) bottomCard.addView(ui.text(preview.body, 11.5f, color = ProfileUi.MUTED).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                    addJournalPhotos(preview)
                } else bottomCard.addView(ui.text("Lưu lại kỷ niệm tại địa điểm này.", 11.5f, color = ProfileUi.MUTED))
                ui.addGap(bottomCard, 8)
                bottomCard.addView(action(when {
                    entries.any { !it.isDraft } -> "Xem nhật ký"
                    entries.isNotEmpty() -> "Tiếp tục viết nhật ký"
                    else -> "Thêm nhật ký cho địa điểm này"
                }, true) { if (scopeOk()) StopJournalActions.open(this, currentTrip, route.stop) }.apply { id = R.id.map_stop_journal_action })
            } else bottomCard.addView(ui.text("Chưa ghi nhận tham quan · Nhật ký địa điểm sẽ có sau khi bạn ghé thăm.", 11.5f, color = ProfileUi.MUTED))
        }
        cardScroll.visibility = if (cardOpen) View.VISIBLE else View.GONE
        if (reveal) cardScroll.scrollTo(0, 0)
    }

    private fun addJournalPhotos(entry: JournalEntry) {
        if (entry.photos.isEmpty()) return
        val photos = ui.row()
        entry.photos.take(3).forEach { ref ->
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(0xFFDEF2EF.toInt(), 10)
                clipToOutline = true
                isFocusable = true
                contentDescription = "Mở ảnh nhật ký ${entry.title}"
                setOnClickListener {
                    if (tripId == null || scopeOk()) JournalImages.show(this@InteractiveMapActivity, ref)
                }
            }
            photos.addView(image, LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)).apply { topMargin = ui.dp(6); marginEnd = ui.dp(6) })
            JournalImages.load(image, ref, 180)
        }
        bottomCard.addView(photos)
    }

    private fun showRouteStatus() {
        if (trip == null) return
        val note = route.statusText(visitedOnly)
        if (note != null) bottomCard.addView(ui.text(note, 12f, color = ProfileUi.MUTED))
        if (route?.canRetry == true) bottomCard.addView(action("Thử lại vị trí") { refreshData(!cardWasSelected) })
        if (tripRefresher.error != null || tripRefresher.isLoading) {
            bottomCard.addView(ui.text("Đang hiển thị chuyến đi đã lưu trên thiết bị.", 12f, color = ProfileUi.MUTED))
            tripRefresher.showStatus(ui, bottomCard) { tripId?.let { refreshTrip(it, false) } }
        }
        if ((route?.points?.size ?: 0) > 1) bottomCard.addView(ui.text(ROUTE_LEGEND, 11f, color = ProfileUi.MUTED))
    }

    private fun showEmptyCard() {
        bottomCard.removeAllViews()
        if (isCatalogMode) {
            when {
                catalogLoading -> {
                    val row = ui.row()
                    row.addView(ProgressBar(this).apply {
                        isIndeterminate = true
                        indeterminateTintList = ColorStateList.valueOf(ContextCompat.getColor(this@InteractiveMapActivity, R.color.primary))
                    }, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)).apply { marginEnd = ui.dp(10) })
                    row.addView(ui.text(getString(R.string.catalog_map_loading), 13f, color = ProfileUi.MUTED))
                    bottomCard.addView(row)
                }
                catalogError != null -> {
                    bottomCard.addView(ui.text(catalogError!!, 13f, color = ProfileUi.MUTED))
                    ui.addGap(bottomCard, 10)
                    bottomCard.addView(action(getString(R.string.home_catalog_retry), primary = true) {
                        loadCatalogPlaces(fitCamera = true)
                    }, LinearLayout.LayoutParams(-1, -2))
                }
                else -> {
                    val emptyText = when {
                        cardWasSelected && selectedKey != null -> getString(R.string.map_selected_place_missing)
                        allCatalogPlaces.isNotEmpty() -> "Không có địa điểm trong lựa chọn này."
                        else -> getString(R.string.catalog_map_empty)
                    }
                    bottomCard.addView(ui.text(emptyText, 13f, color = ProfileUi.MUTED))
                    if (allCatalogPlaces.isNotEmpty() && selectedFilter != "ALL") {
                        ui.addGap(bottomCard, 10)
                        bottomCard.addView(action(getString(R.string.home_catalog_clear_filters), primary = true) {
                            selectedFilter = "ALL"
                            selectFilter()
                        }, LinearLayout.LayoutParams(-1, -2))
                    }
                }
            }
            cardScroll.visibility = View.VISIBLE
            return
        }

        when {
            trip != null -> {
                if ((pendingFocus != null || cardWasSelected) && route?.readFailed == false) {
                    bottomCard.addView(ui.text("Điểm dừng được yêu cầu không có trong lựa chọn này.", 13f, color = ProfileUi.MUTED))
                }
                showRouteStatus()
            }
            tripId != null -> {
                tripRefresher.showStatus(ui, bottomCard) { if (scopeOk()) tripId?.let { refreshTrip(it, true) } }
                if (!tripRefresher.isLoading && tripRefresher.error == null) {
                    bottomCard.addView(ui.text("Không tìm thấy chuyến đi.", 13f, color = ProfileUi.MUTED))
                }
            }
            else -> bottomCard.addView(ui.text("Không tìm thấy địa điểm.", 13f, color = ProfileUi.MUTED))
        }
        cardScroll.visibility = View.VISIBLE
    }

    private fun openDayJournals(currentTrip: ManualTrip) {
        if (!scopeOk()) return
        val dates = if (selectedDay >= 0) setOf(TripDates.plus(currentTrip.startDate, selectedDay)) else null
        val entries = JournalRepository.from(this).forTrip(currentTrip.id).filter { dates == null || it.experienceDate in dates }
        AppChoiceSheet.show(
            this,
            "Nhật ký theo ngày",
            "Nhật ký chung theo ngày không tự gắn vào một địa điểm.",
            entries.map { entry ->
                val day = TripDates.days(currentTrip.startDate, entry.experienceDate)
                AppChoiceSheet.Choice(
                    entry.title.ifBlank { "Bản nháp" },
                    "${if (day > 0) "Ngày $day" else "Chưa chọn ngày"} · ${if (entry.isDraft) "Bản nháp" else "Đã viết"}"
                ) {
                    if (scopeOk()) {
                        if (entry.isDraft) startActivity(com.example.travelmate.ui.journal.JournalEditActivity.intent(this, currentTrip.id, entry.id))
                        else startActivity(TripJournalActivity.intent(this, currentTrip.id, entry.id))
                    }
                }
            },
            emptyMessage = "Chưa có nhật ký${if (selectedDay >= 0) " cho ngày này" else " trong chuyến đi"}."
        )
    }

    private fun onMapReady(map: GoogleMap) {
        if (isFinishing || isDestroyed || !scopeOk()) return
        googleMap = map
        map.uiSettings.apply { isZoomControlsEnabled = true; isCompassEnabled = true; isMapToolbarEnabled = false }
        updateMapPadding()
        map.setOnCameraIdleListener {
            if (googleMap === map && scopeOk() && items.any { it.latLng != null }) tileLoad.awaitTiles(map)
        }
        map.setOnMarkerClickListener { marker ->
            (marker.tag as? PlaceMarkerData)?.let { showPlaceCard(it) }
            false
        }
        map.setOnMapClickListener {
            if (!isSinglePlaceMode) {
                cardOpen = false
                cardScroll.visibility = View.GONE
            }
        }
        drawMap(fitCamera = !restoredCamera || pendingCameraFit)
    }

    private fun drawMap(fitCamera: Boolean) {
        val points = items.mapNotNull { it.latLng }
        mapViewport.visibility = if (points.isEmpty()) View.INVISIBLE else View.VISIBLE
        if (points.isEmpty() && !tileLoad.state.retryable) tileLoad.reset()
        if (points.isNotEmpty() && tileLoad.state == MapTileLoad.State.IDLE) tileLoad.reset(MapTileLoad.State.LOADING)
        renderTileStatus(tileLoad.state)
        val map = googleMap ?: return
        try {
            drawMarkersAndCamera(map, points, fitCamera)
        } catch (_: RuntimeException) {
            tileLoad.reset(MapTileLoad.State.UNAVAILABLE)
        }
    }

    private fun drawMarkersAndCamera(map: GoogleMap, points: List<LatLng>, fitCamera: Boolean) {
        val drawGen = ++mapDrawGeneration
        map.clear()
        markers.clear()
        items.forEach { item ->
            val pos = item.latLng ?: return@forEach
            val color = when {
                item.routeStop?.visited == true -> 0xFF2B7A3E.toInt()
                else -> ProfileUi.TEAL
            }
            val icon = pinCache.get(this, item.image, color, item.order, 48f)
            val marker = map.addMarker(
                MarkerOptions()
                    .position(pos)
                    .title(item.name)
                    .snippet(item.category.takeIf { it.isNotBlank() })
                    .icon(icon)
                    .anchor(.5f, 1f)
            )?.also {
                it.tag = item
                markers[item.key] = it
            }
            if (marker != null) {
                MapPhotoMarker.update(this, marker, item.imageUrl, item.image, color, item.order, 48f) {
                    drawGen == mapDrawGeneration && googleMap === map && markers[item.key] === marker && scopeOk()
                }
            }
        }
        // Catalog revalidation on return from Detail redraws markers. Restore the selected
        // marker's info window with its card rather than reverting to the first search result.
        if (cardOpen && cardWasSelected) selectedKey?.let { markers[it]?.showInfoWindow() }
        if (trip != null && points.size >= 2) {
            map.addPolyline(PolylineOptions().addAll(points).width(ui.dp(3).toFloat()).color(ProfileUi.TEAL).startCap(RoundCap()).endCap(RoundCap()))
        }
        val focusKey = pendingFocus
        val focus = selected?.takeIf { it.key == focusKey }?.latLng
        if (points.isEmpty()) return
        if (fitCamera || focus != null) {
            mapViewport.doOnLayout {
                // Wait for native overlays to measure too, so fitting won’t put pins below the card.
                it.post {
                    if (drawGen != mapDrawGeneration || map !== googleMap || !scopeOk()) return@post
                    try {
                        updateMapPadding()
                        if (tripId == null || (pendingFocus == focusKey && (!cardWasSelected || pendingCameraFit || focus != null))) {
                            pendingCameraFit = false
                            if (focus != null) {
                                map.moveCamera(CameraUpdateFactory.newLatLngZoom(focus, 15f))
                                selectedKey?.let { markers[it]?.showInfoWindow() }
                                pendingFocus = null
                                cardWasSelected = true
                            } else if (points.distinct().size == 1) {
                                map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), if (isSinglePlaceMode) 15f else 12.2f))
                            } else {
                                // Bounds contain the pin tips; allow for the full photo circle above
                                // them so a marker at the north edge remains reachable below the filters.
                                val openHeight = if (isLandscape()) mapViewport.height - topOverlay.height - systemBottom
                                    else mapViewport.height - topOverlay.height - bottomOverlay.height
                                val openWidth = mapViewport.width - if (isLandscape()) bottomOverlay.width else 0
                                val pinPadding = ui.dp(52).coerceAtMost((minOf(openWidth, openHeight) / 4).coerceAtLeast(0))
                                map.moveCamera(CameraUpdateFactory.newLatLngBounds(
                                    LatLngBounds.builder().apply { points.forEach { include(it) } }.build(), pinPadding
                                ))
                            }
                            tileLoad.awaitTiles(map)
                        } else if (tileLoad.state == MapTileLoad.State.LOADING) tileLoad.awaitTiles(map)
                    } catch (_: RuntimeException) {
                        tileLoad.reset(MapTileLoad.State.UNAVAILABLE)
                    }
                }
            }
        } else if (tileLoad.state == MapTileLoad.State.LOADING) tileLoad.awaitTiles(map)
    }

    private fun directions(data: PlaceMarkerData) {
        if (!scopeOk()) return
        val position = data.latLng
        if (data.routeStop != null) {
            if (scopeOk() && position != null) openExternalMap()
        } else if (position == null) {
            // Trải nghiệm không có vị trí cụ thể chỉ dùng để tìm kiếm, không dẫn đường từng chặng tới một điểm tự tạo.
            launchExternal("https://www.google.com/maps/search/?api=1&query=${Uri.encode(data.locationQuery)}")
        } else {
            val destination = "${position.latitude},${position.longitude}"
            launchExternal("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destination)}")
        }
    }

    private fun openExternalMap() {
        if (!scopeOk()) return
        if (tripId != null && selected?.latLng == null) {
            Toast.makeText(this, "Điểm dừng chưa có tọa độ.", Toast.LENGTH_SHORT).show()
            return
        }
        val target = selected?.latLng?.let { "${it.latitude},${it.longitude}" }
            ?: selected?.locationQuery?.takeIf { it.isNotBlank() }
            ?: allCatalogPlaces.firstOrNull()?.regionName?.takeIf { it.isNotBlank() }
        if (target.isNullOrBlank()) {
            launchExternal("https://www.google.com/maps")
        } else {
            launchExternal("https://www.google.com/maps/search/?api=1&query=${Uri.encode(target)}")
        }
    }

    private fun launchExternal(uri: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Không tìm thấy ứng dụng để mở bản đồ.", Toast.LENGTH_SHORT).show()
        }
    }
}
