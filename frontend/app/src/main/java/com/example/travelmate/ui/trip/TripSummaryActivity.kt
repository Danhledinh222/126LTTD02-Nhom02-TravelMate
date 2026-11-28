package com.example.travelmate.ui.trip
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.domain.model.TripReview
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.data.local.seed.TripSamples
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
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

/** Bản tổng kết chỉ đọc của MỘT chuyến đi đã kết thúc; dữ liệu dự kiến và thực tế được tách riêng có chủ đích. */
class TripSummaryActivity : AppCompatActivity() {
    private lateinit var components: TripHistoryUi
    private lateinit var ui: ProfileUi
    private var tripId = ""
    private var scroll: ScrollView? = null
    private var scrollY = 0
    private val refresher = TripScreenRefresh()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        components = TripHistoryUi(this)
        ui = components.ui
        tripId = savedInstanceState?.getString("trip_id") ?: intent.getStringExtra(EXTRA_TRIP_ID).orEmpty()
        scrollY = savedInstanceState?.getInt("scroll_y") ?: 0
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
    }

    override fun onResume() {
        super.onResume()
        scrollY = scroll?.scrollY ?: scrollY
        refreshTrip()
    }

    private fun refreshTrip() {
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
        root.addView(components.topBar("Tổng kết chuyến đi", back = ::navigateBack))
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(28)) }
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        scrollView.addView(body)
        scroll = scrollView
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))
        val trip = TripHistoryData.find(this, tripId)
        refresher.showStatus(ui, body) { refreshTrip() }
        if (trip == null) {
            if (!refresher.isLoading && refresher.error == null) {
                body.addView(ui.text("Không tìm thấy chuyến đi đã kết thúc.", 16f, true))
                ui.addGap(body, 10)
                body.addView(ui.text("Chuyến có thể đã bị xóa hoặc chưa kết thúc. Hãy quay lại danh sách để kiểm tra.", 13f, color = ProfileUi.MUTED))
                ui.addGap(body, 20)
                body.addView(components.action("Quay lại", onClick = ::navigateBack))
            }
        } else {
            val review = TripHistoryData.review(this, trip)
            body.addView(hero(trip))
            ui.addGap(body, 16)

            section(body, "Nhìn lại hành trình")
            val overview = components.card()
            components.fact(overview, "Điểm đến", trip.destinationName)
            components.divider(overview)
            components.fact(overview, "Thời gian dự kiến", "${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)}")
            components.divider(overview)
            components.fact(overview, "Kết thúc thực tế", review.actualEnd?.let(TripDates::label) ?: "Chưa ghi nhận", review.actualEnd == null)
            components.divider(overview)
            val visitedLabel = if (review.visitedStops.isNotEmpty()) "${review.visitedStops.size} địa điểm đã tham quan" else "Chưa ghi nhận"
            components.fact(overview, "Số địa điểm đã tham quan", visitedLabel, review.visitedStops.isEmpty())
            body.addView(overview)
            ui.addGap(body, 12)
            body.addView(metrics(trip, review))
            ui.addGap(body, 22)

            section(body, "Ngân sách & chi tiêu")
            body.addView(budget(trip, review))
            ui.addGap(body, 22)

            section(body, "Bản đồ hành trình")
            body.addView(mapCard(trip, review))
            ui.addGap(body, 22)

            section(body, "Lịch trình đã lên kế hoạch")
            body.addView(plannedItinerary(trip, review))
            ui.addGap(body, 22)

            body.addView(components.action("Tạo chuyến tương tự") {
                startActivity(ManualTripActivity.intentForDraft(this, TripHistoryData.similarDraft(trip)))
            })
            ui.addGap(body, 10)
            body.addView(components.action("Chia sẻ", primary = false) { share(trip, review) })
            ui.addGap(body, 10)
            val hasJournal = review.hasJournal
            body.addView(components.action(if (hasJournal) "Xem nhật ký" else "Viết nhật ký", primary = false) {
                if (hasJournal) {
                    startActivity(com.example.travelmate.ui.journal.TripJournalActivity.intent(this, trip.id))
                } else {
                    startActivity(com.example.travelmate.ui.journal.JournalEditActivity.intent(this, trip.id, returnToTrip = true))
                }
            })
            ui.addGap(body, 8)
            body.addView(ui.text("Lưu giữ cảm xúc và hình ảnh cho từng điểm dừng.", 11f, color = ProfileUi.MUTED))
        }
        setContentView(root)
        ui.insets(root)
        scrollView.post { scrollView.scrollTo(0, scrollY) }
    }

    private fun section(parent: LinearLayout, label: String) {
        parent.addView(ui.text(label, 17f, true))
        ui.addGap(parent, 12)
    }

    private fun hero(trip: ManualTrip): View = FrameLayout(this).apply {
        background = ui.rounded(ProfileUi.TEAL, 20)
        clipToOutline = true
        addView(ImageView(this@TripSummaryActivity).apply {
            TripImages.loadCover(this, trip, 900)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, FrameLayout.LayoutParams(-1, -1))
        addView(View(this@TripSummaryActivity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x220D2F35, 0xE60D2F35.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))
        addView(components.pill(TripHistoryData.status(trip), fill = Color.WHITE),
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
                setMargins(ui.dp(16), ui.dp(16), ui.dp(16), 0)
            })
        addView(ui.column().apply {
            setPadding(ui.dp(18), ui.dp(68), ui.dp(18), ui.dp(20))
            addView(ui.text("NHỮNG CHUYẾN ĐI ĐÁNG NHỚ", 10.5f, true, 0xFFCAEAE4.toInt()))
            ui.addGap(this, 6)
            addView(ui.text(trip.name, 24f, true, Color.WHITE))
            ui.addGap(this, 6)
            addView(ui.text(trip.destinationName, 13f, color = Color.WHITE))
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        minimumHeight = ui.dp(210)
    }

    private fun metrics(trip: ManualTrip, review: TripReview): View = ui.row().apply {
        val actualDays = review.actualEnd?.let { TripDates.days(trip.startDate, it) }
        val days = actualDays ?: TripDates.days(trip.startDate, trip.endDate)
        listOf(
            Triple(R.drawable.ic_calendar, "$days ngày", if (actualDays != null) "Thời lượng thực tế" else "Thời lượng dự kiến"),
            Triple(R.drawable.ic_person, "${trip.people} người", "Đồng hành"),
            Triple(R.drawable.ic_map_pin, if (review.visitedStops.isEmpty()) "Chưa ghi nhận" else "${review.visitedStops.size} địa điểm", "Đã tham quan")
        ).forEachIndexed { index, (icon, value, label) ->
            addView(components.card(10).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ui.icon(icon, 20))
                ui.addGap(this, 8)
                addView(ui.text(value, 13f, true).apply {
                    gravity = Gravity.CENTER
                    minLines = 2
                })
                ui.addGap(this, 3)
                addView(ui.text(label, 10.5f, color = ProfileUi.MUTED).apply {
                    gravity = Gravity.CENTER
                    minLines = 2
                })
            }, LinearLayout.LayoutParams(0, -1, 1f).apply { if (index < 2) marginEnd = ui.dp(8) })
        }
    }

    private fun budget(trip: ManualTrip, review: TripReview): View = components.card().apply {
        components.fact(this, "Ngân sách dự kiến", TripDates.money(trip.budget))
        components.divider(this)
        components.fact(this, "Chi tiêu thực tế", review.actualTotal?.let(TripDates::money) ?: "Chưa ghi nhận", review.actualTotal == null)
        if (review.expenses.isEmpty()) {
            ui.addGap(this, 8)
            addView(ui.text("Chưa có khoản chi được ghi lại. Chi phí của lịch trình không được tính là chi tiêu thực tế.", 12f, color = ProfileUi.MUTED))
        } else {
            ui.addGap(this, 12)
            addView(ui.text("CÁC KHOẢN ĐÃ GHI NHẬN", 10.5f, true, ProfileUi.TEAL))
            review.expenses.forEach { item ->
                ui.addGap(this, 8)
                components.fact(this, "${item.title}\n${item.date}", TripDates.money(item.amount))
            }
        }
    }

    private fun mapCard(trip: ManualTrip, review: TripReview): View = components.card().apply {
        addView(ui.row().apply {
            addView(ui.icon(R.drawable.explore_ic_route, 28))
            ui.addGap(this, 12)
            addView(ui.column().apply {
                addView(ui.text("Dấu chân trên hành trình", 15f, true))
                ui.addGap(this, 4)
                addView(ui.text(if (review.visitedStops.isEmpty()) "Địa điểm đã tham quan: Chưa ghi nhận" else "${review.visitedStops.size} địa điểm đã ghi nhận · Xem theo ngày", 12f, color = ProfileUi.MUTED))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        ui.addGap(this, 14)
        addView(ui.text("Sơ đồ lộ trình di chuyển giữa các điểm dừng.", 11.5f, color = ProfileUi.MUTED))
        ui.addGap(this, 14)
        addView(components.action("Xem bản đồ") {
            startActivity(TripRouteMapActivity.intent(this@TripSummaryActivity, trip.id))
        })
    }

    private fun plannedItinerary(trip: ManualTrip, review: TripReview): View = components.card().apply {
        addView(ui.text("${trip.stops.size} hoạt động dự kiến · Không đồng nghĩa đã tham quan", 12f, color = ProfileUi.MUTED))
        trip.stops.sortedWith(compareBy<TripStop> { it.day }.thenBy { it.time }).groupBy { it.day }.forEach { (day, stops) ->
            ui.addGap(this, 16)
            addView(ui.text("Ngày ${day + 1} · ${TripDates.label(TripDates.plus(trip.startDate, day))}", 13f, true, ProfileUi.TEAL))
            stops.forEach { stop ->
                ui.addGap(this, 12)
                val stopAction = {
                    startActivity(DestinationDetailActivity.tripIntent(this@TripSummaryActivity, trip, stop))
                }
                addView(ui.row().apply {
                    isFocusable = true
                    contentDescription = stop.title
                    setOnClickListener { stopAction() }
                    addView(ImageView(this@TripSummaryActivity).apply {
                        TripImages.loadStop(this, stop, TripImages.coverFallback(trip), 180)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = ui.rounded(TripHistoryUi.MINT, 10)
                        clipToOutline = true
                        isFocusable = true
                        contentDescription = stop.title
                        setOnClickListener { stopAction() }
                    }, LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)))
                    ui.addGap(this, 10)
                    addView(ui.column().apply {
                        isFocusable = true
                        setOnClickListener { stopAction() }
                        addView(ui.text(stop.title, 13f, true).apply {
                            isFocusable = true
                            contentDescription = "Xem chi tiết ${stop.title}"
                            setOnClickListener { stopAction() }
                        })
                        ui.addGap(this, 4)
                        val status = if (review.visitedStops.any { it.id == stop.id }) "Đã tham quan" else "Chưa ghi nhận tham quan"
                        addView(ui.text("${stop.time} dự kiến · $status", 11f, color = ProfileUi.MUTED))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                })
            }
        }
    }

    private fun share(trip: ManualTrip, review: TripReview) {
        val visited = review.visitedStops.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.title } ?: "Chưa ghi nhận"
        val text = buildString {
            append("Tổng kết chuyến đi: ${trip.name}\nĐiểm đến: ${trip.destinationName}\n")
            append("Trạng thái: ${TripHistoryData.status(trip)}\n")
            append("Thời gian dự kiến: ${TripDates.label(trip.startDate)} – ${TripDates.label(trip.endDate)}\n")
            append("Kết thúc thực tế: ${review.actualEnd?.let(TripDates::label) ?: "Chưa ghi nhận"}\n")
            append("Đã tham quan: $visited\nNgân sách dự kiến: ${TripDates.money(trip.budget)}\n")
            append("Chi tiêu thực tế: ${review.actualTotal?.let(TripDates::money) ?: "Chưa ghi nhận"}\nLưu giữ cùng TravelMate!")
        }
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }, "Chia sẻ tổng kết chuyến đi"))
        } catch (_: Exception) {
            Toast.makeText(this, "Không tìm thấy ứng dụng phù hợp để chia sẻ.", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val EXTRA_TRIP_ID = "extra_trip_id"
        fun intent(context: Context, tripId: String): Intent =
            Intent(context, TripSummaryActivity::class.java).putExtra(EXTRA_TRIP_ID, tripId)
    }
}
