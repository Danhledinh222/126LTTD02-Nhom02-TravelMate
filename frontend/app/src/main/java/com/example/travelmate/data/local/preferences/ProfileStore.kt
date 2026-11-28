package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.data.repository.ProfileRepository

/** Adapter tương thích chuyển tiếp toàn bộ thao tác hồ sơ cá nhân sang ProfileRepository trên Room. */
class ProfileStore(context: Context) {
    private val repository = ProfileRepository.from(context)

    fun name(): String = repository.name()
    fun email(): String = repository.email()
    fun location(): String = repository.location()
    fun avatarUri(): String? = repository.avatarUri()

    fun saveProfile(name: String, location: String, avatarUri: String?): Boolean =
        repository.saveProfile(name, location, avatarUri)

    fun interests(): Set<String> = repository.interests()
    fun saveInterests(values: Set<String>) = repository.saveInterests(values)

    fun notifications(): Set<String> = repository.notifications()
    fun saveNotifications(values: Set<String>) = repository.saveNotifications(values)

    fun locale(): String = repository.locale()
    fun setLocale(locale: String) = repository.setLocale(locale)

    companion object {
        val INTERESTS = ProfileRepository.INTERESTS
        val NOTIFICATIONS = ProfileRepository.NOTIFICATIONS
    }
}
