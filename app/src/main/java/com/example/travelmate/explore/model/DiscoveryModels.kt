package com.example.travelmate.explore.model

data class DiscoveryPlace(
    val id: String, val name: String, val price: String, val location: String,
    val type: String, val rating: String, val image: Int, val match: String,
    val tags: Set<Int>, val latitude: Double?, val longitude: Double?, val description: String
)

data class DiscoveryExperience(
    val title: String, val subtitle: String, val icon: Int, val description: String,
    val filter: Int = -1, val query: String = ""
)

data class DiscoveryCategory(
    val index: Int, val title: String, val description: String, val searchHint: String,
    val icon: Int, val filters: List<String>, val places: List<DiscoveryPlace>,
    val experiences: List<DiscoveryExperience>, val tip: String
)

enum class DiscoverySort { RECOMMENDED, RATING, COST_ASCENDING }

/** Các thẻ chỉ áp dụng trong từng danh mục. Ở chế độ mọi danh mục, chỉ áp dụng ràng buộc chung. */
data class DiscoveryFilters(
    val tags: Set<Int> = emptySet(),
    val sort: DiscoverySort = DiscoverySort.RECOMMENDED,
    val maxCostVnd: Long? = null,
    val freeOnly: Boolean = false,
    val minRating: Double? = null
)

