package com.example.travelmate.home.repository

import android.content.Context
import com.example.travelmate.auth.data.AuthStore
import com.example.travelmate.destination.ui.DestinationDetailActivity

/** Các lựa chọn đã lưu và tài khoản hiện tại của Home, được dùng chung với những màn hình hiện có. */
class HomeRepository(context: Context) {
    private val appContext = context.applicationContext
    private val discoveryPrefs = appContext.getSharedPreferences("discovery_preferences", Context.MODE_PRIVATE)
    private val destinationPrefs = appContext.getSharedPreferences(DestinationDetailActivity.PREFS_NAME, Context.MODE_PRIVATE)
    private val authStore = AuthStore(appContext)

    fun selectedInterest(): Int = discoveryPrefs.getInt("last_category", -1)
    fun selectInterest(category: Int) {
        discoveryPrefs.edit().putInt("last_category", category).apply()
    }

    fun isDaNangFavorite(): Boolean = destinationPrefs.getBoolean(KEY_FAVORITE, false)
    fun setDaNangFavorite(favorite: Boolean) {
        destinationPrefs.edit().putBoolean(KEY_FAVORITE, favorite).apply()
    }

    fun accountName(): String? = authStore.currentName()

    companion object {
        private const val KEY_FAVORITE = "favorite_da_nang"
    }
}
