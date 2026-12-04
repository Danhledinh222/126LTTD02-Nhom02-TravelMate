package com.example.travelmate.ui.admin

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.res.ResourcesCompat
import com.example.travelmate.R

/** Các view dùng chung cho màn hình quản trị. */
internal object AdminWidgets {
    const val TEAL = 0xFF0A5C6B.toInt()
    const val TEAL_DARK = 0xFF084B57.toInt()
    const val INK = 0xFF0D2F35.toInt()
    const val MUTED = 0xFF547777.toInt()
    const val SURFACE_BORDER = 0xFFDCE8E6.toInt()
    const val DIVIDER = 0xFFEDF4F3.toInt()
    const val MINT_BG = 0xFFDFF3F0.toInt()
    const val AMBER_INK = 0xFF8F5200.toInt()
    const val AMBER_BG = 0xFFFFF4DF.toInt()
    const val DANGER_INK = 0xFFB42318.toInt()
    const val DANGER_BG = 0xFFFEECEB.toInt()

    fun Activity.dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun Activity.interTypeface(bold: Boolean, semibold: Boolean = false): Typeface {
        val fontRes = when {
            bold -> R.font.inter_bold
            semibold -> R.font.inter_semibold
            else -> R.font.inter_regular
        }
        return runCatching { ResourcesCompat.getFont(this, fontRes) }.getOrNull()
            ?: if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    fun Activity.text(
        value: String,
        size: Float = 14f,
        color: Int = INK,
        bold: Boolean = false,
        semibold: Boolean = false
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = interTypeface(bold, semibold)
        includeFontPadding = false
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    fun Activity.card(paddingDp: Int = 18) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), SURFACE_BORDER)
        }
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }

    fun Activity.row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun Activity.divider(topDp: Int = 12, bottomDp: Int = 12) = View(this).apply {
        setBackgroundColor(DIVIDER)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(topDp)
            bottomMargin = dp(bottomDp)
        }
    }

    fun Activity.sectionHeader(
        title: String,
        subtitle: String? = null,
        @DrawableRes iconRes: Int? = null,
        iconTint: Int = TEAL,
        iconBgColor: Int = MINT_BG
    ) = row().apply {
        if (iconRes != null) {
            addView(ImageView(this@sectionHeader).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(iconTint)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                background = GradientDrawable().apply {
                    setColor(iconBgColor)
                    cornerRadius = dp(10).toFloat()
                }
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) }
            })
        }
        addView(LinearLayout(this@sectionHeader).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(text(title, 16.5f, INK, bold = true))
            if (!subtitle.isNullOrBlank()) {
                addView(text(subtitle, 12.5f, MUTED).apply {
                    setPadding(0, dp(3), 0, 0)
                })
            }
        })
    }

    fun Activity.monogramAvatar(
        nameOrEmail: String,
        sizeDp: Int = 46,
        bgColor: Int = MINT_BG,
        strokeColor: Int = SURFACE_BORDER,
        textColor: Int = TEAL,
        textSizeSp: Float = 16f
    ) = TextView(this).apply {
        text = initialsOf(nameOrEmail)
        textSize = textSizeSp
        setTextColor(textColor)
        typeface = interTypeface(bold = true)
        includeFontPadding = false
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
            setStroke(dp(1), strokeColor)
        }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun Activity.pillBadge(
        label: String,
        textColor: Int,
        @DrawableRes backgroundRes: Int,
        dotColor: Int? = null
    ) = row().apply {
        setBackgroundResource(backgroundRes)
        setPadding(dp(10), dp(5), dp(10), dp(5))
        if (dotColor != null) {
            addView(View(this@pillBadge).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(dotColor)
                }
                layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(6) }
            })
        }
        addView(text(label, 11.5f, textColor, semibold = true))
    }

    private fun initialsOf(value: String): String {
        val parts = value.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val raw = when {
            parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}"
            parts.size == 1 && parts[0].length >= 2 -> parts[0].take(2)
            parts.size == 1 -> parts[0].take(1)
            else -> "U"
        }
        return raw.uppercase()
    }
}
