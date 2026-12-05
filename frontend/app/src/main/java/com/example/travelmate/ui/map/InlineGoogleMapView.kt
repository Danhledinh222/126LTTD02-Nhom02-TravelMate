package com.example.travelmate.ui.map

import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.R
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.ui.profile.ProfileUi
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions

/**
 * Bản xem trước Google Maps chỉ để xem trong thẻ nội dung.
 * Hỗ trợ ghim địa điểm danh mục thật (kèm tải/lỗi/thử lại), chi tiết một địa điểm và tuyến đường chuyến đi.
 */
class InlineGoogleMapView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private var mapView: MapView? = null
    private var googleMap: GoogleMap? = null
    private var owner: LifecycleOwner? = null
    private var observer: DefaultLifecycleObserver? = null
    private var started = false
    private var resumed = false
    private var interactive = false
    private var routeLoader: TripRouteLoader? = null
    private var loadRoute: (() -> Unit)? = null
    private var hasMapContent = false
    private val tiles = MapTileLoad { updateOverlay() }
    private val fallbackPins = MapFallbackPins()
    private var dataText: String? = null
    private var dataCentered = false
    private var dataLoading = false
    private var dataRetry: (() -> Unit)? = null
    private var renderGeneration = 0
    private var render: (GoogleMap) -> Unit = { map ->
        map.clear()
        showMap(false)
    }

    private val density = resources.displayMetrics.density
    private val statusProgress = ProgressBar(context).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary))
        visibility = GONE
    }
    private val message = TextView(context).apply {
        id = R.id.map_tile_message
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        textSize = 11.5f
        setTextColor(ProfileUi.INK)
        gravity = Gravity.CENTER
    }
    private val retryButton = TextView(context).apply {
        text = context.getString(R.string.home_catalog_retry)
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        minHeight = (40 * density).toInt()
        setPadding((14 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (8 * density).toInt())
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(ProfileUi.TEAL)
            cornerRadius = 12 * density
        }
        isClickable = true
        isFocusable = true
        visibility = GONE
    }
    private val statusOverlay = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        val pad = (10 * density).toInt()
        setPadding(pad, pad, pad, pad)
        visibility = GONE
        addView(statusProgress, LayoutParams((28 * density).toInt(), (28 * density).toInt()).apply {
            bottomMargin = (8 * density).toInt()
        })
        addView(message, LayoutParams(-1, -2))
        addView(retryButton, LayoutParams(-2, -2).apply {
            topMargin = (8 * density).toInt()
        })
    }

    init {
        addView(View(context).apply {
            setBackgroundColor(0xFFE4F2EE.toInt())
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(-1, -1))
        addView(statusOverlay, LayoutParams(-1, -2, Gravity.TOP))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Route/catalog loading must still work when Play services or the Maps key are missing.
        owner = findViewTreeLifecycleOwner() ?: lifecycleOwner(context)
        if (owner == null) tiles.active(true)
        observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                started = true
                mapView?.onStart()
                loadRoute?.invoke()
            }
            override fun onResume(owner: LifecycleOwner) {
                resumed = true
                mapView?.onResume()
                tiles.active(true)
                if (routeLoader?.isCurrent == false) hideStaleRoute()
            }
            override fun onPause(owner: LifecycleOwner) {
                tiles.active(false)
                mapView?.onPause()
                resumed = false
            }
            override fun onStop(owner: LifecycleOwner) {
                routeLoader?.cancel()
                mapView?.onStop()
                started = false
            }
            override fun onDestroy(owner: LifecycleOwner) { release() }
        }.also { owner?.lifecycle?.addObserver(it) }
        if (hasMapContent) createMap()
    }

    private fun createMap() {
        if (mapView != null || !isAttachedToWindow || !hasMapContent) return
        MapTileLoad.preflight(context)?.let { tiles.reset(it); return }
        tiles.reset(MapTileLoad.State.LOADING)
        try {
            // The lite renderer only documents click/long-click map events. Use the full renderer
            // with gestures disabled on previews so tile-load and async marker updates are supported.
            val mv = MapView(context, GoogleMapOptions().mapToolbarEnabled(false))
            mv.importantForAccessibility = if (interactive) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            mapView = mv
            addView(mv, 1, LayoutParams(-1, -1))
            mv.onCreate(null)
            if (started) mv.onStart()
            if (resumed) mv.onResume()
            mv.getMapAsync { map ->
                if (mapView !== mv) return@getMapAsync
                googleMap = map
                try {
                    map.uiSettings.apply {
                        setAllGesturesEnabled(interactive)
                        isMapToolbarEnabled = false
                        isCompassEnabled = interactive
                        isZoomControlsEnabled = interactive
                    }
                    render(map)
                } catch (_: RuntimeException) {
                    tiles.reset(MapTileLoad.State.UNAVAILABLE)
                }
            }
        } catch (_: RuntimeException) {
            releaseMap()
            tiles.reset(MapTileLoad.State.UNAVAILABLE)
        }
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun release() {
        routeLoader?.cancel()
        observer?.let { owner?.lifecycle?.removeObserver(it) }
        observer = null
        owner = null
        tiles.active(false)
        releaseMap()
        resumed = false
        started = false
    }

    private fun releaseMap() {
        renderGeneration++
        tiles.reset()
        val mv = mapView ?: return
        mapView = null
        googleMap = null
        fallbackPins.clear()
        if (resumed) runCatching { mv.onPause() }
        if (started) runCatching { mv.onStop() }
        runCatching { mv.onDestroy() }
        removeView(mv)
    }

    private fun retryMap() {
        releaseMap()
        createMap()
    }

    private fun lifecycleOwner(context: Context): LifecycleOwner? = when (context) {
        is LifecycleOwner -> context
        is ContextWrapper -> lifecycleOwner(context.baseContext)
        else -> null
    }

    // Khi không có nút Thử lại, để thẻ native chứa bản đồ xử lý lượt nhấn và vùng cuộn xử lý thao tác kéo.
    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean {
        if (interactive) return false
        if (retryButton.visibility != VISIBLE || ev == null) return true
        // Leave only the retry hit area to this view. Tapping the rest of the preview must
        // still reach its clickable parent even when the embedded renderer failed.
        return ev.x !in (statusOverlay.left + retryButton.left).toFloat()..(statusOverlay.left + retryButton.right).toFloat() ||
            ev.y !in (statusOverlay.top + retryButton.top).toFloat()..(statusOverlay.top + retryButton.bottom).toFloat()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (interactive && hasMapContent) parent?.requestDisallowInterceptTouchEvent(
            ev.actionMasked != MotionEvent.ACTION_UP && ev.actionMasked != MotionEvent.ACTION_CANCEL
        )
        return super.dispatchTouchEvent(ev)
    }

    private fun resetRoute(interactiveMode: Boolean = false) {
        routeLoader?.cancel()
        routeLoader = null
        loadRoute = null
        googleMap?.setOnMarkerClickListener(null)
        if (interactive != interactiveMode) {
            releaseMap()
            interactive = interactiveMode
            render = { it.clear() }
        }
    }

    private fun renderOrCreate() {
        val map = googleMap
        if (map == null) {
            if (!tiles.state.retryable) createMap()
            return
        }
        try {
            render(map)
        } catch (_: RuntimeException) {
            tiles.reset(MapTileLoad.State.UNAVAILABLE)
        }
    }

    private fun hideStaleRoute() {
        googleMap?.clear()
        showMap(false)
        showOverlay("Phiên đăng nhập đã thay đổi.", centered = true)
    }

    fun showCatalogLoading(text: String? = null) {
        resetRoute()
        renderGeneration++
        val label = text?.takeIf { it.isNotBlank() } ?: context.getString(R.string.catalog_map_loading)
        showMap(false)
        showOverlay(label, centered = true, loading = true)
        render = { map ->
            map.clear()
            showMap(false)
            showOverlay(label, centered = true, loading = true)
        }
        renderOrCreate()
    }

    fun showCatalogError(message: String? = null, onRetry: (() -> Unit)? = null) {
        resetRoute()
        renderGeneration++
        val label = message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.catalog_map_error)
        showMap(false)
        showOverlay(label, centered = true, loading = false, onRetry = onRetry)
        render = { map ->
            map.clear()
            showMap(false)
            showOverlay(label, centered = true, loading = false, onRetry = onRetry)
        }
        renderOrCreate()
    }

    fun showCatalogPlace(place: CatalogPlace) {
        showCatalogPlaces(listOf(place))
    }

    fun showCatalogPlaces(places: List<CatalogPlace>) {
        resetRoute()
        renderGeneration++
        val validPlaces = places.mapNotNull { place ->
            coordinates(place.latitude, place.longitude)?.let { pos -> place to pos }
        }
        fun updateCatalogStatus() {
            showMap(validPlaces.isNotEmpty())
            val text = when {
                places.isEmpty() -> context.getString(R.string.catalog_map_empty)
                validPlaces.isEmpty() -> context.getString(R.string.catalog_map_no_coordinates)
                validPlaces.size < places.size ->
                    context.getString(R.string.catalog_map_partial_coordinates, places.size - validPlaces.size)
                else -> null
            }
            showOverlay(text, centered = validPlaces.isEmpty())
        }
        updateCatalogStatus()
        render = { map ->
            // The same renderer is reused with a new map after reattachment.
            val generation = renderGeneration
            map.clear()
            updateCatalogStatus()
            val allPoints = mutableListOf<LatLng>()
            val fallbackRes = R.drawable.bg_place_placeholder
            val pinSizeDp = if (validPlaces.size == 1) 42f else 38f
            validPlaces.forEach { (place, pos) ->
                allPoints.add(pos)
                val marker = map.addMarker(
                    MarkerOptions()
                        .position(pos)
                        .title(place.name)
                        .icon(fallbackPins.get(context, fallbackRes, ProfileUi.TEAL, sizeDp = pinSizeDp))
                ) ?: return@forEach
                MapPhotoMarker.update(context, marker, place.imageUrl, fallbackRes, ProfileUi.TEAL, sizeDp = pinSizeDp) {
                    generation == renderGeneration && isAttachedToWindow && googleMap === map
                }
            }
            fit(map, allPoints)
        }
        renderOrCreate()
    }

    fun showSinglePlace(spec: DestinationSpec) {
        resetRoute()
        renderGeneration++
        val pos = if (spec.hasExplicitCoordinates) coordinates(spec.latitude, spec.longitude) else null
        val fallbackRes = spec.image.takeIf { it != 0 } ?: R.drawable.bg_place_placeholder
        fun showAvailability() {
            showMap(pos != null)
            showOverlay(
                if (pos == null) "Chưa có tọa độ cho địa điểm này" else null,
                centered = pos == null
            )
        }
        // Hiển thị trạng thái trống đúng thực tế cả khi Google Maps đang tải hoặc không thể dùng khi ngoại tuyến.
        showAvailability()
        render = { map ->
            map.clear()
            showAvailability()
            if (pos != null) {
                val generation = renderGeneration
                map.addMarker(
                    MarkerOptions().position(pos).title(spec.name)
                        .icon(fallbackPins.get(context, fallbackRes, ProfileUi.TEAL, sizeDp = 42f))
                )?.let { marker ->
                    MapPhotoMarker.update(context, marker, spec.imageUrl, fallbackRes, ProfileUi.TEAL, sizeDp = 42f) {
                        generation == renderGeneration && isAttachedToWindow && googleMap === map
                    }
                }
                fit(map, listOf(pos), singleZoom = 14f)
            }
        }
        renderOrCreate()
    }

    /** Non-interactive preview; the surrounding card can open InteractiveMapActivity. */
    fun showTripRoute(trip: ManualTrip, selectedDay: Int = -1, visitedOnly: Boolean = false) {
        if (id == View.NO_ID) id = R.id.trip_route_map_preview
        bindRoute(trip, selectedDay, visitedOnly, false, null, {})
    }

    /** Full SDK map inside a journal/summary. Selection is by trip stop ID, never by place ID. */
    fun showInteractiveTripRoute(
        trip: ManualTrip, selectedDay: Int = -1, visitedOnly: Boolean = true,
        selectedStopId: String? = null, onStopSelected: (TripStop) -> Unit = {}
    ) = bindRoute(trip, selectedDay, visitedOnly, true, selectedStopId, onStopSelected)

    private fun bindRoute(
        trip: ManualTrip, day: Int, visitedOnly: Boolean, interactiveMode: Boolean,
        selectedStopId: String?, onSelect: (TripStop) -> Unit
    ) {
        resetRoute(interactiveMode)
        val loader = TripRouteLoader(context)
        routeLoader = loader
        var selectedId = selectedStopId
        val confirmedOnly = visitedOnly || TripLifecycle.isPast(trip, TripHistoryData.today())
        fun display(route: TripMapData.Route?) {
            renderGeneration++
            val hasPoints = route?.points?.isNotEmpty() == true
            showMap(hasPoints)
            showOverlay(route.statusText(confirmedOnly), centered = !hasPoints,
                loading = !hasPoints && (route == null || route.loading),
                onRetry = if (route?.canRetry == true) ({ loadRoute?.invoke(); Unit }) else null)
            render = render@{ map ->
                map.clear()
                if (!loader.isCurrent) { hideStaleRoute(); return@render }
                if (route == null) return@render
                val generation = renderGeneration
                val points = route.points.map { LatLng(it.latitude, it.longitude) }
                if (points.size >= 2) map.addPolyline(PolylineOptions().addAll(points).width(3 * density).color(ProfileUi.TEAL))
                route.stops.forEachIndexed { index, entry ->
                    val pt = entry.point ?: return@forEachIndexed
                    val color = if (entry.visited) 0xFF2B7A3E.toInt() else ProfileUi.TEAL
                    val fallback = R.drawable.bg_place_placeholder
                    val marker = map.addMarker(MarkerOptions().position(LatLng(pt.latitude, pt.longitude))
                        .title("${index + 1}. ${entry.stop.title}")
                        .snippet("Ngày ${entry.day + 1} · ${entry.stop.time} · ${if (entry.visited) "Đã ghé" else "Kế hoạch"}")
                        .icon(fallbackPins.get(context, fallback, color, index + 1, 40f))) ?: return@forEachIndexed
                    marker.tag = entry.stop.id
                    if (interactiveMode && selectedId == entry.stop.id) marker.showInfoWindow()
                    MapPhotoMarker.update(context, marker, entry.stop.imageUrl, fallback, color, index + 1, 40f) {
                        generation == renderGeneration && isAttachedToWindow && googleMap === map && loader.isCurrent
                    }
                }
                if (interactiveMode) map.setOnMarkerClickListener { marker ->
                    if (!loader.isCurrent) { hideStaleRoute(); return@setOnMarkerClickListener true }
                    if (generation != renderGeneration) return@setOnMarkerClickListener true
                    val entry = route.stops.firstOrNull { it.stop.id == marker.tag } ?: return@setOnMarkerClickListener true
                    selectedId = entry.stop.id
                    marker.showInfoWindow()
                    onSelect(entry.stop)
                    true
                }
                val focus = if (interactiveMode) route.stops.firstOrNull { it.stop.id == selectedId }?.point else null
                if (focus != null) {
                    fit(map, listOf(LatLng(focus.latitude, focus.longitude)), 15f) { loader.isCurrent }
                } else fit(map, points, scopeIsCurrent = { loader.isCurrent })
            }
            renderOrCreate()
        }
        display(null)
        loadRoute = load@{
            if (!loader.isCurrent) { hideStaleRoute(); return@load }
            val scope = owner?.lifecycleScope ?: return@load
            loader.load(scope, trip, confirmedOnly, day, ::display)
        }
        if (started) loadRoute?.invoke()
        else if (isAttachedToWindow && mapView == null) createMap()
    }

    private fun fit(map: GoogleMap, points: List<LatLng>, singleZoom: Float = 13f, scopeIsCurrent: () -> Boolean = { true }) {
        if (points.isEmpty()) return
        val generation = renderGeneration
        tiles.reset(MapTileLoad.State.LOADING)
        mapView?.doOnLayout { viewport ->
            if (generation != renderGeneration || googleMap !== map || mapView !== viewport) return@doOnLayout
            if (!scopeIsCurrent()) { hideStaleRoute(); return@doOnLayout }
            val widthDp = viewport.width / density
            val heightDp = viewport.height / density
            if (widthDp <= 0 || heightDp <= 0) return@doOnLayout
            // The Home/Explore summary overlays the bottom of the SDK view. Reserve that space
            // for the actual pins, as well as Google's attribution (not just the camera bounds).
            val container = parent as? FrameLayout
            val covered = container?.let { frame -> (0 until frame.childCount).map { frame.getChildAt(it) }
                .filter { it !== this && it.visibility == VISIBLE }
                .mapNotNull { child -> (child.layoutParams as? LayoutParams)?.takeIf {
                    (it.gravity and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM
                }?.let { child.measuredHeight + it.bottomMargin } }.maxOrNull() } ?: 0
            val bottom = covered.coerceAtMost(viewport.height / 2)
            // Target a little below center so the circle above the pin tip is not clipped on Detail.
            val top = (36 * density).toInt().coerceAtMost((viewport.height - bottom) / 3)
            try {
                map.setPadding(0, top, 0, bottom)
                val cameraUpdate = if (points.distinct().size == 1) {
                    CameraUpdateFactory.newLatLngZoom(points.first(), singleZoom)
                } else {
                    val bounds = LatLngBounds.builder().apply { points.forEach { include(it) } }.build()
                    val camera = LiteMapCamera.fit(bounds.southwest.latitude, bounds.southwest.longitude,
                        bounds.northeast.latitude, bounds.northeast.longitude,
                        (widthDp - 42).coerceAtLeast(1f).toDouble(),
                        (heightDp - (top + bottom) / density - 36).coerceAtLeast(1f).toDouble())
                    CameraUpdateFactory.newLatLngZoom(LatLng(camera.latitude, camera.longitude), camera.zoom.toFloat())
                }
                map.moveCamera(cameraUpdate)
                tiles.awaitTiles(map)
            } catch (_: RuntimeException) {
                tiles.reset(MapTileLoad.State.UNAVAILABLE)
            }
        }
    }

    private fun coordinates(lat: Double?, lng: Double?): LatLng? =
        if (CatalogMapData.hasValidCoordinates(lat, lng)) LatLng(lat!!, lng!!) else null

    private fun showMap(visible: Boolean) {
        hasMapContent = visible
        if (!visible) tiles.reset()
        mapView?.visibility = if (visible) VISIBLE else INVISIBLE
    }

    private fun showOverlay(
        text: String?,
        centered: Boolean = false,
        loading: Boolean = false,
        onRetry: (() -> Unit)? = null
    ) {
        dataText = text
        dataCentered = centered
        dataLoading = loading
        dataRetry = onRetry
        updateOverlay()
    }

    private fun updateOverlay() {
        val state = tiles.state
        val showTiles = hasMapContent && state != MapTileLoad.State.LOADED
        val text = if (showTiles) context.getString(state.message.takeIf { it != 0 } ?: R.string.map_tiles_loading) else dataText
        val loading = if (showTiles) !state.retryable else dataLoading
        val onRetry = if (showTiles) (if (state.retryable) ::retryMap else null) else dataRetry
        val centered = if (showTiles) false else dataCentered
        message.id = if (showTiles) R.id.map_tile_message else View.NO_ID
        retryButton.id = if (showTiles) R.id.map_tile_retry else View.NO_ID
        retryButton.setText(if (showTiles) R.string.map_tiles_retry else R.string.home_catalog_retry)
        if (text == null && !loading && onRetry == null) {
            statusOverlay.visibility = GONE
            statusProgress.visibility = GONE
            retryButton.visibility = GONE
            retryButton.setOnClickListener(null)
            return
        }
        statusOverlay.visibility = VISIBLE
        statusProgress.visibility = if (loading) VISIBLE else GONE
        message.text = text.orEmpty()
        message.visibility = if (text.isNullOrBlank()) GONE else VISIBLE
        message.gravity = if (centered) Gravity.CENTER else Gravity.START
        if (onRetry != null) {
            retryButton.visibility = VISIBLE
            retryButton.setOnClickListener { onRetry() }
        } else {
            retryButton.visibility = GONE
            retryButton.setOnClickListener(null)
        }
        statusOverlay.gravity = if (centered) Gravity.CENTER else Gravity.START
        statusOverlay.layoutParams = LayoutParams(
            -1,
            if (centered) -1 else -2,
            if (centered) Gravity.CENTER else Gravity.TOP
        )
        statusOverlay.setBackgroundColor(if (centered) 0xFFE4F2EE.toInt() else 0xEFFFFFFF.toInt())
    }
}
