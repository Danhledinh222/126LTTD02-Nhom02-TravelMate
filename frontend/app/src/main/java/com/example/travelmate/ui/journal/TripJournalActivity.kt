package com.example.travelmate.ui.journal

import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.data.repository.TripMapData
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.ui.journal.JournalRouteActivity.Companion.bindReaderScope
import com.example.travelmate.domain.model.*
import com.example.travelmate.ui.trip.*

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.data.repository.TripRepository

/** Nhật ký của một chuyến đi, sắp theo ngày. Khi xem, nội dung mở rộng tại chỗ; thao tác quay lại luôn đóng màn hình này. */
class TripJournalActivity : JournalRouteActivity() {
    private lateinit var components: JournalUi
    private lateinit var ui: ProfileUi
    private lateinit var journalRepository: JournalRepository
    private var tripId = ""
    private var focusedEntryId: String? = null
    private var focusPending = false
    private val expandedEntryIds = linkedSetOf<String>()
    private var scrollY = 0
    private var renderGeneration = 0
    private var deleteDialog: AlertDialog? = null
    private val tripRefresher = TripScreenRefresh()

    override fun onSignedInCreate(savedInstanceState: Bundle?) {
        super.onSignedInCreate(savedInstanceState)
        components = JournalUi(this)
        ui = components.ui
        journalRepository = JournalRepository.from(this)
        tripId = savedInstanceState?.getString(KEY_TRIP) ?: intent.getStringExtra(EXTRA_TRIP_ID).orEmpty()
        focusedEntryId = if (savedInstanceState != null) savedInstanceState.getString(KEY_FOCUSED)
            else intent.getStringExtra(EXTRA_ENTRY_ID)
        focusPending = savedInstanceState?.getBoolean(KEY_FOCUS_PENDING) ?: (focusedEntryId != null)
        expandedEntryIds.addAll(savedInstanceState?.getStringArrayList(KEY_EXPANDED).orEmpty())
        scrollY = savedInstanceState?.getInt(KEY_SCROLL) ?: 0
        mountReader(ui, components.topBar("Nhật ký hành trình") { finish() }, savedInstanceState, tripId,
            rootId = R.id.journal_browse_trip_root) { id ->
            focusedEntryId = id
            focusPending = true
            render()
        }
    }

    override fun onSignedInResume() {
        if (checkReaderScope()) refreshTrip()
    }

    private fun refreshTrip() = tripRefresher.refresh(this, tripId, ::render)

    override fun onPause() {
        tripRefresher.invalidate()
        super.onPause()
    }

    override fun onSignedInSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_TRIP, tripId)
        outState.putString(KEY_FOCUSED, focusedEntryId)
        outState.putBoolean(KEY_FOCUS_PENDING, focusPending)
        outState.putStringArrayList(KEY_EXPANDED, ArrayList(expandedEntryIds))
        outState.putInt(KEY_SCROLL, scroll.scrollY)
        super.onSignedInSaveInstanceState(outState)
    }

    override fun onDestroy() {
        tripRefresher.invalidate()
        deleteDialog?.dismiss()
        super.onDestroy()
    }

    private fun render() {
        if (!checkReaderScope()) return
        val restoreY = if (body.childCount == 0 || !scroll.isLaidOut) scrollY else scroll.scrollY
        body.removeAllViews()
        refreshStatus.removeAllViews()
        val trip = TripRepository.from(this).resolveTrip(tripId)
        tripRefresher.showStatus(ui, refreshStatus, ::refreshTrip)
        if (trip == null) {
            routeSection.bind(null)
            if (!tripRefresher.isLoading && tripRefresher.error == null) {
                body.addView(components.card(24).apply {
                    id = R.id.journal_browse_empty
                    addView(ui.text("Không tìm thấy chuyến đi", 18f, true))
                    ui.addGap(this, 8)
                    addView(ui.text("Chuyến đi này không còn khả dụng. Bạn có thể quay lại để chọn một hành trình khác.", 14f, color = ProfileUi.MUTED))
                    ui.addGap(this, 20)
                    addView(components.action("Quay lại") { finish() })
                })
            }
        } else {
            val entries = journalRepository.forTrip(tripId).filter { it.tripId == trip.id }.distinctBy { it.id }
            if (!checkReaderScope()) return
            if (TripLifecycle.isPast(trip, TripHistoryData.today())) {
                val stops = TripMapData.stops(this, trip, visitedOnly = true)
                if (!checkReaderScope()) return
                routeSection.bind(trip, JournalRoute.from(trip.id, stops, entries))
                ui.addGap(body, 14)
            } else routeSection.bind(null)
            expandedEntryIds.retainAll(entries.filterNot { it.isDraft }.map { it.id }.toSet())
            if (focusPending) {
                entries.firstOrNull { it.id == focusedEntryId && !it.isDraft }?.let {
                    expandedEntryIds.add(it.id)
                }
            }
            body.addView(tripHeader(trip))
            ui.addGap(body, 22)
            tripIntro(trip, entries)?.let {
                body.addView(it)
                ui.addGap(body, 26)
            }
            body.addView(ui.text("Những trang ký ức", 21f, true).apply { ViewCompat.setAccessibilityHeading(this, true) })
            ui.addGap(body, 6)
            val posts = entries.count { !it.isDraft }
            val drafts = entries.count { it.isDraft }
            body.addView(ui.text("$posts bài đã viết · $drafts bản nháp", 12.5f, color = ProfileUi.MUTED).apply {
                id = R.id.journal_browse_entry_count
            })
            ui.addGap(body, 16)
            if (entries.isNotEmpty()) {
                body.addView(components.action("Viết thêm một trang nhật ký", icon = R.drawable.ic_journal_pencil) { edit() }.apply {
                    id = R.id.journal_browse_write
                })
                ui.addGap(body, 24)
            }
            val timeline = ui.column().apply { id = R.id.journal_browse_entry_list }
            if (entries.isEmpty()) {
                timeline.addView(emptyDiary())
            } else {
                entries.forEachIndexed { index, entry ->
                    timeline.addView(timelineRow(entry, index, index == entries.lastIndex))
                }
            }
            body.addView(timeline)
        }
        val binding = ++renderGeneration
        scroll.doOnLayout {
            if (binding != renderGeneration || !checkReaderScope()) return@doOnLayout
            val target = if (focusPending) focusedEntryId?.let {
                body.findViewWithTag<View>("journal_entry:$it")
            } else null
            if (target != null) {
                val bounds = Rect()
                target.getDrawingRect(bounds)
                scroll.offsetDescendantRectToMyCoords(target, bounds)
                scroll.scrollTo(0, (bounds.top - ui.dp(12)).coerceAtLeast(0))
                focusPending = false
            } else {
                scroll.scrollTo(0, restoreY)
                if (!tripRefresher.isLoading) focusPending = false
            }
            scrollY = scroll.scrollY
        }
    }

    private fun tripHeader(trip: ManualTrip): View = components.card(0).apply {
        clipToOutline = true
        addView(FrameLayout(this@TripJournalActivity).apply {
            addView(ImageView(this@TripJournalActivity).apply {
                id = R.id.journal_browse_trip_cover
                TripImages.loadCover(this, trip, 900)
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "Ảnh bìa ${trip.name}"
            }, FrameLayout.LayoutParams(-1, -1))
            addView(components.pill(JournalUi.lifecycle(trip)).apply {
                id = R.id.journal_browse_trip_status
                background = ui.rounded(Color.WHITE, 10)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
                setMargins(ui.dp(12), ui.dp(14), ui.dp(14), 0)
            })
        }, LinearLayout.LayoutParams(-1, ui.dp(190)))
        addView(ui.column().apply {
            setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(20))
            addView(ui.text(trip.name, 24f, true).apply {
                id = R.id.journal_browse_trip_name
                ViewCompat.setAccessibilityHeading(this, true)
            })
            ui.addGap(this, 11)
            addView(ui.row().apply {
                gravity = Gravity.TOP
                addView(ui.icon(R.drawable.ic_calendar, 16, ProfileUi.MUTED))
                ui.addGap(this, 7)
                addView(ui.text(JournalUi.tripDates(trip), 12.5f, color = ProfileUi.MUTED).apply {
                    id = R.id.journal_browse_trip_dates
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            if (trip.endedOn != null && trip.endedOn < trip.endDate) {
                ui.addGap(this, 7)
                addView(ui.text("Thời gian thực tế · Chuyến đi kết thúc sớm", 11.5f, color = ProfileUi.MUTED))
            }
        })
    }

    private fun tripIntro(trip: ManualTrip, entries: List<JournalEntry>): View? {
        val facts = buildList {
            trip.destinationName.takeIf { it.isNotBlank() }?.let { add("Điểm đến: $it") }
            if (trip.stops.isNotEmpty()) add("${trip.stops.size} điểm dừng trong lịch trình")
            trip.travelType.takeIf { it.isNotBlank() }?.let { add("Hình thức: $it") }
        }
        val emotions = entries.filterNot { it.isDraft }.map { it.emotion }.filter { it.isNotBlank() }.distinct()
        if (facts.isEmpty() && emotions.isEmpty()) return null
        return ui.column().apply {
            id = R.id.journal_browse_trip_intro
            setPadding(ui.dp(4), 0, ui.dp(4), 0)
            addView(ui.text("Về hành trình", 14f, true, ProfileUi.TEAL))
            if (facts.isNotEmpty()) {
                ui.addGap(this, 7)
                addView(ui.text(facts.joinToString(" · "), 13f, color = ProfileUi.MUTED))
            }
            if (trip.interests.isNotEmpty()) {
                ui.addGap(this, 6)
                addView(ui.text("Sở thích: ${trip.interests.joinToString(" · ")}", 12.5f, color = ProfileUi.MUTED))
            }
            if (emotions.isNotEmpty()) {
                ui.addGap(this, 9)
                addView(ui.text("Cảm xúc đã lưu: ${emotions.joinToString(" · ") { JournalUi.emotionLabel(it) }}", 12.5f, color = ProfileUi.TEAL))
            }
        }
    }

    private fun emptyDiary(): View = components.card(24).apply {
        id = R.id.journal_browse_empty
        addView(ui.icon(R.drawable.ic_journal_pencil, 32).apply {
            layoutParams = LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)).apply { gravity = Gravity.CENTER_HORIZONTAL }
            background = ui.rounded(JournalUi.MINT, 20)
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16))
        })
        ui.addGap(this, 18)
        addView(ui.text("Hành trình này chưa có trang ký ức", 18f, true).apply { gravity = Gravity.CENTER })
        ui.addGap(this, 9)
        addView(ui.text("Một cảnh đẹp, một món ngon hay một cảm xúc đáng nhớ — hãy lưu lại câu chuyện của riêng bạn.", 13f, color = ProfileUi.MUTED).apply {
            gravity = Gravity.CENTER
        })
        ui.addGap(this, 22)
        addView(components.action("Viết nhật ký đầu tiên", icon = R.drawable.ic_journal_pencil) { edit() }.apply {
            id = R.id.journal_browse_write
        })
    }

    private fun timelineRow(entry: JournalEntry, index: Int, last: Boolean): View = ui.row().apply {
        gravity = Gravity.TOP
        // Dòng thời gian tĩnh, không áp dụng hiệu ứng chuyển động cho cả danh sách: bài có ảnh lớn không chuyển động khi làm mới.
        addView(FrameLayout(this@TripJournalActivity).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (!last) addView(View(this@TripJournalActivity).apply { setBackgroundColor(0xFFD8E8DF.toInt()) },
                FrameLayout.LayoutParams(ui.dp(2), -1, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ui.dp(28) })
            addView(ui.text((index + 1).toString(), 10f, true, ProfileUi.TEAL).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(JournalUi.MINT, 12)
            }, FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ui.dp(16) })
        }, LinearLayout.LayoutParams(ui.dp(30), -1).apply { marginEnd = ui.dp(8) })
        addView(entryCard(entry), LinearLayout.LayoutParams(0, -2, 1f).apply { bottomMargin = ui.dp(20) })
    }

    private fun entryCard(entry: JournalEntry): View = components.card(16).apply {
        id = R.id.journal_browse_entry_card
        tag = "journal_entry:${entry.id}"
        addView(ui.row().apply {
            gravity = Gravity.TOP
            addView(ui.text(JournalUi.entryDate(entry), 11.5f, true, ProfileUi.MUTED).apply {
                id = R.id.journal_browse_entry_date
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(6) })
            addView(components.pill(if (entry.isDraft) "Bản nháp" else "Đã viết", entry.isDraft).apply {
                if (entry.isDraft) id = R.id.journal_browse_entry_draft
            })
        })
        ui.addGap(this, 12)
        addView(ui.text(JournalUi.entryTitle(entry), 18f, true).apply {
            id = R.id.journal_browse_entry_title
            ViewCompat.setAccessibilityHeading(this, true)
        })
        if (entry.emotion.isNotBlank()) {
            ui.addGap(this, 10)
            addView(components.pill(JournalUi.emotionLabel(entry.emotion)).apply { id = R.id.journal_browse_entry_emotion })
        }
        ui.addGap(this, 12)
        if (entry.isDraft) {
            if (entry.body.isNotBlank()) {
                addView(ui.text(entry.body, 13.5f, color = ProfileUi.MUTED).apply {
                    id = R.id.journal_browse_entry_body
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                })
                ui.addGap(this, 12)
            }
            if (entry.photos.isNotEmpty()) {
                addView(ui.text("${entry.photos.size} ảnh đã lưu trong bản nháp", 12f, color = ProfileUi.MUTED))
                ui.addGap(this, 12)
            }
            addView(components.action("Tiếp tục viết", icon = R.drawable.ic_journal_pencil) { edit(entry.id) }.apply {
                id = R.id.journal_browse_entry_continue
                tag = "journal_continue:${entry.id}"
            })
            ui.addGap(this, 8)
            addView(components.compactAction("Xóa bản nháp", R.drawable.ic_trash, destructive = true) { confirmDelete(entry) }.apply {
                id = R.id.journal_browse_entry_delete
                tag = "journal_delete:${entry.id}"
                contentDescription = "Xóa bản nháp ${JournalUi.entryTitle(entry)}"
            })
        } else {
            val reader = ui.column()
            addView(reader)
            bindPublished(reader, entry)
        }
    }

    /** Chỉ cập nhật liên kết hiển thị của bài này khi mở rộng; không tạo thẻ trùng hoặc cuộn lên đầu. */
    private fun bindPublished(container: LinearLayout, entry: JournalEntry) {
        container.removeAllViews()
        val expanded = entry.id in expandedEntryIds
        if (entry.body.isNotBlank()) {
            container.addView(ui.text(entry.body, 14f, color = if (expanded) ProfileUi.INK else ProfileUi.MUTED).apply {
                id = R.id.journal_browse_entry_body
                tag = "journal_body:${entry.id}"
                setLineSpacing(ui.dp(5).toFloat(), 1f)
                if (!expanded) {
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                }
            })
            ui.addGap(container, 12)
        }
        if (entry.photos.isNotEmpty()) {
            val photos = ui.column().apply { id = R.id.journal_browse_entry_photos; tag = "journal_photos:${entry.id}" }
            val shownPhotos = if (expanded) entry.photos else entry.photos.take(1)
            shownPhotos.forEachIndexed { index, reference ->
                val photo = ImageView(this).apply {
                    id = R.id.journal_browse_photo
                    setTag(R.id.journal_browse_photo, "${entry.id}:$index")
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = ui.rounded(JournalUi.MINT, 14)
                    clipToOutline = true
                    visibility = View.INVISIBLE
                    isFocusable = true
                    contentDescription = "Mở ảnh ${index + 1} trên ${entry.photos.size}, ${JournalUi.entryTitle(entry)}"
                    setOnClickListener { if (checkReaderScope()) JournalImages.show(this@TripJournalActivity, reference) }
                }
                photos.addView(photo, LinearLayout.LayoutParams(-1, ui.dp(if (expanded) 230 else 150)))
                val unavailable = ui.text("Không thể tải ảnh ${index + 1} đã lưu.", 12f, color = ProfileUi.MUTED).apply {
                    visibility = View.GONE
                }
                photos.addView(unavailable)
                JournalImages.load(photo, reference, size = if (expanded) 1000 else 480) { success ->
                    if (checkReaderScope()) {
                        photo.visibility = if (success) View.VISIBLE else View.GONE
                        unavailable.visibility = if (success) View.GONE else View.VISIBLE
                    }
                }
                if (index < shownPhotos.lastIndex) ui.addGap(photos, 10)
            }
            container.addView(photos)
            ui.addGap(container, 8)
            container.addView(ui.text("${entry.photos.size} ảnh · Chạm ảnh để xem", 11f, color = ProfileUi.MUTED))
            ui.addGap(container, 8)
        }
        container.addView(ui.text(if (expanded) "Thu gọn  ↑" else "Đọc tiếp  ↓", 13f, true, ProfileUi.TEAL).apply {
            id = R.id.journal_browse_entry_toggle
            tag = "journal_toggle:${entry.id}"
            minHeight = ui.dp(48)
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            contentDescription = if (expanded) "Thu gọn ${JournalUi.entryTitle(entry)}" else "Đọc đầy đủ ${JournalUi.entryTitle(entry)}"
            setOnClickListener {
                if (!expandedEntryIds.add(entry.id)) expandedEntryIds.remove(entry.id)
                bindPublished(container, entry)
            }
        })
        container.addView(ui.row().apply {
            addView(components.compactAction("Sửa", R.drawable.ic_journal_pencil) { edit(entry.id) }.apply {
                id = R.id.journal_browse_entry_edit
                tag = "journal_edit:${entry.id}"
                contentDescription = "Chỉnh sửa ${JournalUi.entryTitle(entry)}"
            }, LinearLayout.LayoutParams(0, -2, 1f))
            ui.addGap(this, 8)
            addView(components.compactAction("Xóa", R.drawable.ic_trash, destructive = true) { confirmDelete(entry) }.apply {
                id = R.id.journal_browse_entry_delete
                tag = "journal_delete:${entry.id}"
                contentDescription = "Xóa ${JournalUi.entryTitle(entry)}"
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    private fun confirmDelete(entry: JournalEntry) {
        if (!checkReaderScope() || deleteDialog?.isShowing == true) return
        deleteDialog = AlertDialog.Builder(this)
            .setTitle(if (entry.isDraft) "Xóa bản nháp?" else "Xóa trang nhật ký?")
            .setMessage("\"${JournalUi.entryTitle(entry)}\" sẽ bị xóa khỏi nhật ký hành trình. Bạn không thể hoàn tác thao tác này.")
            .setNegativeButton("Giữ lại", null)
            .setPositiveButton("Xóa") { _, _ ->
                if (!checkReaderScope()) return@setPositiveButton
                val removed = journalRepository.delete(tripId, entry.id)
                if (removed) {
                    expandedEntryIds.remove(entry.id)
                    render()
                    Toast.makeText(this, if (entry.isDraft) "Đã xóa bản nháp" else "Đã xóa trang nhật ký", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Không thể xóa. Dữ liệu chưa thay đổi, vui lòng thử lại.", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun edit(entryId: String? = null) {
        if (checkReaderScope()) startActivity(JournalEditActivity.intent(this, tripId, entryId, scopeKey = readerScope))
    }

    companion object {
        private const val EXTRA_TRIP_ID = "extra_trip_id"
        private const val EXTRA_ENTRY_ID = "extra_entry_id"
        private const val KEY_TRIP = "journal_reader_trip"
        private const val KEY_FOCUSED = "journal_reader_focused"
        private const val KEY_FOCUS_PENDING = "journal_reader_focus_pending"
        private const val KEY_EXPANDED = "journal_reader_expanded"
        private const val KEY_SCROLL = "journal_reader_scroll"

        fun intent(context: Context, tripId: String, entryId: String? = null,
                   scopeKey: String? = TripRepository.from(context).storageScopeKey): Intent =
            Intent(context, TripJournalActivity::class.java).bindReaderScope(context, scopeKey).apply {
                putExtra(EXTRA_TRIP_ID, tripId)
                if (entryId != null) putExtra(EXTRA_ENTRY_ID, entryId)
            }
    }
}
