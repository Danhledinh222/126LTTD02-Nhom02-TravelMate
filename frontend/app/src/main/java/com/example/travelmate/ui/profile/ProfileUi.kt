package com.example.travelmate.ui.profile

import com.example.travelmate.R
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView

/** Các thành phần phẳng dùng phông Inter chung cho màn hình hồ sơ. Không tạo thanh trạng thái giả hay khung nhìn cố định. */
class ProfileUi(private val activity: AppCompatActivity) {
    fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()
    fun text(value: String, size: Float = 14f, bold: Boolean = false, color: Int = INK) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = ResourcesCompat.getFont(activity, if (bold) R.font.inter_bold else R.font.inter_regular)
        includeFontPadding = false
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        setLineSpacing(dp(3).toFloat(), 1f)
    }
    fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(-1, -2) }
    fun row() = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(-1, -2); isBaselineAligned = false }
    fun rounded(color: Int, radius: Int = 16, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        stroke?.let { setStroke(dp(1), it) }
    }
    fun card(padding: Int = 16) = column().apply {
        background = rounded(Color.WHITE, 16, BORDER)
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    }
    fun action(label: String, onClick: () -> Unit) = text(label, 14f, true, Color.WHITE).apply {
        gravity = Gravity.CENTER; minHeight = dp(52)
        setPadding(dp(12), dp(14), dp(12), dp(14))
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(TEAL, 14), null)
        setOnClickListener { onClick() }; isFocusable = true
    }
    fun iconBadge(resource: Int, size: Int = 48, iconSize: Int = 22, fill: Int = MINT, tint: Int = TEAL) = FrameLayout(activity).apply {
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        background = rounded(fill, size / 2)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(icon(resource, iconSize, tint), FrameLayout.LayoutParams(dp(iconSize), dp(iconSize), Gravity.CENTER))
    }
    fun closeButton(description: String = "Đóng", onClick: () -> Unit) = FrameLayout(activity).apply {
        contentDescription = description
        isFocusable = true
        isClickable = true
        background = RippleDrawable(ColorStateList.valueOf(0x1F0A5C6B), rounded(PALE, 24, BORDER), null)
        addView(icon(R.drawable.ic_close, 18, MUTED), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        setOnClickListener { onClick() }
    }
    fun icon(resource: Int, size: Int = 20, tint: Int = TEAL) = ImageView(activity).apply {
        setImageResource(resource); imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    fun addGap(parent: LinearLayout, size: Int) {
        val horizontal = parent.orientation == LinearLayout.HORIZONTAL
        parent.addView(View(activity), LinearLayout.LayoutParams(if (horizontal) dp(size) else 1, if (horizontal) 1 else dp(size)))
    }
    fun titleBar(title: String) = column().apply {
        setBackgroundColor(Color.WHITE)
        addView(row().apply {
            minimumHeight = dp(64); setPadding(dp(12), dp(8), dp(20), dp(8))
            addView(FrameLayout(activity).apply {
                contentDescription = "Quay lại"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                isFocusable = true; isClickable = true
                background = RippleDrawable(ColorStateList.valueOf(0x1F0A5C6B), rounded(PALE, 14), null)
                addView(icon(R.drawable.ic_arrow_back, 20), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                setOnClickListener { activity.onBackPressedDispatcher.onBackPressed() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addGap(this, 12)
            addView(text(title, 20f, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        })
        addView(View(activity).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, dp(1)))
    }
    fun mount(title: String, content: LinearLayout) {
        val root = column().apply { setBackgroundColor(PALE) }
        root.addView(titleBar(title))
        val scroll = NestedScrollView(activity).apply {
            isFillViewport = true; isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            content.setPadding(dp(20), dp(14), dp(20), dp(28)); addView(content)
        }
        root.addView(scroll); activity.setContentView(root); insets(root)
    }
    fun insets(root: View, bottomNavigation: View? = null) {
        val baseNavHeight = bottomNavigation?.layoutParams?.height ?: 0
        activity.enableEdgeToEdge(SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT), SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        WindowCompat.getInsetsController(activity.window, root).isAppearanceLightStatusBars = true
        WindowCompat.getInsetsController(activity.window, root).isAppearanceLightNavigationBars = true
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (bottomNavigation != null) {
                view.setPadding(bars.left, bars.top, bars.right, if (keyboardVisible) ime.bottom else 0)
                bottomNavigation.visibility = if (keyboardVisible) View.GONE else View.VISIBLE
                bottomNavigation.updateLayoutParams {
                    height = baseNavHeight + (if (keyboardVisible) 0 else bars.bottom)
                }
                bottomNavigation.setPadding(bottomNavigation.paddingLeft, 0, bottomNavigation.paddingRight, if (keyboardVisible) 0 else bars.bottom)
            } else {
                view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
    companion object {
        const val INK = 0xFF0D2F35.toInt()
        const val TEAL = 0xFF0A5C6B.toInt()
        const val MUTED = 0xFF547777.toInt()
        const val PALE = 0xFFF2F8F7.toInt()
        const val BORDER = 0xFFE0ECEB.toInt()
        const val MINT = 0xFFE6F4F2.toInt()
    }
}
