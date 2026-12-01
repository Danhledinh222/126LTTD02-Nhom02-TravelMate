package com.example.travelmate.ui.trip
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.map.ROUTE_LEGEND
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.validation.TripLifecycle
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R

/** Tóm tắt lộ trình các điểm đã ghé thăm. Có thể viết nhật ký ở đây mà không thay đổi bản ghi ghé thăm hay chi phí. */
class TripRouteMapActivity : AppCompatActivity() {
    private lateinit var components: TripHistoryUi
    private lateinit var ui: ProfileUi
    private var tripId = ""
    private var selectedDay = -1
    private var scroll: ScrollView? = null
    private var scrollY = 0
    private val refresher = TripScreenRefresh()
    private val trips by lazy { TripRepository.from(this) }
    private var selectedStopId: String? = null

    private fun scopeOk(): Boolean {
        if (isFinishing || isDestroyed) return false
        if (trips.isScopeCurrent()) return true
        window.decorView.visibility = View.INVISIBLE
        finish()
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        components = TripHistoryUi(this)
        ui = components.ui
        tripId = savedInstanceState?.getString("trip_id") ?: intent.getStringExtra(EXTRA_TRIP_ID).orEmpty()
        val scopeState = savedInstanceState ?: intent.extras
        if ((scopeState?.containsKey(EXTRA_SCOPE) == true && scopeState.getString(EXTRA_SCOPE) != trips.storageScopeKey) || !scopeOk()) {
            finish()
            return
        }
        selectedStopId = savedInstanceState?.getString("selected_stop_id")
        selectedDay = savedInstanceState?.getInt("selected_day") ?: -1
        scrollY = savedInstanceState?.getInt("scroll_y") ?: 0
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !scopeOk()) return
        scrollY = scroll?.scrollY ?: scrollY
        refresher.refresh(this, tripId) {
            if (!isFinishing && !isDestroyed) render()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) scopeOk()
    }

    override fun onPause() {
        refresher.invalidate()
        super.onPause()
    }

    override fun onDestroy() {
        refresher.invalidate()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("trip_id", tripId)
        outState.putInt("selected_day", selectedDay)
        outState.putString(EXTRA_SCOPE, trips.storageScopeKey)
        outState.putString("selected_stop_id", selectedStopId)
        outState.putInt("scroll_y", scroll?.scrollY ?: scrollY)
        super.onSaveInstanceState(outState)
    }

    private fun navigateBack() {
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
        finish()
    }

    private fun render() {
        if (!scopeOk()) return
        val root = ui.column().apply { setBackgroundColor(ProfileUi.PALE) }
        val trip = trips.resolveTrip(tripId)?.takeIf { TripLifecycle.isPast(it, TripHistoryData.today()) }
        root.addView(components.topBar("Bản đồ hành trình", subtitle = trip?.name, back = ::navigateBack))
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(28)) }
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        scrollView.addView(body)
        scroll = scrollView
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        refresher.showStatus(ui, body) {
            if (scopeOk()) refresher.refresh(this, tripId) { if (!isFinishing && !isDestroyed) render() }
        }
        if (trip == null) {
            if (!refresher.isLoading && refresher.error == null) {
                body.addView(ui.text("Không tìm thấy chuyến đi đã kết thúc.", 16f, true))
                ui.addGap(body, 16)
                body.addView(components.action("Quay lại", onClick = ::navigateBack))
            }
        } else {
            val days = TripMapData.dayCount(trip)
            if (selectedDay !in 0 until days) selectedDay = -1
            body.addView(dayChips(days))
            ui.addGap(body, 14)

            val visitedDayStops = TripMapData.stops(trips, trip, visitedOnly = true, selectedDay = selectedDay)
            if (visitedDayStops.none { it.stop.id == selectedStopId }) selectedStopId = null
            val mapCard = components.card(12).apply { clipToOutline = true }
            val selection = ui.text("", 12f, color = ProfileUi.MUTED)
            fun updateSelection() {
                if (visitedDayStops.isEmpty()) {
                    selection.visibility = View.GONE
                    return
                }
                selection.visibility = View.VISIBLE
                val index = visitedDayStops.indexOfFirst { it.stop.id == selectedStopId }
                selection.text = if (index < 0) "Chạm một ghim để chọn điểm dừng."
                    else "${index + 1}. ${visitedDayStops[index].stop.title} · Ngày ${visitedDayStops[index].day + 1}"
            }
            updateSelection()
            val mapView = InlineGoogleMapView(this).apply {
                id = R.id.route_google_map
                androidx.core.view.ViewCompat.setAccessibilityPaneTitle(this, "Bản đồ địa điểm đã tham quan")
                showInteractiveTripRoute(trip, selectedDay, selectedStopId = selectedStopId) { stop ->
                    if (scopeOk()) {
                        selectedStopId = stop.id
                        updateSelection()
                    }
                }
            }
            mapCard.addView(mapView, LinearLayout.LayoutParams(-1, ui.dp(230)))
            ui.addGap(mapCard, 10)
            mapCard.addView(selection)
            ui.addGap(mapCard, 10)
            val googleMapBtn = ui.text("Mở bản đồ Google Maps tương tác ↗", 13f, true, ProfileUi.TEAL).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(0xFFDEF2EF.toInt(), 12)
                minimumHeight = ui.dp(48)
                isFocusable = true
                setOnClickListener {
                    if (scopeOk()) startActivity(InteractiveMapActivity.tripIntent(this@TripRouteMapActivity, trip.id,
                        visitedOnly = true, day = selectedDay, focusStopId = selectedStopId))
                }
            }
            mapCard.addView(googleMapBtn)
            body.addView(mapCard)
            ui.addGap(body, 12)
            body.addView(ui.text(ROUTE_LEGEND, 11.5f, color = ProfileUi.MUTED))
            ui.addGap(body, 20)

            val sectionTitle = if (selectedDay in 0 until days) "Địa điểm Ngày ${selectedDay + 1}" else "Tất cả địa điểm"
            body.addView(ui.text(sectionTitle, 17f, true))
            ui.addGap(body, 6)
            val countNotice = if (visitedDayStops.isEmpty()) {
                "Chưa có địa điểm nào được ghi nhận đã tham quan trong danh sách này."
            } else {
                "${visitedDayStops.size} địa điểm đã được ghi nhận tham quan."
            }
            body.addView(ui.text(countNotice, 12f, color = ProfileUi.MUTED))
            ui.addGap(body, 14)

            if (visitedDayStops.isEmpty()) {
                val empty = components.card()
                empty.addView(ui.text("Chưa ghi nhận địa điểm tham quan.", 13f, color = ProfileUi.MUTED))
                body.addView(empty)
            } else {
                var lastDay: Int? = null
                visitedDayStops.forEachIndexed { index, entry ->
                    if (lastDay != entry.day) {
                        body.addView(ui.text("Ngày ${entry.day + 1} · ${TripDates.label(entry.date)}", 14f, true, ProfileUi.TEAL))
                        ui.addGap(body, 10)
                        lastDay = entry.day
                    }
                    body.addView(stopCard(trip, entry.stop, index + 1, visited = true))
                    ui.addGap(body, 10)
                }
            }
        }
        setContentView(root)
        ui.insets(root)
        scrollView.post { scrollView.scrollTo(0, scrollY) }
    }

    private fun dayChips(days: Int): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        val row = ui.row()
        fun chip(label: String, active: Boolean, onClick: () -> Unit) =
            ui.text(label, 12f, true, if (active) Color.WHITE else ProfileUi.INK).apply {
                background = ui.rounded(if (active) ProfileUi.TEAL else Color.WHITE, 12, if (active) null else TripHistoryUi.BORDER)
                setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
                minimumHeight = ui.dp(48)
                gravity = Gravity.CENTER
                isFocusable = true
                setOnClickListener { onClick() }
            }

        row.addView(chip("Tất cả", selectedDay !in 0 until days) {
            selectedDay = -1
            scrollY = scroll?.scrollY ?: 0
            render()
        })
        for (day in 0 until days) {
            ui.addGap(row, 8)
            row.addView(chip("Ngày ${day + 1}", selectedDay == day) {
                selectedDay = day
                scrollY = scroll?.scrollY ?: 0
                render()
            })
        }
        addView(row)
    }

    private fun stopCard(trip: ManualTrip, stop: TripStop, order: Int, visited: Boolean): View =
        components.card(12).apply {
            isFocusable = true
            contentDescription = stop.title
            setOnClickListener {
                if (scopeOk()) startActivity(DestinationDetailActivity.tripIntent(this@TripRouteMapActivity, trip, stop))
            }
            val row = ui.row()
            val numberColor = when {
                order == 1 -> 0xFFC04B22.toInt()
                visited -> 0xFF2B7A3E.toInt()
                else -> ProfileUi.TEAL
            }
            row.addView(ui.text("$order", 12f, true, Color.WHITE).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(numberColor, 12)
            }, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            ui.addGap(row, 10)
            row.addView(ImageView(this@TripRouteMapActivity).apply {
                TripImages.loadStop(this, stop, size = 200)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(TripHistoryUi.MINT, 10)
                clipToOutline = true
            }, LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)))
            ui.addGap(row, 10)
            val info = ui.column()
            info.addView(ui.text(stop.title, 14f, true))
            ui.addGap(info, 3)
            info.addView(ui.text("${stop.time} · ${stop.category}", 11.5f, color = ProfileUi.MUTED))
            ui.addGap(info, 4)
            val statusColor = if (visited) 0xFF2B7A3E.toInt() else ProfileUi.MUTED
            val statusBg = if (visited) 0xFFEAF5EE.toInt() else 0xFFF2F6F5.toInt()
            val statusText = if (visited) "✓ Đã tham quan" else "Kế hoạch (chưa ghé)"
            info.addView(ui.text(statusText, 10.5f, true, statusColor).apply {
                background = ui.rounded(statusBg, 6)
                setPadding(ui.dp(6), ui.dp(2), ui.dp(6), ui.dp(2))
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            })
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            ui.addGap(row, 8)
            val mapIcon = ui.icon(R.drawable.ic_map_pin, 20)
            mapIcon.isFocusable = true
            mapIcon.contentDescription = "Chọn điểm dừng $order: ${stop.title} trên bản đồ hành trình"
            mapIcon.setOnClickListener {
                if (scopeOk()) startActivity(InteractiveMapActivity.tripIntent(this@TripRouteMapActivity, trip.id,
                    visitedOnly = true, day = selectedDay, focusStopId = stop.id))
            }
            mapIcon.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            row.addView(mapIcon, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
            addView(row)
            if (visited) {
                val entries = com.example.travelmate.ui.trip.StopJournalActions.entries(this@TripRouteMapActivity, trip, stop)
                val preview = entries.firstOrNull { !it.isDraft } ?: entries.firstOrNull()
                ui.addGap(this, 10)
                if (preview != null) {
                    addView(ui.text(preview.title.ifBlank { "Bản nháp nhật ký" }, 13f, true).apply { maxLines = 2 })
                    if (preview.body.isNotBlank()) addView(ui.text(preview.body, 11.5f, color = ProfileUi.MUTED).apply {
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                }
                addView(components.action(when {
                    entries.any { !it.isDraft } -> "Xem nhật ký"
                    entries.isNotEmpty() -> "Tiếp tục viết nhật ký"
                    else -> "Thêm nhật ký cho địa điểm này"
                }, onClick = {
                    if (scopeOk()) StopJournalActions.open(this@TripRouteMapActivity, trip, stop)
                }).apply {
                    id = R.id.route_stop_journal_action
                    minimumHeight = ui.dp(48)
                    contentDescription = "Nhật ký tại ${stop.title}"
                })
            }
        }

    companion object {
        private const val EXTRA_TRIP_ID = "extra_trip_id"
        private const val EXTRA_SCOPE = "route_scope"
        fun intent(context: Context, tripId: String): Intent =
            Intent(context, TripRouteMapActivity::class.java).putExtra(EXTRA_TRIP_ID, tripId)
                .putExtra(EXTRA_SCOPE, TripRepository.from(context).storageScopeKey)
    }
}
