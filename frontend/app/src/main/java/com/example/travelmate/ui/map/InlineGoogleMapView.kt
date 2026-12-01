package com.example.travelmate.ui.map

import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.Log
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
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.R
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.ui.trip.TripImages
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
        createMap()
    }

    private fun createMap() {
        if (mapView != null) return
        try {
            val mv = MapView(context, GoogleMapOptions().liteMode(!interactive).mapToolbarEnabled(false))
            mv.importantForAccessibility = if (interactive) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            mapView = mv
            mv.visibility = if (hasMapContent) VISIBLE else INVISIBLE
            addView(mv, 1, LayoutParams(-1, -1))
            mv.onCreate(null)
            mv.getMapAsync { map ->
                if (mapView !== mv) return@getMapAsync
                googleMap = map
                map.uiSettings.apply {
                    setAllGesturesEnabled(interactive)
                    isMapToolbarEnabled = false
                    isCompassEnabled = interactive
                    isZoomControlsEnabled = interactive
                }
                render(map)
            }
            owner = lifecycleOwner(context)
            observer = object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    if (!started) { mv.onStart(); started = true }
                    loadRoute?.invoke()
                }
                override fun onResume(owner: LifecycleOwner) {
                    if (!resumed) { mv.onResume(); resumed = true }
                    if (routeLoader?.isCurrent == false) hideStaleRoute()
                }
                override fun onPause(owner: LifecycleOwner) { if (resumed) { mv.onPause(); resumed = false } }
                override fun onStop(owner: LifecycleOwner) {
                    routeLoader?.cancel()
                    if (started) { mv.onStop(); started = false }
                }
                override fun onDestroy(owner: LifecycleOwner) { releaseMap() }
            }
            owner?.lifecycle?.addObserver(observer!!)
        } catch (exception: RuntimeException) {
            Log.w("InlineGoogleMap", "Cannot initialize map preview", exception)
            releaseMap()
            showMap(false)
            if (routeLoader == null) {
                showOverlay(context.getString(R.string.catalog_map_open_hint), centered = true)
            } else {
                showOverlay(context.getString(R.string.catalog_map_error), centered = true, onRetry = ::createMap)
            }
        }
    }

    override fun onDetachedFromWindow() {
        releaseMap()
        super.onDetachedFromWindow()
    }

    private fun releaseMap() {
        routeLoader?.cancel()
        renderGeneration++
        observer?.let { owner?.lifecycle?.removeObserver(it) }
        observer = null
        owner = null
        val mv = mapView ?: return
        if (resumed) mv.onPause()
        if (started) mv.onStop()
        mv.onDestroy()
        removeView(mv)
        resumed = false
        started = false
        mapView = null
        googleMap = null
    }

    private fun lifecycleOwner(context: Context): LifecycleOwner? = when (context) {
        is LifecycleOwner -> context
        is ContextWrapper -> lifecycleOwner(context.baseContext)
        else -> null
    }

    // Khi không có nút Thử lại, để thẻ native chứa bản đồ xử lý lượt nhấn và vùng cuộn xử lý thao tác kéo.
    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = !interactive && retryButton.visibility != VISIBLE

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (interactive && hasMapContent) parent?.requestDisallowInterceptTouchEvent(
            ev.actionMasked != MotionEvent.ACTION_UP && ev.actionMasked != MotionEvent.ACTION_CANCEL
        )
        return super.dispatchTouchEvent(ev)
    }

    private fun resetRoute(interactiveMode: Boolean = false, deferMapCreation: Boolean = false) {
        routeLoader?.cancel()
        routeLoader = null
        loadRoute = null
        googleMap?.setOnMarkerClickListener(null)
        if (interactive != interactiveMode) {
            releaseMap()
            interactive = interactiveMode
            render = { it.clear() }
            // Route bindings create the map after installing the new loader and its retry handler.
            if (!deferMapCreation && isAttachedToWindow) createMap()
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
        googleMap?.let(render)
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
        googleMap?.let(render)
    }

    fun showCatalogPlace(place: CatalogPlace) {
        showCatalogPlaces(listOf(place))
    }

    fun showCatalogPlaces(places: List<CatalogPlace>) {
        resetRoute()
        val generation = ++renderGeneration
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
                        .icon(MapPinRenderer.createPhotoPin(context, fallbackRes, ProfileUi.TEAL, sizeDp = pinSizeDp))
                )
                val imageUrl = place.imageUrl?.takeIf { it.isNotBlank() }
                if (marker != null && imageUrl != null) {
                    TripImages.fetchBitmapAsync(imageUrl, 160) { bitmap ->
                        if (bitmap != null && generation == renderGeneration && isAttachedToWindow && googleMap === map) {
                            try {
                                marker.setIcon(
                                    MapPinRenderer.createPhotoPin(
                                        context,
                                        bitmap,
                                        fallbackRes,
                                        ProfileUi.TEAL,
                                        sizeDp = pinSizeDp
                                    )
                                )
                            } catch (_: IllegalArgumentException) {
                            }
                        }
                    }
                }
            }
            fit(map, allPoints)
        }
        googleMap?.let(render)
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
                val marker = map.addMarker(
                    MarkerOptions().position(pos).title(spec.name)
                        .icon(MapPinRenderer.createPhotoPin(context, fallbackRes, sizeDp = 42f))
                )
                val imageUrl = spec.imageUrl?.takeIf { it.isNotBlank() }
                if (marker != null && imageUrl != null) {
                    TripImages.fetchBitmapAsync(imageUrl, 160) { bitmap ->
                        if (bitmap != null && generation == renderGeneration && isAttachedToWindow && googleMap === map) {
                            try {
                                marker.setIcon(MapPinRenderer.createPhotoPin(context, bitmap, fallbackRes, sizeDp = 42f))
                            } catch (_: IllegalArgumentException) {
                            }
                        }
                    }
                }
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(pos, 14f))
            }
        }
        googleMap?.let(render)
    }

    /** Lite preview; the surrounding card can open InteractiveMapActivity. */
    fun showTripRoute(trip: ManualTrip, selectedDay: Int = -1, visitedOnly: Boolean = false) =
        bindRoute(trip, selectedDay, visitedOnly, false, null, {})

    /** Full SDK map inside a journal/summary. Selection is by trip stop ID, never by place ID. */
    fun showInteractiveTripRoute(
        trip: ManualTrip, selectedDay: Int = -1, visitedOnly: Boolean = true,
        selectedStopId: String? = null, onStopSelected: (TripStop) -> Unit = {}
    ) = bindRoute(trip, selectedDay, visitedOnly, true, selectedStopId, onStopSelected)

    private fun bindRoute(
        trip: ManualTrip, day: Int, visitedOnly: Boolean, interactiveMode: Boolean,
        selectedStopId: String?, onSelect: (TripStop) -> Unit
    ) {
        resetRoute(interactiveMode, deferMapCreation = true)
        val loader = TripRouteLoader(context)
        routeLoader = loader
        var selectedId = selectedStopId
        val confirmedOnly = visitedOnly || TripLifecycle.isPast(trip, TripHistoryData.today())
        fun display(route: TripMapData.Route?) {
            val generation = ++renderGeneration
            val hasPoints = route?.points?.isNotEmpty() == true
            showMap(hasPoints)
            showOverlay(route.statusText(confirmedOnly), centered = !hasPoints,
                loading = !hasPoints && (route == null || route.loading),
                onRetry = if (route?.canRetry == true) ({ loadRoute?.invoke(); Unit }) else null)
            render = render@{ map ->
                map.clear()
                if (!loader.isCurrent) { hideStaleRoute(); return@render }
                if (route == null) return@render
                val points = route.points.map { LatLng(it.latitude, it.longitude) }
                if (points.size >= 2) map.addPolyline(PolylineOptions().addAll(points).width(3 * density).color(ProfileUi.TEAL))
                route.stops.forEachIndexed { index, entry ->
                    val pt = entry.point ?: return@forEachIndexed
                    val color = if (entry.visited) 0xFF2B7A3E.toInt() else ProfileUi.TEAL
                    val fallback = entry.stop.image.takeIf { it != 0 } ?: R.drawable.bg_place_placeholder
                    val marker = map.addMarker(MarkerOptions().position(LatLng(pt.latitude, pt.longitude))
                        .title("${index + 1}. ${entry.stop.title}")
                        .snippet("Ngày ${entry.day + 1} · ${entry.stop.time} · ${if (entry.visited) "Đã ghé" else "Kế hoạch"}")
                        .icon(MapPinRenderer.createPhotoPin(context, fallback, color, index + 1, 40f))) ?: return@forEachIndexed
                    marker.tag = entry.stop.id
                    if (interactiveMode && selectedId == entry.stop.id) marker.showInfoWindow()
                    entry.stop.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        TripImages.fetchBitmapAsync(url, 160) { bitmap ->
                            if (bitmap != null && generation == renderGeneration && isAttachedToWindow && googleMap === map && loader.isCurrent) {
                                try {
                                    marker.setIcon(MapPinRenderer.createPhotoPin(context, bitmap, fallback, color, index + 1, 40f))
                                } catch (_: IllegalArgumentException) {
                                }
                            }
                        }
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
                    map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(focus.latitude, focus.longitude), 15f))
                } else fit(map, points, scopeIsCurrent = { loader.isCurrent })
            }
            googleMap?.let(render)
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

    private fun fit(map: GoogleMap, points: List<LatLng>, scopeIsCurrent: () -> Boolean = { true }) {
        if (points.isEmpty()) return
        if (points.distinct().size == 1) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 13f))
        } else {
            val bounds = LatLngBounds.builder().apply { points.forEach { include(it) } }.build()
            val generation = renderGeneration
            mapView?.doOnLayout { viewport ->
                if (generation != renderGeneration || googleMap !== map || mapView !== viewport) return@doOnLayout
                if (!scopeIsCurrent()) { hideStaleRoute(); return@doOnLayout }
                val widthDp = viewport.width.toDouble() / density
                val heightDp = viewport.height.toDouble() / density
                if (widthDp <= 0 || heightDp <= 0) return@doOnLayout
                val paddingDp = minOf(20.0, minOf(widthDp, heightDp) / 4)
                // Lite mode renders whole zoom levels; give it an explicit fitted camera.
                val camera = LiteMapCamera.fit(
                    south = bounds.southwest.latitude,
                    west = bounds.southwest.longitude,
                    north = bounds.northeast.latitude,
                    east = bounds.northeast.longitude,
                    widthDp = widthDp - 2 * paddingDp,
                    heightDp = heightDp - 2 * paddingDp
                )
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(camera.latitude, camera.longitude), camera.zoom.toFloat()))
            }
        }
    }

    private fun coordinates(lat: Double?, lng: Double?): LatLng? =
        if (CatalogMapData.hasValidCoordinates(lat, lng)) LatLng(lat!!, lng!!) else null

    private fun showMap(visible: Boolean) {
        hasMapContent = visible
        mapView?.visibility = if (visible) VISIBLE else INVISIBLE
    }

    private fun showOverlay(
        text: String?,
        centered: Boolean = false,
        loading: Boolean = false,
        onRetry: (() -> Unit)? = null
    ) {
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
