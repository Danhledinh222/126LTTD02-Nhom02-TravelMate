package com.example.travelmate.ui.admin

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

internal object AdminNavHelper {
    fun applySystemInsets(activity: Activity) {
        val window = activity.window
        val decorView = window.decorView
        WindowCompat.getInsetsController(window, decorView).isAppearanceLightStatusBars = true
        WindowCompat.getInsetsController(window, decorView).isAppearanceLightNavigationBars = true

        val root = activity.findViewById<View>(android.R.id.content) ?: return
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val bottomPadding = if (keyboardVisible) ime.bottom else bars.bottom
            view.setPadding(bars.left, bars.top, bars.right, bottomPadding)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
