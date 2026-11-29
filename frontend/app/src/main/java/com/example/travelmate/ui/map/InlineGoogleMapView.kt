package com.example.travelmate.ui.map
import com.example.travelmate.domain.model.DestinationSpec

import com.example.travelmate.data.local.seed.DiscoveryCatalog
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.map.MapPinRenderer
import com.example.travelmate.ui.profile.ProfileUi
import android.content.Context
import android.content.ContextWrapper
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.TextView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.example.travelmate.domain.model.ManualTrip
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions

/** Bản xem trước ảnh trên Google Maps chỉ để xem. Khi xóa tab, bộ vẽ của tab được giải phóng ngay. */
class InlineGoogleMapView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private var mapView: MapView? = null
    private var googleMap: GoogleMap? = null
    private var owner: LifecycleOwner? = null
    private var observer: DefaultLifecycleObserver? = null
    private var started = false
    private var resumed = false
    private var hasMapContent = true
    private var renderGeneration = 0
    private var render: (GoogleMap) -> Unit = ::renderArea
    private val message = TextView(context).apply {
        textSize = 11f
        setTextColor(ProfileUi.INK)
        setBackgroundColor(0xEFFFFFFF.toInt())
        val pad = (8 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        visibility = GONE
    }

    init {
        addView(android.view.View(context).apply {
            setBackgroundColor(0xFFE4F2EE.toInt())
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(-1, -1))
        addView(message, LayoutParams(-1, -2, android.view.Gravity.TOP))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (mapView != null) return
        try {
            val mv = MapView(context, GoogleMapOptions().liteMode(true).mapToolbarEnabled(false))
            mv.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            mapView = mv
            mv.visibility = if (hasMapContent) VISIBLE else INVISIBLE
            addView(mv, 1, LayoutParams(-1, -1))
            mv.onCreate(null)
            mv.getMapAsync { map ->
                if (mapView !== mv) return@getMapAsync
                googleMap = map
                map.uiSettings.apply { setAllGesturesEnabled(false); isMapToolbarEnabled = false; isCompassEnabled = false; isZoomControlsEnabled = false }
                render(map)
            }
            owner = lifecycleOwner(context)
            observer = object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) { if (!started) { mv.onStart(); started = true } }
                override fun onResume(owner: LifecycleOwner) { if (!resumed) { mv.onResume(); resumed = true } }
                override fun onPause(owner: LifecycleOwner) { if (resumed) { mv.onPause(); resumed = false } }
                override fun onStop(owner: LifecycleOwner) { if (started) { mv.onStop(); started = false } }
                override fun onDestroy(owner: LifecycleOwner) { releaseMap() }
            }
            owner?.lifecycle?.addObserver(observer!!)
        } catch (exception: RuntimeException) {
            Log.w("InlineGoogleMap", "Cannot initialize map preview", exception)
            releaseMap()
            showMessage("Bản đồ chưa sẵn sàng · Chạm để mở")
        }
    }

    override fun onDetachedFromWindow() {
        releaseMap()
        super.onDetachedFromWindow()
    }

    private fun releaseMap() {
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

    // Để thẻ native chứa bản đồ xử lý lượt nhấn và vùng cuộn bên ngoài xử lý thao tác kéo.
    override fun onInterceptTouchEvent(ev: MotionEvent?) = true

    fun showAreaPlaces() { renderGeneration++; render = ::renderArea; googleMap?.let(render) }

    fun showSinglePlace(spec: DestinationSpec) {
        renderGeneration++
        val pos = coordinates(spec.latitude, spec.longitude)
        fun showAvailability() {
            showMap(pos != null)
            showMessage(if (pos == null) "Chưa có vị trí cụ thể\nChạm để tìm địa điểm" else null,
                centered = pos == null)
        }
        // Hiển thị trạng thái trống đúng thực tế cả khi Google Maps đang tải hoặc không thể dùng khi ngoại tuyến.
        showAvailability()
        render = { map ->
            map.clear()
            showAvailability()
            if (pos != null) {
                map.addMarker(MarkerOptions().position(pos).title(spec.name)
                    .icon(MapPinRenderer.createPhotoPin(context, spec.image, sizeDp = 42f)))
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(pos, 14f))
            }
        }
        googleMap?.let(render)
    }

    fun showTripRoute(trip: ManualTrip, selectedDay: Int = -1, visitedOnly: Boolean = false) {
        val generation = ++renderGeneration
        render = { map ->
            map.clear()
            val entries = TripMapData.stops(context, trip, visitedOnly, selectedDay)
            val allPoints = mutableListOf<LatLng>()
            val segments = mutableListOf<MutableList<LatLng>>()
            var previousDay: Int? = null
            entries.forEachIndexed { index, entry ->
                val pos = coordinates(entry.spec.latitude, entry.spec.longitude)
                if (pos == null) { previousDay = null; return@forEachIndexed }
                allPoints.add(pos)
                if (previousDay != entry.day || segments.isEmpty()) segments.add(mutableListOf())
                segments.last().add(pos)
                previousDay = entry.day
                val borderColor = when {
                    index == 0 -> 0xFFC04B22.toInt()
                    entry.visited -> 0xFF2B7A3E.toInt()
                    else -> ProfileUi.TEAL
                }
                val fallbackRes = entry.stop.image.takeIf { it != 0 }
                    ?: entry.spec.image.takeIf { it != 0 }
                    ?: TripImages.coverFallback(trip)
                val marker = map.addMarker(MarkerOptions().position(pos).title("${index + 1}. ${entry.stop.title}")
                    .icon(MapPinRenderer.createPhotoPin(context, fallbackRes, borderColor, badgeNumber = index + 1, sizeDp = 40f)))
                val imageUrl = entry.stop.imageUrl?.takeIf { it.isNotBlank() } ?: trip.coverImageUrl
                if (marker != null && !imageUrl.isNullOrBlank()) {
                    TripImages.fetchBitmapAsync(imageUrl, 160) { bitmap ->
                        if (bitmap != null && generation == renderGeneration && isAttachedToWindow && googleMap === map) {
                            marker.setIcon(MapPinRenderer.createPhotoPin(context, bitmap, fallbackRes, borderColor, badgeNumber = index + 1, sizeDp = 40f))
                        }
                    }
                }
            }
            segments.filter { it.size >= 2 }.forEach {
                map.addPolyline(PolylineOptions().addAll(it).width(3 * resources.displayMetrics.density).color(ProfileUi.TEAL))
            }
            showMap(allPoints.isNotEmpty())
            showMessage(when {
                entries.isEmpty() -> "Chưa ghi nhận địa điểm tham quan"
                allPoints.isEmpty() -> "Các địa điểm này chưa có tọa độ chính xác"
                allPoints.size < entries.size -> "${entries.size - allPoints.size} địa điểm chưa có tọa độ chính xác"
                else -> null
            }, centered = allPoints.isEmpty())
            fit(map, allPoints)
        }
        googleMap?.let(render)
    }

    private fun renderArea(map: GoogleMap) {
        showMap(true)
        showMessage(null)
        map.clear()
        val points = mutableListOf<LatLng>()
        DiscoveryCatalog.categories.flatMap { it.places }.distinctBy { it.id }.forEach {
            val pos = coordinates(it.latitude, it.longitude) ?: return@forEach
            points.add(pos)
            map.addMarker(MarkerOptions().position(pos).title(it.name)
                .icon(MapPinRenderer.createPhotoPin(context, it.image, sizeDp = 38f)))
        }
        fit(map, points)
    }

    private fun fit(map: GoogleMap, points: List<LatLng>) {
        if (points.isEmpty()) return
        if (points.distinct().size == 1) map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 13f))
        else {
            // Kích thước được chỉ định rõ cũng có hiệu lực trước lần bố trí đầu tiên.
            val w = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val h = height.takeIf { it > 0 } ?: (180 * resources.displayMetrics.density).toInt()
            val padding = (20 * resources.displayMetrics.density).toInt().coerceAtMost(minOf(w, h) / 4)
            map.moveCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().apply { points.forEach { include(it) } }.build(), w, h, padding))
        }
    }

    private fun coordinates(lat: Double?, lng: Double?): LatLng? =
        if (lat != null && lng != null && lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0) {
            LatLng(lat, lng)
        } else null

    private fun showMap(visible: Boolean) {
        hasMapContent = visible
        mapView?.visibility = if (visible) VISIBLE else INVISIBLE
    }

    private fun showMessage(text: String?, centered: Boolean = false) {
        message.text = text
        message.visibility = if (text == null) GONE else VISIBLE
        message.gravity = if (centered) android.view.Gravity.CENTER else android.view.Gravity.START
        message.layoutParams = LayoutParams(-1, if (centered) -1 else -2,
            if (centered) android.view.Gravity.CENTER else android.view.Gravity.TOP)
        message.setBackgroundColor(if (centered) 0xFFE4F2EE.toInt() else 0xEFFFFFFF.toInt())
    }
}
