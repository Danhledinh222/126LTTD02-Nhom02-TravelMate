package com.example.travelmate.ui.admin

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Các view dùng chung cho màn hình quản trị. */
internal object AdminWidgets {
    const val TEAL = 0xFF0A5C6B.toInt()
    const val INK = 0xFF0D2F35.toInt()
    const val MUTED = 0xFF547777.toInt()

    fun Activity.dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    fun Activity.text(value: String, size: Float = 14f, color: Int = INK, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    fun Activity.card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply {
            setColor(0xFFFFFFFF.toInt())
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), 0xFFE2E8F0.toInt())
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }

    fun Activity.row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
}
