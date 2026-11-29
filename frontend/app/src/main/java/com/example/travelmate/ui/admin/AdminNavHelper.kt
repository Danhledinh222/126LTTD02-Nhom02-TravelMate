package com.example.travelmate.ui.admin

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.ui.admin.category.AdminCategoryListActivity
import com.example.travelmate.ui.admin.AdminDashboardActivity
import com.example.travelmate.ui.admin.destination.AdminDestinationListActivity
import com.example.travelmate.ui.admin.review.AdminReviewListActivity
import com.example.travelmate.ui.admin.user.AdminUserListActivity

enum class AdminTab {
    DASHBOARD, DESTINATIONS, CATEGORIES, USERS, REVIEWS
}

object AdminNavHelper {

    private const val ACTIVE_COLOR = 0xFF0A5C6B.toInt()
    private const val INACTIVE_COLOR = 0xFF547777.toInt()

    /** Chặn truy cập trực tiếp vào các màn hình quản trị nếu tài khoản hiện tại không phải admin. */
    fun requireAdmin(activity: Activity): Boolean {
        if (AuthRepository.from(activity).isAdmin()) return true
        if (!activity.isFinishing && !activity.isDestroyed) {
            Toast.makeText(
                activity,
                "Bạn không có quyền truy cập trang quản trị.",
                Toast.LENGTH_SHORT
            ).show()
            activity.finish()
        }
        return false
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

    fun setup(activity: Activity, currentTab: AdminTab) {
        applySystemInsets(activity)

        val tabDashboard = activity.findViewById<View>(R.id.admin_tab_dashboard) ?: return
        val tabDestinations = activity.findViewById<View>(R.id.admin_tab_destinations)
        val tabCategories = activity.findViewById<View>(R.id.admin_tab_categories)
        val tabUsers = activity.findViewById<View>(R.id.admin_tab_users)
        val tabReviews = activity.findViewById<View>(R.id.admin_tab_reviews)

        val iconDashboard = activity.findViewById<ImageView>(R.id.admin_tab_dashboard_icon)
        val iconDestinations = activity.findViewById<ImageView>(R.id.admin_tab_destinations_icon)
        val iconCategories = activity.findViewById<ImageView>(R.id.admin_tab_categories_icon)
        val iconUsers = activity.findViewById<ImageView>(R.id.admin_tab_users_icon)
        val iconReviews = activity.findViewById<ImageView>(R.id.admin_tab_reviews_icon)

        val textDashboard = activity.findViewById<TextView>(R.id.admin_tab_dashboard_text)
        val textDestinations = activity.findViewById<TextView>(R.id.admin_tab_destinations_text)
        val textCategories = activity.findViewById<TextView>(R.id.admin_tab_categories_text)
        val textUsers = activity.findViewById<TextView>(R.id.admin_tab_users_text)
        val textReviews = activity.findViewById<TextView>(R.id.admin_tab_reviews_text)

        fun updateTab(isActive: Boolean, tabLayout: View?, icon: ImageView?, text: TextView?) {
            val color = if (isActive) ACTIVE_COLOR else INACTIVE_COLOR
            if (isActive) {
                tabLayout?.setBackgroundResource(R.drawable.bg_admin_nav_active)
            } else {
                tabLayout?.setBackgroundResource(android.R.color.transparent)
            }
            icon?.imageTintList = ColorStateList.valueOf(color)
            text?.setTextColor(color)
            text?.typeface = if (isActive) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }

        updateTab(currentTab == AdminTab.DASHBOARD, tabDashboard, iconDashboard, textDashboard)
        updateTab(currentTab == AdminTab.DESTINATIONS, tabDestinations, iconDestinations, textDestinations)
        updateTab(currentTab == AdminTab.CATEGORIES, tabCategories, iconCategories, textCategories)
        updateTab(currentTab == AdminTab.USERS, tabUsers, iconUsers, textUsers)
        updateTab(currentTab == AdminTab.REVIEWS, tabReviews, iconReviews, textReviews)

        tabDashboard.setOnClickListener {
            if (currentTab != AdminTab.DASHBOARD) {
                activity.startActivity(Intent(activity, AdminDashboardActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
        }

        tabDestinations?.setOnClickListener {
            if (currentTab != AdminTab.DESTINATIONS) {
                activity.startActivity(Intent(activity, AdminDestinationListActivity::class.java))
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
        }

        tabCategories?.setOnClickListener {
            if (currentTab != AdminTab.CATEGORIES) {
                activity.startActivity(Intent(activity, AdminCategoryListActivity::class.java))
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
        }

        tabUsers?.setOnClickListener {
            if (currentTab != AdminTab.USERS) {
                activity.startActivity(Intent(activity, AdminUserListActivity::class.java))
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
        }

        tabReviews?.setOnClickListener {
            if (currentTab != AdminTab.REVIEWS) {
                activity.startActivity(Intent(activity, AdminReviewListActivity::class.java))
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
        }
    }
}
