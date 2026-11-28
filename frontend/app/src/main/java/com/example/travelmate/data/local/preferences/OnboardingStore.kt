package com.example.travelmate.data.local.preferences

import android.content.Context
import android.content.SharedPreferences

class OnboardingStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isCompleted(): Boolean = prefs.getBoolean(KEY_COMPLETED, false)

    fun complete() {
        prefs.edit().putBoolean(KEY_COMPLETED, true).apply()
    }

    fun reset() {
        prefs.edit().remove(KEY_COMPLETED).apply()
    }

    companion object {
        const val PREFS_NAME = "travelmate_onboarding"
        const val KEY_COMPLETED = "onboarding_completed"
    }
}
