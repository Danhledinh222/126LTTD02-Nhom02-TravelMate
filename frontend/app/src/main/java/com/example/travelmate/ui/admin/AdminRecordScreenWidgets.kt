package com.example.travelmate.ui.admin

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.example.travelmate.R
import com.example.travelmate.ui.admin.AdminWidgets.AMBER_INK
import com.example.travelmate.ui.admin.AdminWidgets.INK
import com.example.travelmate.ui.admin.AdminWidgets.MUTED
import com.example.travelmate.ui.admin.AdminWidgets.SURFACE_BORDER
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.card
import com.example.travelmate.ui.admin.AdminWidgets.dp
import com.example.travelmate.ui.admin.AdminWidgets.pillBadge
import com.example.travelmate.ui.admin.AdminWidgets.row
import com.example.travelmate.ui.admin.AdminWidgets.text
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

internal fun Activity.adminRecordSearchInput(
    @IdRes viewId: Int,
    @StringRes hint: Int,
    query: String?,
    maxLength: Int
) = AppCompatEditText(this).apply {
    id = viewId
    setSingleLine(true)
    inputType = InputType.TYPE_CLASS_TEXT
    imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    filters = arrayOf(InputFilter.LengthFilter(maxLength))
    adminInputAppearance(this)
    textSize = 13.5f
    setBackgroundResource(R.drawable.bg_admin_list_search)
    setPadding(dp(12), dp(8), dp(12), dp(8))
    adminStartIcon(this, R.drawable.ic_search, tint = MUTED)
    setHint(hint)
    isSaveEnabled = false
    isSaveFromParentEnabled = false
    setText(query)
}

internal fun Activity.adminRecordSearchRow(
    input: AppCompatEditText,
    @IdRes submitId: Int,
    @StringRes submitLabel: Int,
    onSubmit: () -> Unit
) = row().apply {
    input.setOnEditorActionListener { _, action, _ ->
        (action == EditorInfo.IME_ACTION_SEARCH).also { if (it) onSubmit() }
    }
    addView(input, LinearLayout.LayoutParams(0, -2, 1f))
    addView(adminActionButton(submitLabel, submitId, AdminButtonTone.SECONDARY, onClick = onSubmit).apply {
        useCompactRecordButton(visualInsetDp = 0)
    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
}

/** Match the compact reference controls without making their touch targets smaller than 48dp. */
internal fun AppCompatButton.useCompactRecordButton(visualInsetDp: Int = 5) {
    fun px(dp: Int) = (dp * resources.displayMetrics.density + 0.5f).toInt()
    textSize = 13f
    minWidth = px(48)
    minimumWidth = minWidth
    background = InsetDrawable(background, 0, px(visualInsetDp), 0, px(visualInsetDp))
    setPaddingRelative(px(12), px(4 + visualInsetDp), px(12), px(4 + visualInsetDp))
}

internal fun Activity.adminDirectoryAddButton(@StringRes label: Int, @IdRes id: Int, onClick: () -> Unit) =
    adminActionButton(label, id, AdminButtonTone.PRIMARY, startIconRes = R.drawable.ic_plus, onClick = onClick)

/** Kept inside the verified scrolling body; the toolbar only contains navigation and titles. */
internal fun Activity.adminDirectoryIntro(
    @StringRes title: Int,
    description: String,
    addButton: AppCompatButton
) = adminDirectoryCard().apply {
    id = R.id.admin_directory_actions
    setBackgroundResource(R.drawable.bg_admin_card_soft)
    addView(adminDirectoryHeading(title))
    addView(text(description, 13f, MUTED).apply { setPadding(0, dp(4), 0, 0) })
    addView(addButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
}

internal fun Activity.adminDirectoryHeading(@StringRes label: Int) = text(getString(label), 16f, INK, bold = true).apply {
    ViewCompat.setAccessibilityHeading(this, true)
}

internal fun Activity.adminDirectoryCard() = card(paddingDp = 12).apply {
    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
}

internal fun Activity.adminDirectoryFilters(searchRow: LinearLayout, vararg groups: LinearLayout) = adminDirectoryCard().apply {
    addView(adminDirectoryHeading(R.string.admin_directory_filters))
    addView(searchRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    groups.forEach { addView(it) }
}

internal fun Activity.adminRecordFilterStrip(@StringRes label: Int, group: ChipGroup) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    addView(text(getString(label), 13f, INK, semibold = true).apply {
        ViewCompat.setAccessibilityHeading(this, true)
        setPadding(0, dp(8), 0, 0)
    })
    // Wrap instead of hiding choices off-screen, including at enlarged text sizes.
    group.isSingleLine = false
    group.chipSpacingHorizontal = dp(6)
    group.chipSpacingVertical = 0 // Each chip already includes a minimum 48dp touch target.
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    for (index in 0 until group.childCount) {
        (group.getChildAt(index) as? Chip)?.apply {
            chipBackgroundColor = ColorStateList(states, intArrayOf(TEAL, Color.WHITE))
            setTextColor(ColorStateList(states, intArrayOf(Color.WHITE, INK)))
            chipStrokeColor = ColorStateList(states, intArrayOf(TEAL, SURFACE_BORDER))
            chipMinHeight = dp(32).toFloat()
            chipStartPadding = dp(5).toFloat()
            chipEndPadding = dp(5).toFloat()
            textSize = 12.5f
            ellipsize = TextUtils.TruncateAt.END
            checkedIcon = ContextCompat.getDrawable(this@adminRecordFilterStrip, R.drawable.ic_admin_filter_checked)
            checkedIconTint = ColorStateList.valueOf(Color.WHITE)
            iconStartPadding = dp(4).toFloat()
            chipIconSize = dp(14).toFloat()
            isCheckedIconVisible = true
        }
    }
    addView(group, LinearLayout.LayoutParams(-1, -2))
}

internal fun Activity.adminRecordIdentityRow(visual: View, visualDp: Int, body: LinearLayout) = row().apply {
    gravity = Gravity.TOP
    addView(visual, LinearLayout.LayoutParams(dp(visualDp), dp(visualDp)).apply { marginEnd = dp(10) })
    addView(body, LinearLayout.LayoutParams(0, -2, 1f))
}

internal fun Activity.adminRecordIdentityText() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

internal fun Activity.adminRecordTitle(title: String) = text(title, 16f, INK, bold = true).apply {
    ViewCompat.setAccessibilityHeading(this, true)
    maxLines = 2
    ellipsize = TextUtils.TruncateAt.END
}

internal fun Activity.adminVisibilityBadge(hidden: Boolean, @StringRes visibleLabel: Int, @StringRes hiddenLabel: Int) =
    pillBadge(
        label = getString(if (hidden) hiddenLabel else visibleLabel),
        textColor = if (hidden) AMBER_INK else TEAL,
        backgroundRes = if (hidden) R.drawable.bg_admin_badge_amber else R.drawable.bg_admin_badge_soft
    )

/** Do not squeeze badges or commands into the title column on compact windows. */
internal fun Activity.adminRecordFooter(badge: View, vararg actions: AppCompatButton) = LinearLayout(this).apply {
    val config = resources.configuration
    val stacked = config.screenWidthDp < 360 || config.fontScale >= 1.2f
    orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setPadding(0, dp(4), 0, 0)
    addView(badge, LinearLayout.LayoutParams(-2, -2))
    val commands = LinearLayout(context).apply {
        orientation = if (stacked && config.fontScale >= 1.5f) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.END
        actions.forEachIndexed { index, button ->
            button.useCompactRecordButton()
            addView(button, LinearLayout.LayoutParams(if (orientation == LinearLayout.VERTICAL) -1 else -2, -2).apply {
                if (orientation == LinearLayout.HORIZONTAL && index > 0) marginStart = dp(6)
            })
        }
    }
    addView(commands, if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
}

internal fun Activity.adminRecordIntro(title: String, description: String) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) }
    addView(text(title, 18f, INK, bold = true).apply { ViewCompat.setAccessibilityHeading(this, true) })
    addView(text(description, 13f, MUTED).apply { setPadding(0, dp(6), 0, 0) })
}

internal fun Activity.adminRecordPhoto(radiusDp: Int = 12) = ImageView(this).apply {
    background = GradientDrawable().apply {
        setColor(0xFFDEF2EF.toInt())
        cornerRadius = dp(radiusDp).toFloat()
    }
    clipToOutline = true
    scaleType = ImageView.ScaleType.CENTER_CROP
}
