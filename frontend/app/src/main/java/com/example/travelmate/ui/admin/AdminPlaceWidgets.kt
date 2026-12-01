package com.example.travelmate.ui.admin

import android.app.Activity
import android.graphics.Color
import android.view.View
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatButton
import com.example.travelmate.R
import com.example.travelmate.ui.admin.AdminWidgets.TEAL
import com.example.travelmate.ui.admin.AdminWidgets.dp

internal fun Activity.placeButton(@StringRes label: Int, id: Int = View.NO_ID, primary: Boolean = false,
    onClick: () -> Unit) = AppCompatButton(this).apply {
    this.id = id
    setText(label)
    isAllCaps = false
    minHeight = dp(48)
    setTextColor(if (primary) Color.WHITE else TEAL)
    setBackgroundResource(if (primary) R.drawable.bg_admin_button_primary else R.drawable.bg_admin_button_secondary)
    setPadding(dp(12), dp(8), dp(12), dp(8))
    setOnClickListener { if (isAttachedToWindow) onClick() }
}
