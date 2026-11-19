package com.example.travelmate.explore.repository

import com.example.travelmate.explore.data.DiscoveryCatalog
import com.example.travelmate.explore.model.DiscoveryPlace
import android.content.Context

/** Các mục yêu thích của Explore được lưu và dùng chung với phần khám phá và chi tiết địa điểm. */
class ExploreRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("discovery_preferences", Context.MODE_PRIVATE)

    val places: List<DiscoveryPlace> = DiscoveryCatalog.categories.flatMap { it.places }.distinctBy { it.id }

    fun isSaved(id: String): Boolean = prefs.getBoolean("place_$id", false)

    fun toggleSaved(id: String): Boolean = (!isSaved(id)).also { prefs.edit().putBoolean("place_$id", it).apply() }

    fun categoryFor(query: String, selectedCategory: Int): Int =
        DiscoveryCatalog.inferCategory(query, selectedCategory)
}
