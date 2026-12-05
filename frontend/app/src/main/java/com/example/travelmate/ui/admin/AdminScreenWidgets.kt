package com.example.travelmate.ui.admin

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.ViewCompat
import com.example.travelmate.R
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.SURFACE_BORDER
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.sectionHeader
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

internal fun Activity.adminBanner(title: String, description: String) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setBackgroundResource(R.drawable.bg_admin_banner)
    setPadding(dp(18), dp(18), dp(18), dp(18))
    elevation = dp(2).toFloat()
    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
    addView(text(title, 17f, Color.WHITE, bold = true).apply {
        ViewCompat.setAccessibilityHeading(this, true)
    })
    addView(text(description, 12.5f, 0xFFDDF2F0.toInt()).apply {
        setPadding(0, dp(4), 0, 0)
    })
}

internal fun Activity.adminHeroStatPill(
    label: String,
    value: String,
    valueId: Int = View.NO_ID
) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(12), dp(10), dp(12), dp(10))
    background = GradientDrawable().apply {
        setColor(0x26000000)
        cornerRadius = dp(12).toFloat()
        setStroke(dp(1), 0x33FFFFFF)
    }
    addView(text(value, 18f, Color.WHITE, bold = true).apply {
        id = valueId
    })
    addView(text(label, 11.5f, 0xFFDDF2F0.toInt()).apply {
        setPadding(0, dp(2), 0, 0)
    })
}

internal fun Activity.adminSection(
    title: String,
    description: String? = null,
    @DrawableRes icon: Int? = null,
    paddingDp: Int = 18
) = card(paddingDp = paddingDp).apply {
    addView(sectionHeader(title, description, icon).apply {
        setPadding(0, 0, 0, dp(10))
    })
}

internal fun Activity.adminProgressIndicator() = ProgressBar(this).apply {
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    indeterminateTintList = ColorStateList.valueOf(TEAL)
    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
}

internal fun Activity.adminInputAppearance(input: AppCompatEditText, readOnly: Boolean = false) {
    input.apply {
        textSize = 14f
        setTextColor(if (readOnly) MUTED else INK)
        setHintTextColor(MUTED)
        typeface = ResourcesCompat.getFont(this@adminInputAppearance, R.font.inter_regular)
        minHeight = dp(48)
        setBackgroundResource(if (readOnly) R.drawable.bg_admin_badge_slate else R.drawable.bg_admin_input_selector)
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }
}

internal fun Activity.adminRadioCard(viewId: Int, label: String) = AppCompatRadioButton(this).apply {
    id = viewId
    text = label
    textSize = 14f
    setTextColor(INK)
    typeface = runCatching { ResourcesCompat.getFont(this@adminRadioCard, R.font.inter_semibold) }.getOrNull()
    buttonTintList = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(MUTED, TEAL, MUTED)
    )
    setBackgroundResource(R.drawable.bg_admin_radio_card)
    setPadding(dp(12), dp(12), dp(14), dp(12))
    minHeight = dp(52)
    layoutParams = RadioGroup.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
}

internal fun Activity.adminFilterChipGroup(
    ids: List<Int>,
    labels: List<String>,
    selected: Int,
    canSelect: () -> Boolean,
    onSelect: (Int) -> Unit
) = ChipGroup(this).apply {
    isSingleSelection = true
    isSelectionRequired = true
    chipSpacingHorizontal = dp(6)
    chipSpacingVertical = dp(4)
    val checkedStates = arrayOf(
        intArrayOf(android.R.attr.state_checked),
        intArrayOf()
    )
    val bgColors = ColorStateList(checkedStates, intArrayOf(TEAL, 0xFFF2F8F7.toInt()))
    val textColors = ColorStateList(checkedStates, intArrayOf(Color.WHITE, INK))
    val strokeColors = ColorStateList(checkedStates, intArrayOf(TEAL, SURFACE_BORDER))
    val chipFont = runCatching { ResourcesCompat.getFont(this@adminFilterChipGroup, R.font.inter_medium) }.getOrNull()
    ids.forEachIndexed { index, chipId ->
        addView(Chip(this@adminFilterChipGroup).apply {
            id = chipId
            text = labels[index]
            textSize = 13f
            typeface = chipFont
            isCheckable = true
            isCheckedIconVisible = false
            chipBackgroundColor = bgColors
            setTextColor(textColors)
            chipStrokeColor = strokeColors
            chipStrokeWidth = dp(1).toFloat()
            shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                .setAllCornerSizes(dp(20).toFloat())
                .build()
            setEnsureMinTouchTargetSize(true)
        })
    }
    check(ids[selected])
    setOnCheckedStateChangeListener { _, checkedIds ->
        val index = ids.indexOf(checkedIds.singleOrNull())
        if (index >= 0 && canSelect()) onSelect(index)
    }
}

@DrawableRes
internal fun adminPlaceCategoryIcon(category: String): Int = when (category) {
    "beach" -> R.drawable.ic_beach
    "nature" -> R.drawable.ic_mountain
    "food" -> R.drawable.ic_food
    "culture" -> R.drawable.ic_culture
    else -> R.drawable.ic_map_pin
}

internal fun Activity.adminStartIcon(label: TextView, @DrawableRes icon: Int, tint: Int = TEAL, sizeDp: Int = 18) {
    val drawable = ContextCompat.getDrawable(this, icon)?.mutate()?.apply {
        DrawableCompat.setTint(this, tint)
        setBounds(0, 0, dp(sizeDp), dp(sizeDp))
    }
    label.setCompoundDrawablesRelative(drawable, null, null, null)
    label.compoundDrawablePadding = dp(10)
}

internal fun Activity.adminCalloutText(
    message: String,
    @DrawableRes iconRes: Int,
    textColor: Int,
    iconTint: Int,
    bold: Boolean = false,
    semibold: Boolean = false
) = text(message, 13f, textColor, bold = bold, semibold = semibold).apply {
    adminStartIcon(this, iconRes, tint = iconTint, sizeDp = 18)
}

internal fun Activity.adminMetaLine(
    @DrawableRes iconRes: Int,
    label: String,
    id: Int = View.NO_ID,
    textColor: Int = MUTED
) = text(label, 12f, textColor).apply {
    this.id = id
    adminStartIcon(this, iconRes, tint = MUTED, sizeDp = 14)
}
