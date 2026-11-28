package com.example.travelmate.ui.map

import com.example.travelmate.R
import com.example.travelmate.ui.common.AppChoiceSheet
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.ui.map.MapPinRenderer
import com.example.travelmate.ui.profile.ProfileUi
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.ui.journal.JournalImages
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.ui.trip.StopJournalActions
import com.example.travelmate.ui.journal.TripJournalActivity
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.trip.TripImages
import com.example.travelmate.ui.trip.TripScreenRefresh
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap

/** Ghim ảnh, tuyến đường theo ngày và nhật ký đều tham chiếu đúng định danh chuyến đi/điểm dừng. */
class InteractiveMapActivity : AppCompatActivity(), OnMapReadyCallback {
    private lateinit var ui: ProfileUi
    private var googleMap: GoogleMap? = null
    private var tripId: String? = null
    private var singlePlaceId: String? = null
    private var selectedDay = -1
    private var selectedFilter = "ALL"
    private var visitedOnly = false
    private var selectedKey: String? = null
    private var cardOpen = true
    private var trip: ManualTrip? = null
    private var items = emptyList<PlaceMarkerData>()
    private var selected: PlaceMarkerData? = null
    private val markers = mutableMapOf<String, Marker>()
    private val pinCache = mutableMapOf<String, BitmapDescriptor>()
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
    private val tripRefresher = TripScreenRefresh()
    private var mapDrawGeneration = 0

    companion object {
        const val EXTRA_AREA_ID = "area_id"
        const val EXTRA_TRIP_ID = "trip_id"
        const val EXTRA_PLACE_ID = "place_id"
        private const val EXTRA_VISITED_ONLY = "visited_only"
        private const val EXTRA_DAY = "selected_day"

        fun areaIntent(context: Context, areaId: String = "da_nang") =
            Intent(context, InteractiveMapActivity::class.java).putExtra(EXTRA_AREA_ID, areaId)

        fun tripIntent(context: Context, tripId: String, visitedOnly: Boolean = false, day: Int = -1) =
            Intent(context, InteractiveMapActivity::class.java).putExtra(EXTRA_TRIP_ID, tripId)
                .putExtra(EXTRA_VISITED_ONLY, visitedOnly).putExtra(EXTRA_DAY, day)

        fun placeIntent(context: Context, placeId: String) =
            Intent(context, InteractiveMapActivity::class.java).putExtra(EXTRA_PLACE_ID, placeId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ProfileUi(this)
        tripId = intent.getStringExtra(EXTRA_TRIP_ID)
        singlePlaceId = intent.getStringExtra(EXTRA_PLACE_ID)
        trip = tripId?.let { TripRepository.from(this).resolveTrip(it) }
        selectedDay = savedInstanceState?.getInt("day") ?: intent.getIntExtra(EXTRA_DAY, -1)
        selectedFilter = savedInstanceState?.getString("filter") ?: "ALL"
        visitedOnly = savedInstanceState?.getBoolean("visited_only") ?: (
            intent.getBooleanExtra(EXTRA_VISITED_ONLY, false) || trip?.let {
                TripLifecycle.isPast(it, TripHistoryData.today())
            } == true)
        selectedKey = savedInstanceState?.getString("selected_key")
        cardOpen = savedInstanceState?.getBoolean("card_open") ?: true
        restoredCamera = savedInstanceState != null && savedInstanceState.getInt("orientation") == resources.configuration.orientation
        buildLayout()
        refreshData(fitCamera = false)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (cardScroll.visibility == View.VISIBLE && singlePlaceId == null) {
                    cardOpen = false
                    cardScroll.visibility = View.GONE
                } else finish()
            }
        })
        val fragment = supportFragmentManager.findFragmentById(R.id.map_fragment_container) as? SupportMapFragment
            ?: SupportMapFragment.newInstance().also {
                supportFragmentManager.beginTransaction().replace(R.id.map_fragment_container, it).commit()
            }
        fragment.getMapAsync(this)
    }

    override fun onResume() {
        super.onResume()
        if (::bottomCard.isInitialized) {
            val hadTripBefore = trip != null
            refreshData(fitCamera = false)
            val id = tripId
            if (id != null) {
                tripRefresher.refresh(this, id) {
                    if (!isFinishing && !isDestroyed) refreshData(fitCamera = !hadTripBefore)
                }
            }
        }
    }

    override fun onDestroy() {
        tripRefresher.invalidate()
        mapDrawGeneration++
        markers.clear()
        pinCache.clear()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("day", selectedDay)
        outState.putInt("orientation", resources.configuration.orientation)
        outState.putString("filter", selectedFilter)
        outState.putBoolean("visited_only", visitedOnly)
        outState.putString("selected_key", selectedKey)
        outState.putBoolean("card_open", cardOpen)
        super.onSaveInstanceState(outState)
    }

    private fun buildLayout() {
        val root = FrameLayout(this).apply { setBackgroundColor(0xFFE4F2EE.toInt()) }
        root.addView(FrameLayout(this).apply { id = R.id.map_fragment_container }, FrameLayout.LayoutParams(-1, -1))
        mapEmptyMessage = ui.text("Chưa có vị trí cụ thể để hiển thị trên bản đồ", 14f, color = ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24))
            setBackgroundColor(0xFFE4F2EE.toInt())
            visibility = View.GONE
        }
        root.addView(mapEmptyMessage, FrameLayout.LayoutParams(-1, -1))
        topOverlay = ui.column()
        val bar = ui.row().apply {
            background = ui.rounded(Color.WHITE, 18)
            elevation = ui.dp(4).toFloat()
            setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        }
        bar.addView(ui.icon(R.drawable.ic_arrow_back, 22).apply {
            setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13))
            contentDescription = "Quay lại"
            isFocusable = true
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        val heading = ui.column()
        heading.addView(ui.text(when {
            tripId != null -> "Bản đồ hành trình chuyến đi"
            singlePlaceId != null -> "Vị trí địa điểm"
            else -> "Khám phá địa điểm trên bản đồ"
        }, 15f, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        trip?.let { heading.addView(ui.text(it.name, 11f, color = ProfileUi.MUTED).apply { maxLines = 1 }) }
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
        root.addView(topOverlay, FrameLayout.LayoutParams(if (isLandscape()) resources.displayMetrics.widthPixels - sidePanelWidth else -1, -2, Gravity.TOP or Gravity.START))

        bottomOverlay = ui.column()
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
        root.addView(bottomOverlay, FrameLayout.LayoutParams(if (isLandscape()) sidePanelWidth else -1, -2, Gravity.BOTTOM or Gravity.END))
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
        topOverlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateMapPadding() }
        bottomOverlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateMapPadding() }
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
        if (currentTrip != null) {
            filterRow { row ->
                row.addView(chip("Lịch trình", !visitedOnly) { visitedOnly = false; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                ui.addGap(row, 8)
                row.addView(chip("Đã tham quan", visitedOnly) { visitedOnly = true; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                ui.addGap(row, 8)
                row.addView(chip("Nhật ký theo ngày", false) { openDayJournals(currentTrip) }, LinearLayout.LayoutParams(-2, -2))
            }
            filterRow { row ->
                row.addView(chip("Tất cả", selectedDay == -1) { selectedDay = -1; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                for (day in 0 until TripMapData.dayCount(this, currentTrip)) {
                    ui.addGap(row, 8)
                    row.addView(chip("Ngày ${day + 1}", selectedDay == day) { selectedDay = day; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                }
            }
        } else if (singlePlaceId == null) {
            filterRow { row ->
                listOf("Tất cả" to "ALL", "Biển" to "Biển", "Thiên nhiên" to "Thiên nhiên", "Ẩm thực" to "Ẩm thực", "Văn hóa" to "Văn hóa").forEachIndexed { i, (label, key) ->
                    if (i > 0) ui.addGap(row, 8)
                    row.addView(chip(label, selectedFilter == key) { selectedFilter = key; selectFilter() }, LinearLayout.LayoutParams(-2, -2))
                }
            }
        }
    }

    private fun selectFilter() {
        selectedKey = null
        cardOpen = true
        refreshData(fitCamera = true)
    }

    private data class PlaceMarkerData(
        val key: String,
        val id: String,
        val name: String,
        val category: String,
        val rating: String,
        val price: String,
        val image: Int,
        val imageUrl: String? = null,
        val latLng: LatLng?,
        val routeStop: TripMapData.Stop? = null,
        val order: Int? = null,
        val locationQuery: String = name
    )

    private fun coordinates(lat: Double?, lng: Double?): LatLng? =
        if (lat != null && lng != null && lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0) LatLng(lat, lng) else null

    private fun refreshData(fitCamera: Boolean) {
        trip = tripId?.let { TripRepository.from(this).resolveTrip(it) }
        val currentTrip = trip
        items = when {
            currentTrip != null -> TripMapData.stops(this, currentTrip, visitedOnly, selectedDay).mapIndexed { index, entry ->
                PlaceMarkerData(
                    key = entry.stop.id,
                    id = entry.spec.id,
                    name = "${index + 1}. ${entry.stop.title}",
                    category = "Ngày ${entry.day + 1} · ${entry.stop.time} · ${if (entry.visited) "Đã tham quan" else "Kế hoạch"}",
                    rating = entry.spec.rating,
                    price = if (entry.stop.cost == 0L) "Miễn phí" else TripDates.money(entry.stop.cost),
                    image = entry.stop.image.takeIf { it != 0 } ?: entry.spec.image.takeIf { it != 0 } ?: TripImages.coverFallback(currentTrip),
                    imageUrl = entry.stop.imageUrl?.takeIf { it.isNotBlank() } ?: currentTrip.coverImageUrl,
                    latLng = coordinates(entry.spec.latitude, entry.spec.longitude),
                    routeStop = entry,
                    order = index + 1,
                    locationQuery = "${entry.stop.title}, ${entry.spec.locationArea}"
                )
            }
            tripId != null -> emptyList()
            singlePlaceId != null -> listOfNotNull(singlePlaceId?.let { DestinationRepository.from(this).getDestination(it) }?.let { spec ->
                PlaceMarkerData(
                    key = spec.id,
                    id = spec.id,
                    name = spec.name,
                    category = spec.category,
                    rating = spec.rating,
                    price = spec.budget,
                    image = spec.image,
                    imageUrl = null,
                    latLng = coordinates(spec.latitude, spec.longitude),
                    locationQuery = "${spec.locationTitle.ifBlank { spec.name }}, ${spec.locationArea}"
                )
            })
            else -> {
                val area = intent.getStringExtra(EXTRA_AREA_ID) ?: "da_nang"
                DestinationRepository.from(this).mapDestinations(area, selectedFilter).map { spec ->
                    PlaceMarkerData(
                        key = spec.id,
                        id = spec.id,
                        name = spec.name,
                        category = spec.highlights,
                        rating = spec.rating,
                        price = spec.budget,
                        image = spec.image,
                        imageUrl = null,
                        latLng = coordinates(spec.latitude, spec.longitude),
                        locationQuery = "${spec.locationTitle.ifBlank { spec.name }}, ${spec.locationArea}"
                    )
                }
            }
        }
        mapEmptyMessage.visibility = if (items.none { it.latLng != null }) View.VISIBLE else View.GONE
        buildFilters()
        renderPlaceStrip()
        val chosen = items.firstOrNull { it.key == selectedKey } ?: items.firstOrNull()
        selected = chosen
        selectedKey = chosen?.key
        if (chosen != null) showPlaceCard(chosen, reveal = false) else showEmptyCard()
        drawMap(fitCamera)
    }

    private fun renderPlaceStrip() {
        placesStripRow.removeAllViews()
        items.forEachIndexed { index, item ->
            if (index > 0) ui.addGap(placesStripRow, 8)
            val pill = ui.row().apply {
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
                TripImages.load(this, item.imageUrl, item.image, 160)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(Color.WHITE, 13)
                clipToOutline = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)))
            ui.addGap(pill, 8)
            val labels = ui.column()
            labels.addView(ui.text(item.name, 12f, true), LinearLayout.LayoutParams(-2, -2))
            item.routeStop?.let { labels.addView(ui.text("Ngày ${it.day + 1} · ${if (it.visited) "Đã tham quan" else "Kế hoạch"}", 10f, color = ProfileUi.MUTED), LinearLayout.LayoutParams(-2, -2)) }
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
        if (reveal) cardOpen = true
        bottomCard.removeAllViews()
        val row = ui.row().apply { gravity = Gravity.TOP }
        row.addView(ImageView(this).apply {
            TripImages.load(this, data.imageUrl, data.image, 220)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(Color.WHITE, 14)
            clipToOutline = true
            contentDescription = data.name
        }, LinearLayout.LayoutParams(ui.dp(66), ui.dp(66)))
        ui.addGap(row, 12)
        val info = ui.column()
        info.addView(ui.text(data.name, 15f, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        ui.addGap(info, 4)
        info.addView(ui.text(data.category, 11.5f, color = ProfileUi.MUTED))
        val rating = data.rating.toDoubleOrNull()?.let { "★ ${data.rating} · " }.orEmpty()
        ui.addGap(info, 4)
        info.addView(ui.text("$rating${data.price}", 12f, true, ProfileUi.TEAL))
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        bottomCard.addView(row)
        ui.addGap(bottomCard, 10)
        val actions = ui.row()
        actions.addView(action(if (data.latLng == null) "Tìm địa điểm" else "Chỉ đường") { directions(data) }, LinearLayout.LayoutParams(0, -2, 1f))
        ui.addGap(actions, 8)
        actions.addView(action("Xem chi tiết", true) {
            val route = data.routeStop
            val currentTrip = trip
            if (route != null && currentTrip != null) startActivity(DestinationDetailActivity.tripIntent(this, currentTrip, route.stop))
            else startActivity(DestinationDetailActivity.intent(this, data.id))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bottomCard.addView(actions)
        if (data.latLng == null) {
            ui.addGap(bottomCard, 8)
            bottomCard.addView(ui.text("Chưa có tọa độ chính xác; địa điểm này chưa được ghim trên bản đồ.", 11f, color = ProfileUi.MUTED))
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
                    if (preview.body.isNotBlank()) bottomCard.addView(ui.text(preview.body, 11.5f, color = ProfileUi.MUTED).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addJournalPhotos(preview)
                } else bottomCard.addView(ui.text("Lưu lại kỷ niệm tại địa điểm này.", 11.5f, color = ProfileUi.MUTED))
                ui.addGap(bottomCard, 8)
                bottomCard.addView(action(when {
                    entries.any { !it.isDraft } -> "Xem nhật ký"
                    entries.isNotEmpty() -> "Tiếp tục viết nhật ký"
                    else -> "Thêm nhật ký cho địa điểm này"
                }, true) { StopJournalActions.open(this, currentTrip, route.stop) }.apply { id = R.id.map_stop_journal_action })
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
                setOnClickListener { JournalImages.show(this@InteractiveMapActivity, ref) }
            }
            photos.addView(image, LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)).apply { topMargin = ui.dp(6); marginEnd = ui.dp(6) })
            JournalImages.load(image, ref, 180)
        }
        bottomCard.addView(photos)
    }

    private fun showEmptyCard() {
        bottomCard.removeAllViews()
        tripRefresher.showStatus(ui, bottomCard) {
            val id = tripId ?: return@showStatus
            tripRefresher.refresh(this, id) { if (!isFinishing && !isDestroyed) refreshData(fitCamera = true) }
        }
        val message = when {
            tripId != null && trip == null -> if (tripRefresher.isLoading || tripRefresher.error != null) "" else "Không tìm thấy chuyến đi."
            visitedOnly -> "Chưa ghi nhận địa điểm tham quan${if (selectedDay >= 0) " trong Ngày ${selectedDay + 1}" else ""}."
            else -> "Không có địa điểm trong lựa chọn này."
        }
        if (message.isNotEmpty()) bottomCard.addView(ui.text(message, 13f, color = ProfileUi.MUTED))
        cardScroll.visibility = View.VISIBLE
    }

    private fun openDayJournals(currentTrip: ManualTrip) {
        val dates = if (selectedDay >= 0) setOf(TripDates.plus(currentTrip.startDate, selectedDay)) else null
        val entries = JournalRepository.from(this).forTrip(currentTrip.id).filter { dates == null || it.experienceDate in dates }
        AppChoiceSheet.show(this, "Nhật ký theo ngày", "Nhật ký chung theo ngày không tự gắn vào một địa điểm.",
            entries.map { entry ->
                val day = TripDates.days(currentTrip.startDate, entry.experienceDate)
                AppChoiceSheet.Choice(entry.title.ifBlank { "Bản nháp" }, "${if (day > 0) "Ngày $day" else "Chưa chọn ngày"} · ${if (entry.isDraft) "Bản nháp" else "Đã viết"}") {
                    if (entry.isDraft) startActivity(com.example.travelmate.ui.journal.JournalEditActivity.intent(this, currentTrip.id, entry.id))
                    else startActivity(TripJournalActivity.intent(this, currentTrip.id, entry.id))
                }
            }, emptyMessage = "Chưa có nhật ký${if (selectedDay >= 0) " cho ngày này" else " trong chuyến đi"}.")
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        map.uiSettings.apply { isZoomControlsEnabled = true; isCompassEnabled = true; isMapToolbarEnabled = false }
        updateMapPadding()
        map.setOnMarkerClickListener { marker ->
            (marker.tag as? PlaceMarkerData)?.let { showPlaceCard(it) }
            false
        }
        map.setOnMapClickListener {
            if (singlePlaceId == null) { cardOpen = false; cardScroll.visibility = View.GONE }
        }
        drawMap(fitCamera = !restoredCamera)
    }

    private fun drawMap(fitCamera: Boolean) {
        val map = googleMap ?: return
        val drawGen = ++mapDrawGeneration
        map.clear()
        markers.clear()
        items.forEach { item ->
            val pos = item.latLng ?: return@forEach
            val color = when {
                item.order == 1 -> 0xFFC04B22.toInt()
                item.routeStop?.visited == true -> 0xFF2B7A3E.toInt()
                else -> ProfileUi.TEAL
            }
            val cacheKey = "${item.image}:$color:${item.order}"
            val icon = pinCache.getOrPut(cacheKey) { MapPinRenderer.createPhotoPin(this, item.image, color, item.order, 48f) }
            val marker = map.addMarker(MarkerOptions().position(pos).title(item.name).snippet(item.category).icon(icon).anchor(.5f, 1f))?.also {
                it.tag = item
                markers[item.key] = it
            }
            val url = item.imageUrl?.takeIf { it.isNotBlank() }
            if (marker != null && url != null) {
                val urlKey = "url:$url:$color:${item.order}"
                val cached = pinCache[urlKey]
                if (cached != null) {
                    marker.setIcon(cached)
                } else {
                    TripImages.fetchBitmapAsync(url, 160) { bitmap ->
                        if (bitmap != null && drawGen == mapDrawGeneration && !isFinishing && !isDestroyed && googleMap === map && markers[item.key] === marker) {
                            val pin = MapPinRenderer.createPhotoPin(this, bitmap, item.image, color, item.order, 48f)
                            pinCache[urlKey] = pin
                            try {
                                marker.setIcon(pin)
                            } catch (_: IllegalArgumentException) {
                            }
                        }
                    }
                }
            }
        }
        if (trip != null) {
            // Tách các đoạn đường theo ngày và ngắt tại nơi thiếu tọa độ thay vì tự vẽ tuyến đường.
            val segments = mutableListOf<MutableList<LatLng>>()
            var previousDay: Int? = null
            items.forEach { item ->
                val day = item.routeStop?.day
                if (item.latLng == null) { previousDay = null; return@forEach }
                if (day != previousDay || segments.isEmpty()) segments.add(mutableListOf())
                segments.last().add(item.latLng)
                previousDay = day
            }
            segments.filter { it.size > 1 }.forEach { points ->
                map.addPolyline(PolylineOptions().addAll(points).width(ui.dp(3).toFloat()).color(ProfileUi.TEAL).startCap(RoundCap()).endCap(RoundCap()))
            }
        }
        if (fitCamera) bottomOverlay.post {
            if (isFinishing || isDestroyed) return@post
            updateMapPadding()
            val points = items.mapNotNull { it.latLng }
            if (points.isEmpty()) return@post
            if (points.distinct().size == 1) map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), if (singlePlaceId != null) 15f else 12.2f))
            else map.moveCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().apply { points.forEach { include(it) } }.build(), ui.dp(45)))
        }
    }

    private fun directions(data: PlaceMarkerData) {
        val position = data.latLng
        if (position == null) {
            // Trải nghiệm không có vị trí cụ thể chỉ dùng để tìm kiếm, không dẫn đường từng chặng tới một điểm tự tạo.
            launchExternal("https://www.google.com/maps/search/?api=1&query=${Uri.encode(data.locationQuery)}")
        } else {
            val destination = "${position.latitude},${position.longitude}"
            launchExternal("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destination)}")
        }
    }

    private fun openExternalMap() {
        val target = selected?.latLng?.let { "${it.latitude},${it.longitude}" }
            ?: selected?.locationQuery ?: trip?.destinationName
            ?: intent.getStringExtra(EXTRA_AREA_ID)?.let { DestinationCatalog.find(it)?.locationArea }
        if (target.isNullOrBlank()) {
            launchExternal("https://www.google.com/maps")
        } else {
            launchExternal("https://www.google.com/maps/search/?api=1&query=${Uri.encode(target)}")
        }
    }

    private fun launchExternal(uri: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
        catch (_: ActivityNotFoundException) { Toast.makeText(this, "Không tìm thấy ứng dụng để mở bản đồ.", Toast.LENGTH_SHORT).show() }
    }
}
