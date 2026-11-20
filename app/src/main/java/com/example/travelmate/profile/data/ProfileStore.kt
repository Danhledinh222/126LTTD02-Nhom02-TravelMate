package com.example.travelmate.profile.data

import com.example.travelmate.auth.data.AuthStore
import com.example.travelmate.onboarding.data.OnboardingStore
import android.content.Context

/** Tùy chọn hồ sơ chỉ lưu trên thiết bị, tách biệt theo từng tài khoản (hoặc hồ sơ khách). */
class ProfileStore(context: Context) {
    private val auth = AuthStore(context)
    private val prefs = context.getSharedPreferences("travelmate_profiles", Context.MODE_PRIVATE)
    private fun key(field: String) = "${auth.currentEmail() ?: "guest"}:$field"

    fun name(): String = auth.currentName()?.takeIf { it.isNotBlank() }
        ?: prefs.getString(key("name"), null)?.takeIf { it.isNotBlank() } ?: "Khách du lịch"
    fun email(): String = auth.currentEmail().orEmpty()
    fun location(): String = prefs.getString(key("location"), "Đà Nẵng, Việt Nam") ?: "Đà Nẵng, Việt Nam"
    fun avatarUri(): String? = prefs.getString(key("avatar"), null)

    fun saveProfile(name: String, location: String, avatarUri: String?): Boolean {
        if (name.isBlank() || location.isBlank()) return false
        if (auth.isSignedIn() && !auth.updateCurrentName(name.trim())) return false
        return prefs.edit().putString(key("name"), name.trim())
            .putString(key("location"), location.trim())
            .putString(key("avatar"), avatarUri).commit()
    }

    // OnboardingStore hiện chưa có sở thích; đây là các ID danh mục của catalog.
    fun interests(): Set<String> =
        prefs.getStringSet(key("interests"), null)?.toSet() ?: INTERESTS

    fun saveInterests(values: Set<String>) {
        prefs.edit().putStringSet(key("interests"), HashSet(values.intersect(INTERESTS))).apply()
    }

    fun notifications(): Set<String> =
        prefs.getStringSet(key("notifications"), null)?.toSet() ?: NOTIFICATIONS

    fun saveNotifications(values: Set<String>) {
        prefs.edit().putStringSet(key("notifications"), HashSet(values.intersect(NOTIFICATIONS))).apply()
    }
    fun locale(): String = prefs.getString(key("locale"), "vi")?.takeIf { it == "vi" || it == "en" } ?: "vi"
    fun setLocale(locale: String) {
        if (locale in setOf("vi", "en")) prefs.edit().putString(key("locale"), locale).apply()
    }

    companion object {
        val INTERESTS = setOf("beach", "nature", "food", "culture")
        val NOTIFICATIONS = setOf("trip_reminders", "itinerary_updates", "recommendations")
    }
}
