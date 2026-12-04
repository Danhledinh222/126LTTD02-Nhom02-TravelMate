package com.example.travelmate.ui.common

import com.example.travelmate.ui.MainActivity
import com.example.travelmate.R
import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.navigation.NavController
import androidx.navigation.navOptions

/** Hiệu ứng mờ chuyển ngắn dùng chung cho các tab ngang cấp; trang chi tiết vẫn dùng hiệu ứng chuyển riêng. */
object TabNav {
    private const val EXTRA_TAB_SWITCH = "travelmate_tab_switch"
    const val EXTRA_NAV_DESTINATION = "travelmate_nav_destination"
    const val DESTINATION_HOME = "destination_home"
    const val DESTINATION_EXPLORE = "destination_explore"
    const val DESTINATION_TRIPS = "destination_trips"
    const val DESTINATION_PROFILE = "destination_profile"

    private fun motionEnabled(activity: Activity): Boolean =
        (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()) &&
            !(activity.getSystemService(Activity.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled

    /** Android 14+ gán hiệu ứng chuyển ghi đè cho màn hình đích, không phải Activity đang rời đi. */
    fun install(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 34 && activity.intent.getBooleanExtra(EXTRA_TAB_SWITCH, false)) {
            val enter = if (motionEnabled(activity)) R.anim.tab_switch_enter else 0
            val exit = if (motionEnabled(activity)) R.anim.tab_switch_exit else 0
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, enter, exit)
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, enter, exit)
        }
    }

    fun openTab(activity: Activity, targetClass: Class<*>, finishCurrent: Boolean = activity !is MainActivity) {
        if (activity.javaClass == targetClass) return
        if (activity.isFinishing) return
        activity.currentFocus?.clearFocus()
        val intent = Intent(activity, targetClass).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_TAB_SWITCH, true)
            if (targetClass == MainActivity::class.java) {
                putExtra(EXTRA_NAV_DESTINATION, DESTINATION_HOME)
            }
        }
        val animate = motionEnabled(activity)
        val options = ActivityOptions.makeCustomAnimation(activity,
            if (animate) R.anim.tab_switch_enter else 0,
            if (animate) R.anim.tab_switch_exit else 0)
        activity.startActivity(intent, options.toBundle())
        // Giữ Home làm màn hình gốc, nhưng không tích lũy các tab ngang cấp trùng lặp trong lịch sử Back.
        if (finishCurrent) activity.finish()
    }

    /** Chuyển giữa 4 tab chính trong MainActivity mà không xếp chồng lịch sử trùng lặp. */
    fun navigateMainTab(navController: NavController, destinationId: Int) {
        if (navController.currentDestination?.id == destinationId) return
        if (destinationId == R.id.homeFragment) {
            if (!navController.popBackStack(R.id.homeFragment, false)) {
                navController.navigate(R.id.homeFragment, null, navOptions { launchSingleTop = true })
            }
            return
        }
        navController.navigate(
            destinationId,
            null,
            navOptions {
                launchSingleTop = true
                popUpTo(R.id.homeFragment) { inclusive = false }
            }
        )
    }
}
