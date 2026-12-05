package com.example.travelmate

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.View
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.di.AppContainer
import com.example.travelmate.ui.admin.VerifiedAdminActivity
import com.example.travelmate.ui.auth.AuthActivity
import com.example.travelmate.ui.common.SignedInActivity
import com.example.travelmate.ui.onboarding.OnboardingActivity

/** Điểm khởi tạo toàn ứng dụng cho hệ thống lưu trữ Room, bộ nhập dữ liệu cũ và bảo vệ phiên đăng nhập. */
class TravelMateApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Chỉ nhập khi kho Room tương ứng bắt đầu phục vụ ứng dụng; tránh chốt bản sao cũ.
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                enforceSignedInFallback(activity)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                enforceSignedInFallback(activity)
            }

            override fun onActivityStarted(activity: Activity) {
                enforceSignedInFallback(activity)
            }

            override fun onActivityResumed(activity: Activity) {
                enforceSignedInFallback(activity)
            }

            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun enforceSignedInFallback(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (!activity.javaClass.name.startsWith("com.example.travelmate.ui.")) return
        if (activity is OnboardingActivity ||
            activity is AuthActivity ||
            activity is SignedInActivity ||
            activity is VerifiedAdminActivity
        ) {
            return
        }
        if (!AuthRepository.from(activity).isSignedIn()) {
            activity.window?.decorView?.visibility = View.INVISIBLE
            activity.startActivity(AuthActivity.taskIntent(activity))
            activity.finish()
        }
    }
}
