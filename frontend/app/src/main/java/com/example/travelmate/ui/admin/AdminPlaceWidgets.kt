package com.example.travelmate.ui.admin

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.example.travelmate.R
import com.example.travelmate.ui.admin.AdminWidgets.AMBER_INK
import com.example.travelmate.ui.admin.AdminWidgets.DANGER_INK
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.dp

internal enum class AdminButtonTone {
    PRIMARY,
    SECONDARY,
    OUTLINE,
    WHITE,
    WARNING,
    DANGER
}

internal fun Activity.placeButton(
    @StringRes label: Int,
    id: Int = View.NO_ID,
    primary: Boolean = false,
    onClick: () -> Unit
) = adminActionButton(
    label = label,
    id = id,
    tone = if (primary) AdminButtonTone.PRIMARY else AdminButtonTone.SECONDARY,
    onClick = onClick
)

internal fun Activity.adminActionButton(
    @StringRes label: Int,
    id: Int = View.NO_ID,
    tone: AdminButtonTone = AdminButtonTone.SECONDARY,
    @DrawableRes startIconRes: Int? = null,
    @DrawableRes endIconRes: Int? = null,
    onClick: () -> Unit
) = AppCompatButton(this).apply {
    this.id = id
    setText(label)
    isAllCaps = false
    textSize = 14f
    gravity = Gravity.CENTER
    minHeight = dp(48)
    minimumHeight = dp(48)
    stateListAnimator = null
    typeface = runCatching { ResourcesCompat.getFont(this@adminActionButton, R.font.inter_semibold) }.getOrNull()
        ?: Typeface.DEFAULT_BOLD
    val (textColor, bgRes) = when (tone) {
        AdminButtonTone.PRIMARY -> Color.WHITE to R.drawable.bg_admin_button_primary
        AdminButtonTone.SECONDARY -> TEAL to R.drawable.bg_admin_button_secondary
        AdminButtonTone.OUTLINE -> TEAL to R.drawable.bg_admin_button_outline
        AdminButtonTone.WHITE -> TEAL to R.drawable.bg_admin_button_white
        AdminButtonTone.WARNING -> AMBER_INK to R.drawable.bg_admin_button_warning
        AdminButtonTone.DANGER -> DANGER_INK to R.drawable.bg_admin_button_danger
    }
    setTextColor(textColor)
    setBackgroundResource(bgRes)
    setPadding(dp(14), dp(10), dp(14), dp(10))
    if (startIconRes != null || endIconRes != null) {
        val iconSize = dp(18)
        val startDrawable = startIconRes?.let { res ->
            ContextCompat.getDrawable(this@adminActionButton, res)?.mutate()?.let { d ->
                DrawableCompat.setTint(d, textColor)
                d.setBounds(0, 0, iconSize, iconSize)
                d
            }
        }
        val endDrawable = endIconRes?.let { res ->
            ContextCompat.getDrawable(this@adminActionButton, res)?.mutate()?.let { d ->
                DrawableCompat.setTint(d, textColor)
                d.setBounds(0, 0, iconSize, iconSize)
                d
            }
        }
        compoundDrawablePadding = dp(8)
        setCompoundDrawablesRelative(startDrawable, null, endDrawable, null)
    }
    setOnClickListener { if (isAttachedToWindow) onClick() }
}
