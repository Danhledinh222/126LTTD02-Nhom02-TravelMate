package com.example.travelmate.ui.journal

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.ui.trip.*

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.TripHistoryData
import com.example.travelmate.ui.trip.TripHistoryUi
import com.example.travelmate.domain.validation.TripLifecycle
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Các thành phần chỉ dùng để xem. Trình chỉnh sửa nhật ký chủ ý không phụ thuộc vào lớp này. */
class JournalUi(private val activity: AppCompatActivity) {
    val ui = ProfileUi(activity)
    private val history = TripHistoryUi(activity)

    fun topBar(title: String, back: () -> Unit): View = ui.column().apply {
        id = R.id.journal_browse_top_bar
        setBackgroundColor(Color.WHITE)
        addView(ui.row().apply {
            minimumHeight = ui.dp(64)
            setPadding(ui.dp(12), ui.dp(8), ui.dp(20), ui.dp(8))
            addView(FrameLayout(activity).apply {
                id = R.id.journal_browse_back
                contentDescription = "Quay lại"
                isFocusable = true
                background = ui.rounded(PAGE, 14)
                setOnClickListener { back() }
                addView(ui.icon(R.drawable.ic_arrow_back, 21),
                    FrameLayout.LayoutParams(ui.dp(21), ui.dp(21), Gravity.CENTER))
            }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
            ui.addGap(this, 12)
            addView(ui.text(title, 19f, true).apply {
                id = R.id.journal_browse_title
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        addView(View(activity).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, ui.dp(1)))
    }

    fun card(padding: Int = 18): LinearLayout = ui.card(padding).apply {
        background = ui.rounded(Color.WHITE, 22, BORDER)
    }

    fun pill(label: String, draft: Boolean = false): TextView = history.pill(
        label,
        color = if (draft) DRAFT_INK else ProfileUi.TEAL,
        fill = if (draft) DRAFT_FILL else MINT
    )

    fun action(label: String, primary: Boolean = true, icon: Int? = null, onClick: () -> Unit): TextView =
        history.action(label, primary, onClick).apply {
            background = ui.rounded(if (primary) ProfileUi.TEAL else Color.WHITE, 14,
                if (primary) null else BORDER)
            icon?.let {
                setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(it, if (primary) Color.WHITE else ProfileUi.TEAL), null, null, null)
                compoundDrawablePadding = ui.dp(8)
            }
        }

    fun compactAction(label: String, icon: Int, destructive: Boolean = false, onClick: () -> Unit): TextView =
        ui.text(label, 12f, true, if (destructive) DELETE_INK else ProfileUi.TEAL).apply {
            gravity = Gravity.CENTER
            minHeight = ui.dp(48)
            background = ui.rounded(if (destructive) 0xFFFFF3F0.toInt() else PAGE, 12)
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(icon, if (destructive) DELETE_INK else ProfileUi.TEAL), null, null, null)
            compoundDrawablePadding = ui.dp(6)
            isFocusable = true
            setOnClickListener { onClick() }
        }

    /** Chiếm tối đa 80% cửa sổ khả dụng; danh sách lựa chọn cuộn, còn tiêu đề thì không. */
    fun sheet(title: String, description: String, populate: (LinearLayout, BottomSheetDialog) -> Unit): BottomSheetDialog {
        val dialog = BottomSheetDialog(activity)
        val root = ui.column().apply {
            id = R.id.journal_browse_sheet
            background = ui.rounded(Color.WHITE, 24)
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(20))
        }
        root.addView(View(activity).apply { background = ui.rounded(BORDER, 2) },
            LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(12) })
        root.addView(ui.row().apply {
            addView(ui.text(title, 19f, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ui.closeButton("Đóng") { dialog.dismiss() }.apply {
                id = R.id.journal_browse_sheet_close
            }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        })
        root.addView(ui.text(description, 13f, color = ProfileUi.MUTED))
        ui.addGap(root, 16)
        val choices = ui.column()
        populate(choices, dialog)
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(choices)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        dialog.setContentView(root)
        dialog.setOnShowListener {
            val available = (activity.resources.displayMetrics.heightPixels * .78f).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(activity.resources.displayMetrics.widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val headingHeight = root.measuredHeight - scroll.measuredHeight
            scroll.layoutParams = (scroll.layoutParams as LinearLayout.LayoutParams).apply {
                height = minOf(scroll.measuredHeight, (available - headingHeight).coerceAtLeast(ui.dp(120)))
            }
            dialog.behavior.peekHeight = available
        }
        dialog.show()
        return dialog
    }

    private fun tinted(resource: Int, color: Int): Drawable? =
        AppCompatResources.getDrawable(activity, resource)?.mutate()?.apply {
            setTint(color)
            setBounds(0, 0, ui.dp(18), ui.dp(18))
        }

    companion object {
        const val PAGE = 0xFFF5FAF8.toInt()
        const val MINT = 0xFFE2F3EC.toInt()
        const val BORDER = 0xFFE4EEEA.toInt()
        const val DRAFT_FILL = 0xFFFFF1DA.toInt()
        const val DRAFT_INK = 0xFF936115.toInt()
        const val DELETE_INK = 0xFFB34838.toInt()

        fun tripDates(trip: ManualTrip): String {
            val from = TripDates.label(trip.startDate)
            val to = TripDates.label(trip.endedOn ?: trip.endDate)
            return when {
                from.isBlank() && to.isBlank() -> "Chưa có ngày hành trình"
                from == to -> from
                from.isBlank() -> to
                to.isBlank() -> from
                else -> "$from – $to"
            }
        }

        fun lifecycle(trip: ManualTrip): String {
            val today = TripHistoryData.today()
            return when {
                TripLifecycle.isPast(trip, today) -> TripHistoryData.status(trip)
                trip.startDate > today -> "Sắp khởi hành"
                else -> "Đang diễn ra"
            }
        }

        fun entryTitle(entry: JournalEntry): String = entry.title.trim().ifBlank {
            if (entry.isDraft) "Bản nháp chưa đặt tên" else "Trang nhật ký"
        }

        fun entryDate(entry: JournalEntry): String = TripDates.label(entry.experienceDate).ifBlank { "Chưa chọn ngày trải nghiệm" }

        fun emotionLabel(emotion: String): String = when (emotion) {
            "Vui vẻ" -> "😊 Vui vẻ"
            "Hạnh phúc" -> "🥰 Hạnh phúc"
            "Bình yên" -> "🌿 Bình yên"
            "Hào hứng" -> "✨ Hào hứng"
            else -> emotion
        }
    }
}
