package com.example.travelmate.explore.data

import com.example.travelmate.explore.model.DiscoveryCategory

/** Danh mục các mục khám phá và suy luận sở thích người dùng. */
object DiscoveryCatalog {
    fun inferCategory(query: String, fallback: Int = 0): Int = fallback
    fun category(index: Int): DiscoveryCategory = DiscoveryCategory(index = index, title = "")
}
