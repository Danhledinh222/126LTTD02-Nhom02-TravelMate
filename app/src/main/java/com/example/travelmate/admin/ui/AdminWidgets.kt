package com.example.travelmate.admin.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.travelmate.R

/** Các view Android nhỏ dùng chung cho bản demo quản trị chỉ chạy cục bộ. */
object AdminWidgets {
    const val TEAL = 0xFF0A5C6B.toInt()
    const val INK = 0xFF0D2F35.toInt()
    const val MUTED = 0xFF547777.toInt()
    const val BG = 0xFFF6F9FC.toInt()

    fun Activity.dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    fun shape(color: Int, radiusDp: Float = 14f, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp
        if (strokeColor != null) {
            setStroke(1, strokeColor)
        }
    }

    fun Activity.roundedShape(color: Int, radiusDp: Float = 14f, strokeColor: Int? = null, strokeWidthDp: Int = 1) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp.toInt()).toFloat()
        if (strokeColor != null) {
            setStroke(dp(strokeWidthDp), strokeColor)
        }
    }

    fun Activity.text(value: String, size: Float = 14f, color: Int = INK, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    fun Activity.card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = roundedShape(0xFFFFFFFF.toInt(), 16f, 0xFFE2E8F0.toInt())
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }

    fun Activity.button(value: String, color: Int = TEAL, fill: Int = 0xFFDEF2EF.toInt()) = text(value, 12.5f, color, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = roundedShape(fill, 10f)
        isClickable = true
        isFocusable = true
    }

    fun Activity.screen(title: String, active: AdminTab, onBack: () -> Unit): Pair<LinearLayout, LinearLayout> {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }

        val toolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
            setBackgroundColor(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(-1, dp(64))
        }

        val backBtn = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            isClickable = true
            isFocusable = true
            contentDescription = "Quay lại"
            val outValue = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
            setBackgroundResource(outValue.resourceId)
            addView(ImageView(this@screen).apply {
                setImageResource(R.drawable.ic_arrow_back)
                imageTintList = ColorStateList.valueOf(TEAL)
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            })
            setOnClickListener { onBack() }
        }
        toolbar.addView(backBtn)

        toolbar.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) }
            addView(text(title, 18f, INK, true))
            addView(text("TravelMate / Admin", 11f, MUTED))
        })
        root.addView(toolbar)
        root.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
            setBackgroundColor(0xFFE2E8F0.toInt())
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        scroll.addView(body)
        root.addView(scroll)

        root.addView(layoutInflater.inflate(R.layout.admin_bottom_nav, root, false))
        setContentView(root)
        AdminNavHelper.setup(this, active)
        return root to body
    }

    fun Activity.row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun Activity.icon(res: Int, tint: Int = TEAL, size: Int = 24) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }
}
