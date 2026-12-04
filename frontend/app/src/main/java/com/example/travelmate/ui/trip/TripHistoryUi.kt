package com.example.travelmate.ui.trip
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.ui.profile.ProfileUi
import com.example.travelmate.R

/** Các thành phần nhỏ dùng chung cho màn hình lịch sử, tổng kết và lộ trình chỉ đọc. */
class TripHistoryUi(private val activity: AppCompatActivity) {
    val ui = ProfileUi(activity)

    fun topBar(title: String, subtitle: String? = null, back: () -> Unit): View = ui.column().apply {
        setBackgroundColor(Color.WHITE)
        addView(ui.row().apply {
            setPadding(ui.dp(12), ui.dp(8), ui.dp(16), ui.dp(8))
            minimumHeight = ui.dp(62)
            addView(FrameLayout(activity).apply {
                contentDescription = "Quay lại"
                isFocusable = true
                background = ui.rounded(ProfileUi.PALE, 14)
                setOnClickListener { back() }
                addView(ui.icon(R.drawable.ic_arrow_back, 20),
                    FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
            }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
            ui.addGap(this, 10)
            addView(ui.column().apply {
                addView(ui.text(title, 18f, true))
                subtitle?.let {
                    ui.addGap(this, 3)
                    addView(ui.text(it, 12f, color = ProfileUi.MUTED))
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        divider(this)
    }

    fun pill(label: String, color: Int = ProfileUi.TEAL, fill: Int = MINT): TextView =
        ui.text(label, 11f, true, color).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            background = ui.rounded(fill, 10)
            setPadding(ui.dp(9), ui.dp(5), ui.dp(9), ui.dp(5))
        }

    fun card(padding: Int = 16): LinearLayout = ui.card(padding).apply {
        background = ui.rounded(Color.WHITE, 18, BORDER)
    }

    fun action(label: String, primary: Boolean = true, onClick: () -> Unit): TextView =
        ui.action(label, onClick).apply {
            minHeight = ui.dp(48)
            if (!primary) {
                setTextColor(ProfileUi.TEAL)
                background = ui.rounded(Color.WHITE, 14, BORDER)
            }
        }

    fun fact(parent: LinearLayout, label: String, value: String, muted: Boolean = false) {
        parent.addView(ui.row().apply {
            gravity = Gravity.TOP
            setPadding(0, ui.dp(9), 0, ui.dp(9))
            addView(ui.text(label, 12.5f, color = ProfileUi.MUTED),
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(12) })
            addView(ui.text(value, 13f, true, if (muted) ProfileUi.MUTED else ProfileUi.INK).apply {
                gravity = Gravity.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    fun divider(parent: LinearLayout) {
        parent.addView(View(activity).apply { setBackgroundColor(BORDER) },
            LinearLayout.LayoutParams(-1, ui.dp(1)))
    }

    companion object {
        const val BORDER = 0xFFD8E5E3.toInt()
        const val MINT = 0xFFDEF2EF.toInt()
    }
}
