package com.example.travelmate.ui.admin

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.travelmate.R
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

internal object AdminNavHelper {
    private data class Tab(val id: Int, val screen: Class<out VerifiedAdminActivity>)
    private val tabs = listOf(
        Tab(R.id.admin_tab_dashboard, AdminDashboardActivity::class.java),
        Tab(R.id.admin_tab_destinations, AdminPlacesActivity::class.java),
        Tab(R.id.admin_tab_categories, AdminCategoriesActivity::class.java),
        Tab(R.id.admin_tab_users, AdminUsersActivity::class.java),
        Tab(R.id.admin_tab_reviews, AdminReviewsActivity::class.java)
    )

    fun installTabs(activity: VerifiedAdminActivity, canNavigate: () -> Boolean): View? {
        val current = tabs.firstOrNull { it.screen == activity.javaClass } ?: return null
        val host = activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as LinearLayout
        val bar = activity.layoutInflater.inflate(R.layout.admin_bottom_nav, host, false)
        for (tab in tabs) {
            val button = bar.findViewById<LinearLayout>(tab.id)
            val active = tab == current
            val color = if (active) AdminWidgets.TEAL else AdminWidgets.MUTED
            button.isSelected = active
            button.setBackgroundResource(if (active) R.drawable.bg_admin_nav_active else android.R.color.transparent)
            (button.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(color)
            val label = button.getChildAt(1) as TextView
            label.setTextColor(color)
            label.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            button.contentDescription = label.text
            if (!active) button.setOnClickListener {
                if (canNavigate()) {
                    val intent = Intent(activity, tab.screen)
                    if (tab.screen == AdminDashboardActivity::class.java) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    activity.startActivity(intent)
                    if (current.screen != AdminDashboardActivity::class.java) activity.finish()
                }
            }
        }
        host.addView(bar)
        bar.visibility = View.GONE
        return bar
    }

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
