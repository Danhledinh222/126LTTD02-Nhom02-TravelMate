package com.example.travelmate.ui.trip
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.domain.model.TripReview
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.data.local.seed.TripSamples
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        components = TripHistoryUi(this)
        ui = components.ui
        tripId = savedInstanceState?.getString("trip_id") ?: intent.getStringExtra(EXTRA_TRIP_ID).orEmpty()
        selectedDay = savedInstanceState?.getInt("selected_day") ?: -1
        scrollY = savedInstanceState?.getInt("scroll_y") ?: 0
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
    }

    override fun onResume() {
        super.onResume()
        scrollY = scroll?.scrollY ?: scrollY
        refresher.refresh(this, tripId) {
            if (!isFinishing && !isDestroyed) render()
        }
    }

    override fun onDestroy() {
        refresher.invalidate()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("trip_id", tripId)
        outState.putInt("selected_day", selectedDay)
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
        val root = ui.column().apply { setBackgroundColor(ProfileUi.PALE) }
        val trip = TripHistoryData.find(this, tripId)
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
            refresher.refresh(this, tripId) { if (!isFinishing && !isDestroyed) render() }
        }
        if (trip == null) {
            if (!refresher.isLoading && refresher.error == null) {
                body.addView(ui.text("Không tìm thấy chuyến đi đã kết thúc.", 16f, true))
                ui.addGap(body, 16)
                body.addView(components.action("Quay lại", onClick = ::navigateBack))
            }
        } else {
            val review = TripHistoryData.review(this, trip)

            val days = com.example.travelmate.data.repository.TripMapData.dayCount(this, trip)
            body.addView(dayChips(review, days))
            ui.addGap(body, 14)

            val visitedDayStops = com.example.travelmate.data.repository.TripMapData.stops(this, trip, visitedOnly = true, selectedDay = selectedDay)
                .map { it.stop }

            val mapCard = components.card(12).apply { clipToOutline = true }
            val mapView = com.example.travelmate.ui.map.InlineGoogleMapView(this).apply {
                id = R.id.route_google_map
                contentDescription = "Bản đồ ảnh địa điểm đã tham quan"
                isFocusable = true
                showTripRoute(trip, selectedDay, visitedOnly = true)
                setOnClickListener {
                    startActivity(com.example.travelmate.ui.map.InteractiveMapActivity.tripIntent(this@TripRouteMapActivity, trip.id, visitedOnly = true, day = selectedDay))
                }
            }
            mapCard.addView(mapView, LinearLayout.LayoutParams(-1, ui.dp(230)))
            ui.addGap(mapCard, 10)
            mapCard.addView(legend())
            ui.addGap(mapCard, 10)
            val googleMapBtn = ui.text("Mở bản đồ Google Maps tương tác ↗", 13f, true, ProfileUi.TEAL).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(0xFFDEF2EF.toInt(), 12)
                minimumHeight = ui.dp(48)
                isFocusable = true
                setOnClickListener {
                    startActivity(com.example.travelmate.ui.map.InteractiveMapActivity.tripIntent(this@TripRouteMapActivity, trip.id, visitedOnly = true, day = selectedDay))
                }
            }
            mapCard.addView(googleMapBtn)
            body.addView(mapCard)
            ui.addGap(body, 12)
            body.addView(ui.text("Ảnh địa điểm theo từng ngày. Đường nối thể hiện thứ tự ghé thăm, không phải tuyến chỉ đường.", 11.5f, color = ProfileUi.MUTED))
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
                val entries = com.example.travelmate.data.repository.TripMapData.stops(this, trip, visitedOnly = true, selectedDay = selectedDay)
                var lastDay: Int? = null
                entries.forEachIndexed { index, entry ->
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

    private fun dayChips(review: TripReview, days: Int): View = HorizontalScrollView(this).apply {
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

    private fun legend(): View = ui.row().apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        fun dot(color: Int, label: String) = ui.row().apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            addView(View(this@TripRouteMapActivity).apply { background = ui.rounded(color, 6) },
                LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)))
            ui.addGap(this, 6)
            addView(ui.text(label, 11f, color = ProfileUi.MUTED))
        }
        addView(dot(0xFFC04B22.toInt(), "Bắt đầu"))
        ui.addGap(this, 16)
        addView(dot(0xFF2B7A3E.toInt(), "Đã ghé"))
    }

    private fun stopCard(trip: ManualTrip, stop: TripStop, order: Int, visited: Boolean): View =
        components.card(12).apply {
            isFocusable = true
            contentDescription = stop.title
            setOnClickListener {
                startActivity(DestinationDetailActivity.tripIntent(this@TripRouteMapActivity, trip, stop))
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
                TripImages.loadStop(this, stop, TripImages.coverFallback(trip), 200)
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
            mapIcon.contentDescription = "Mở địa điểm ${stop.title} trên bản đồ ngoài"
            mapIcon.setOnClickListener { openExternalMap("${stop.title}, ${trip.destinationName}") }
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
                    com.example.travelmate.ui.trip.StopJournalActions.open(this@TripRouteMapActivity, trip, stop)
                }).apply {
                    id = R.id.route_stop_journal_action
                    minimumHeight = ui.dp(48)
                    contentDescription = "Nhật ký tại ${stop.title}"
                })
            }
        }

    private fun openExternalMap(query: String) {
        val encoded = Uri.encode(query)
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "Không tìm thấy ứng dụng bản đồ", Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        private const val EXTRA_TRIP_ID = "extra_trip_id"
        fun intent(context: Context, tripId: String): Intent =
            Intent(context, TripRouteMapActivity::class.java).putExtra(EXTRA_TRIP_ID, tripId)
    }
}
