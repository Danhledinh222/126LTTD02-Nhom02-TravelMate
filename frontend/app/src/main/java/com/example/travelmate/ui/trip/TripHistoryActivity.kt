package com.example.travelmate.ui.trip
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.validation.TripLifecycle
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.OnBackPressedCallback
import com.example.travelmate.ui.common.SignedInActivity
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R

/** Danh sách chỉ đọc của mọi chuyến đi đã kết thúc, mới nhất trước. */
class TripHistoryActivity : SignedInActivity() {
    private lateinit var components: TripHistoryUi
    private lateinit var ui: ProfileUi
    private var scroll: ScrollView? = null
    private var scrollY = 0
    private val refresher = TripScreenRefresh()
    private val savedOnly: Boolean get() = intent.getBooleanExtra(EXTRA_SAVED_ONLY, false)

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        components = TripHistoryUi(this)
        ui = components.ui
        scrollY = savedInstanceState?.getInt("scroll_y") ?: 0
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
    }

    override fun onSignedInResume() {
        scrollY = scroll?.scrollY ?: scrollY
        refresher.refresh(this) {
            if (!isFinishing && !isDestroyed) render()
        }
    }

    override fun onDestroy() {
        refresher.invalidate()
        super.onDestroy()
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putInt("scroll_y", scroll?.scrollY ?: scrollY)
    }

    private fun navigateBack() {
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
        finish()
    }

    private fun render() {
        val root = ui.column().apply { setBackgroundColor(ProfileUi.PALE) }
        root.addView(components.topBar("Lịch sử chuyến đi", back = ::navigateBack))
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(28)) }
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        scrollView.addView(body)
        scroll = scrollView
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        val trips = if (savedOnly) {
            val today = TripHistoryData.today()
            TripRepository.from(this).allTrips().filter { TripLifecycle.isPast(it, today) }
        } else {
            TripHistoryData.list(this)
        }
        refresher.showStatus(ui, body) {
            refresher.refresh(this) { if (!isFinishing && !isDestroyed) render() }
        }
        if (trips.isNotEmpty() || refresher.isReady) {
            body.addView(ui.text("${trips.size} chuyến đi đã kết thúc", 15f, true))
            ui.addGap(body, 3)
            body.addView(ui.text("Hành trình của bạn · Mới nhất trước", 12f, color = ProfileUi.MUTED))
            ui.addGap(body, 14)
        }

        if (trips.isEmpty() && refresher.isReady) {
            val empty = components.card(20).apply { gravity = Gravity.CENTER_HORIZONTAL }
            empty.addView(ui.iconBadge(R.drawable.ic_trip, 52, 24), LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)))
            ui.addGap(empty, 12)
            empty.addView(ui.text("Chưa có chuyến đi nào đã kết thúc.", 15f, true).apply { gravity = Gravity.CENTER })
            ui.addGap(empty, 6)
            empty.addView(ui.text("Khi chuyến đi kết thúc theo lịch hoặc bạn chọn kết thúc sớm, tổng kết chuyến đi sẽ xuất hiện tại đây.", 12.5f, color = ProfileUi.MUTED).apply { gravity = Gravity.CENTER })
            body.addView(empty)
        } else {
            trips.forEach { trip ->
                body.addView(tripCard(trip))
                ui.addGap(body, 14)
            }
        }

        setContentView(root)
        ui.insets(root)
        scrollView.post { scrollView.scrollTo(0, scrollY) }
    }

    private fun tripCard(trip: ManualTrip): View {
        val review = TripHistoryData.review(this, trip)
        val card = components.card(0).apply {
            clipToOutline = true
            isFocusable = true
            contentDescription = "${trip.name}, xem tổng kết"
            setOnClickListener { openSummary(trip) }
        }

        val hero = FrameLayout(this).apply {
            addView(ImageView(this@TripHistoryActivity).apply {
                TripImages.loadCover(this, trip, 600)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(-1, ui.dp(150)))
            addView(View(this@TripHistoryActivity).apply {
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x550D2F35, 0x000D2F35)
                )
            }, FrameLayout.LayoutParams(-1, ui.dp(64), Gravity.TOP))
            addView(components.pill(TripHistoryData.status(trip), fill = Color.WHITE),
                FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
                    setMargins(0, ui.dp(12), ui.dp(12), 0)
                })
        }
        card.addView(hero, LinearLayout.LayoutParams(-1, ui.dp(150)))

        val info = ui.column().apply { setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(16)) }
        info.addView(ui.text(trip.name, 17f, true))
        ui.addGap(info, 8)

        val dateRow = ui.row()
        dateRow.addView(ui.icon(R.drawable.ic_calendar, 15, ProfileUi.MUTED))
        ui.addGap(dateRow, 6)
        dateRow.addView(ui.text("${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)}", 12f, color = ProfileUi.MUTED),
            LinearLayout.LayoutParams(0, -2, 1f))
        val days = TripDates.days(trip.startDate, trip.endDate)
        dateRow.addView(components.pill("$days ngày"))
        info.addView(dateRow)
        ui.addGap(info, 10)

        val stopsBox = ui.row().apply {
            background = ui.rounded(0xFFF4F8F7.toInt(), 10)
            setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
        }
        stopsBox.addView(ui.icon(R.drawable.ic_map_pin, 14, ProfileUi.MUTED))
        ui.addGap(stopsBox, 8)
        val stopsText = if (review.visitedStops.isEmpty()) {
            "Số địa điểm: Chưa ghi nhận"
        } else {
            "Số địa điểm: ${review.visitedStops.size} địa điểm đã tham quan"
        }
        stopsBox.addView(ui.text(stopsText, 12f, color = ProfileUi.INK))
        info.addView(stopsBox)
        ui.addGap(info, 12)

        info.addView(components.action("Xem tổng kết") { openSummary(trip) })
        ui.addGap(info, 8)

        val journalLabel = if (review.hasJournal) "Xem nhật ký hành trình →" else "Viết nhật ký hành trình →"
        val journalBtn = ui.text(journalLabel, 13f, true, ProfileUi.TEAL).apply {
            background = ui.rounded(TripHistoryUi.MINT, 12)
            gravity = Gravity.CENTER
            isFocusable = true
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            setOnClickListener {
                startActivity(com.example.travelmate.ui.journal.TripJournalActivity.intent(this@TripHistoryActivity, trip.id))
            }
        }
        info.addView(journalBtn)

        card.addView(info)
        return card
    }

    private fun openSummary(trip: ManualTrip) {
        startActivity(TripSummaryActivity.intent(this, trip.id))
    }

    companion object {
        private const val EXTRA_SAVED_ONLY = "saved_only"

        fun intent(context: Context, savedOnly: Boolean = false): Intent =
            Intent(context, TripHistoryActivity::class.java).putExtra(EXTRA_SAVED_ONLY, savedOnly)
    }
}
