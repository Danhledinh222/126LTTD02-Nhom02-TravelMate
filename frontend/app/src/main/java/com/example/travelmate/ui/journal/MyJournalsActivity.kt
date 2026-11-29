package com.example.travelmate.ui.journal

import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.domain.model.*
import com.example.travelmate.ui.trip.*

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.data.repository.TripData
import com.example.travelmate.data.local.seed.TripSamples
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Tập hợp các bản ghi nhật ký thực, nhóm theo định danh chuyến đi ban đầu. */
class MyJournalsActivity : AppCompatActivity() {
    private lateinit var components: JournalUi
    private lateinit var ui: ProfileUi
    private lateinit var journalRepository: JournalRepository
    private var filter = FILTER_ALL
    private var scroll: ScrollView? = null
    private var scrollY = 0
    private var activeSheet: BottomSheetDialog? = null
    private val tripRefresher = TripScreenRefresh()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        components = JournalUi(this)
        ui = components.ui
        journalRepository = JournalRepository.from(this)
        filter = savedInstanceState?.getString(KEY_FILTER)?.takeIf { it in FILTERS } ?: FILTER_ALL
        scrollY = savedInstanceState?.getInt(KEY_SCROLL) ?: 0
    }

    override fun onResume() {
        super.onResume()
        scrollY = scroll?.scrollY ?: scrollY
        tripRefresher.refresh(this) {
            if (!isFinishing && !isDestroyed) render()
        }
    }

    override fun onPause() {
        scrollY = scroll?.scrollY ?: scrollY
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_FILTER, filter)
        outState.putInt(KEY_SCROLL, scroll?.scrollY ?: scrollY)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        tripRefresher.invalidate()
        activeSheet?.dismiss()
        super.onDestroy()
    }

    private fun render() {
        val trips = TripData.all(this).distinctBy { it.id }
        val tripIds = trips.map { it.id }.toSet()
        val entries = journalRepository.all().filter { it.tripId in tripIds }.distinctBy { it.tripId to it.id }
        val byTrip = entries.groupBy { it.tripId }
        val collection = trips.filter { !byTrip[it.id].isNullOrEmpty() }
        val shown = collection.filter { trip ->
            val pages = byTrip[trip.id].orEmpty()
            when (filter) {
                FILTER_WRITTEN -> pages.any { !it.isDraft }
                FILTER_DRAFTS -> pages.any { it.isDraft }
                else -> true
            }
        }

        val root = ui.column().apply {
            id = R.id.journal_browse_collection_root
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        root.addView(components.topBar("Nhật ký của tôi") { finish() })
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(28)) }
        val scrollView = ScrollView(this).apply {
            id = R.id.journal_browse_scroll
            isSaveEnabled = false
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        scroll = scrollView
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        body.addView(ui.text("Mỗi chuyến đi là một câu chuyện đáng nhớ", 23f, true).apply {
            id = R.id.journal_browse_intro
            setLineSpacing(ui.dp(5).toFloat(), 1f)
        })
        ui.addGap(body, 8)
        body.addView(ui.text("Giữ lại những cảm xúc và khoảnh khắc trên hành trình của bạn.", 13f, color = ProfileUi.MUTED))
        ui.addGap(body, 22)
        body.addView(stats(collection.size, entries.count { !it.isDraft }, entries.count { it.isDraft }))
        ui.addGap(body, 22)
        body.addView(filterRow())
        ui.addGap(body, 18)

        val list = ui.column().apply { id = R.id.journal_browse_trip_list }
        tripRefresher.showStatus(ui, list) {
            tripRefresher.refresh(this) { if (!isFinishing && !isDestroyed) render() }
        }
        if (shown.isEmpty()) {
            list.addView(emptyCollection(collection.isEmpty()))
        } else {
            shown.forEach { trip ->
                list.addView(tripCard(trip, byTrip[trip.id].orEmpty()))
                ui.addGap(list, 14)
            }
            list.addView(components.action("Viết cho chuyến đi khác", primary = false, icon = R.drawable.ic_journal_pencil) {
                showTripPicker()
            }.apply { id = R.id.journal_browse_choose_trip })
        }
        body.addView(list)
        setContentView(root)
        ui.insets(root)
        val restoreY = scrollY
        scrollView.post { if (scroll === scrollView) scrollView.scrollTo(0, restoreY) }
    }

    private fun stats(trips: Int, posts: Int, drafts: Int): View = ui.column().apply {
        id = R.id.journal_browse_stats
        background = ui.rounded(JournalUi.MINT, 22)
        setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20))
        addView(ui.row().apply {
            addView(ui.icon(R.drawable.ic_journal_pencil, 20))
            ui.addGap(this, 9)
            addView(ui.text("Hành trình ký ức", 17f, true, ProfileUi.TEAL))
        })
        ui.addGap(this, 20)
        addView(ui.row().apply {
            listOf(
                Triple(trips, "Chuyến đi", R.id.journal_browse_stat_trips),
                Triple(posts, "Bài đã viết", R.id.journal_browse_stat_posts),
                Triple(drafts, "Bản nháp", R.id.journal_browse_stat_drafts)
            ).forEachIndexed { index, (count, label, viewId) ->
                if (index > 0) addView(View(this@MyJournalsActivity).apply { setBackgroundColor(0xFFCAE2D8.toInt()) },
                    LinearLayout.LayoutParams(ui.dp(1), ui.dp(36)))
                addView(ui.column().apply {
                    addView(ui.text(count.toString(), 27f, true, ProfileUi.TEAL).apply {
                        id = viewId
                        gravity = Gravity.CENTER
                        contentDescription = "$count $label"
                    })
                    ui.addGap(this, 5)
                    addView(ui.text(label, 11.5f, color = ProfileUi.MUTED).apply { gravity = Gravity.CENTER })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        })
    }

    private fun filterRow(): View = ui.row().apply {
        background = ui.rounded(0xFFEAF2EE.toInt(), 14)
        setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
        listOf(
            Triple(FILTER_ALL, "Tất cả", R.id.journal_browse_filter_all),
            Triple(FILTER_WRITTEN, "Đã viết", R.id.journal_browse_filter_written),
            Triple(FILTER_DRAFTS, "Bản nháp", R.id.journal_browse_filter_drafts)
        ).forEach { (key, label, viewId) ->
            addView(ui.text(label, 13f, filter == key, if (filter == key) ProfileUi.TEAL else ProfileUi.MUTED).apply {
                id = viewId
                tag = "journal_filter:$key"
                isSelected = filter == key
                gravity = Gravity.CENTER
                minHeight = ui.dp(48)
                if (filter == key) background = ui.rounded(android.graphics.Color.WHITE, 11)
                isFocusable = true
                setOnClickListener {
                    if (filter != key) {
                        filter = key
                        scrollY = 0
                        render()
                    }
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun tripCard(trip: ManualTrip, entries: List<JournalEntry>): View {
        val posts = entries.count { !it.isDraft }
        val drafts = entries.count { it.isDraft }
        val actionLabel = if (filter == FILTER_DRAFTS) "Tiếp tục viết" else "Xem nhật ký"
        val open = { if (filter == FILTER_DRAFTS) openDrafts(trip) else openTrip(trip.id) }
        return components.card(16).apply {
            id = R.id.journal_browse_trip_card
            tag = "journal_trip:${trip.id}"
            isFocusable = true
            contentDescription = "${trip.name}, ${JournalUi.tripDates(trip)}, $posts bài đã viết, $drafts bản nháp. $actionLabel"
            setOnClickListener { open() }
            addView(ui.row().apply {
                gravity = Gravity.TOP
                addView(ImageView(this@MyJournalsActivity).apply {
                    TripImages.loadCover(this, trip, 240)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = ui.rounded(JournalUi.MINT, 14)
                    clipToOutline = true
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(ui.dp(90), ui.dp(100)))
                ui.addGap(this, 14)
                addView(ui.column().apply {
                    addView(ui.text(trip.name, 16f, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                    ui.addGap(this, 7)
                    addView(ui.text(JournalUi.tripDates(trip), 11f, color = ProfileUi.MUTED))
                    ui.addGap(this, 7)
                    val summary = if (trip.stops.isEmpty()) "Chưa có điểm dừng trong lịch trình" else {
                        "${trip.stops.size} điểm dừng · ${trip.stops.take(2).joinToString(" · ") { it.title }}"
                    }
                    addView(ui.text(summary, 11.5f, color = ProfileUi.MUTED).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            ui.addGap(this, 14)
            addView(ui.row().apply {
                addView(ui.text("$posts bài đã viết", 12f, true, ProfileUi.TEAL), LinearLayout.LayoutParams(0, -2, 1f))
                if (drafts > 0) addView(components.pill("$drafts bản nháp", draft = true))
            })
            ui.addGap(this, 12)
            addView(ui.text("$actionLabel  →", 13f, true, ProfileUi.TEAL).apply {
                id = R.id.journal_browse_trip_card_action
                tag = "journal_trip_action:${trip.id}"
                gravity = Gravity.CENTER
                minHeight = ui.dp(46)
                background = ui.rounded(JournalUi.PAGE, 12)
                isFocusable = true
                setOnClickListener { open() }
            })
        }
    }

    private fun emptyCollection(noEntries: Boolean): View = components.card(24).apply {
        id = R.id.journal_browse_empty
        addView(ui.icon(R.drawable.ic_journal_pencil, 36).apply {
            layoutParams = LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)).apply { gravity = Gravity.CENTER_HORIZONTAL }
            background = ui.rounded(JournalUi.MINT, 18)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
        })
        ui.addGap(this, 16)
        val heading = when {
            noEntries -> "Ký ức đang chờ bạn viết"
            filter == FILTER_DRAFTS -> "Bạn chưa có bản nháp nào"
            else -> "Chưa có trang nhật ký đã viết"
        }
        addView(ui.text(heading, 17f, true).apply { gravity = Gravity.CENTER })
        ui.addGap(this, 8)
        val hint = when {
            noEntries -> "Chọn một chuyến đi và viết trang nhật ký đầu tiên. Mọi câu chuyện ở đây đều do bạn lưu lại."
            filter == FILTER_DRAFTS -> "Những trang đang viết sẽ xuất hiện ở đây khi bạn lưu bản nháp."
            else -> "Hoàn thành một bản nháp hoặc bắt đầu câu chuyện cho một chuyến đi của bạn."
        }
        addView(ui.text(hint, 13f, color = ProfileUi.MUTED).apply { gravity = Gravity.CENTER })
        ui.addGap(this, 20)
        addView(components.action("Chọn chuyến đi", icon = R.drawable.ic_journal_pencil) { showTripPicker() }.apply {
            id = R.id.journal_browse_choose_trip
        })
    }

    private fun openDrafts(trip: ManualTrip) {
        // Đọc lại để không giữ tham chiếu bản nháp cũ sau khi quay về từ trình chỉnh sửa hoặc làm mới bộ lọc.
        val drafts = journalRepository.forTrip(trip.id).filter { it.isDraft }
        when (drafts.size) {
            0 -> {
                scrollY = scroll?.scrollY ?: scrollY
                render()
            }
            1 -> openDraft(trip.id, drafts.single().id)
            else -> {
                if (activeSheet?.isShowing == true) return
                activeSheet = components.sheet("Tiếp tục viết", "Chọn bản nháp trong ${trip.name}.") { choices, dialog ->
                    drafts.forEach { entry ->
                        choices.addView(components.card(16).apply {
                            id = R.id.journal_browse_draft_choice
                            tag = "journal_draft:${entry.id}"
                            addView(components.pill("Bản nháp", draft = true))
                            ui.addGap(this, 8)
                            addView(ui.text(JournalUi.entryTitle(entry), 15f, true))
                            ui.addGap(this, 6)
                            addView(ui.text(JournalUi.entryDate(entry), 12f, color = ProfileUi.MUTED))
                            isFocusable = true
                            contentDescription = "Tiếp tục viết ${JournalUi.entryTitle(entry)}, ${JournalUi.entryDate(entry)}"
                            setOnClickListener {
                                dialog.dismiss()
                                openDraft(trip.id, entry.id)
                            }
                        })
                        ui.addGap(choices, 10)
                    }
                }
            }
        }
    }

    private fun showTripPicker() {
        if (activeSheet?.isShowing == true) return
        val trips = TripData.all(this).distinctBy { it.id }
        activeSheet = components.sheet("Chọn chuyến đi", "Bạn muốn lưu lại ký ức của hành trình nào?") { choices, dialog ->
            if (trips.isEmpty()) {
                choices.addView(ui.text("Bạn chưa có chuyến đi nào. Hãy tạo chuyến đi trong mục Chuyến đi rồi quay lại viết nhật ký.", 14f, color = ProfileUi.MUTED))
            }
            trips.forEach { trip ->
                choices.addView(components.card(14).apply {
                    id = R.id.journal_browse_trip_choice
                    tag = "journal_trip_choice:${trip.id}"
                    addView(ui.row().apply {
                        addView(ImageView(this@MyJournalsActivity).apply {
                            TripImages.loadCover(this, trip, 200)
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            background = ui.rounded(JournalUi.MINT, 12)
                            clipToOutline = true
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        }, LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)))
                        ui.addGap(this, 12)
                        addView(ui.column().apply {
                            addView(ui.text(trip.name, 14f, true))
                            ui.addGap(this, 6)
                            addView(ui.text(JournalUi.tripDates(trip), 11.5f, color = ProfileUi.MUTED))
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                    })
                    isFocusable = true
                    contentDescription = "${trip.name}, ${JournalUi.tripDates(trip)}, mở nhật ký hành trình"
                    setOnClickListener {
                        dialog.dismiss()
                        openTrip(trip.id)
                    }
                })
                ui.addGap(choices, 10)
            }
        }
    }

    private fun openDraft(tripId: String, entryId: String) {
        startActivity(JournalEditActivity.intent(this, tripId, entryId, returnToTrip = true))
    }

    private fun openTrip(tripId: String) {
        startActivity(TripJournalActivity.intent(this, tripId))
    }

    companion object {
        private const val FILTER_ALL = "all"
        private const val FILTER_WRITTEN = "written"
        private const val FILTER_DRAFTS = "drafts"
        private val FILTERS = setOf(FILTER_ALL, FILTER_WRITTEN, FILTER_DRAFTS)
        private const val KEY_FILTER = "journal_collection_filter"
        private const val KEY_SCROLL = "journal_collection_scroll"

        fun intent(context: Context): Intent = Intent(context, MyJournalsActivity::class.java)
    }
}
