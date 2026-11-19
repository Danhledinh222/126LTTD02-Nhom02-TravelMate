package com.example.travelmate.explore.ui

import com.example.travelmate.R
import com.example.travelmate.explore.model.DiscoveryFilters
import com.example.travelmate.explore.model.DiscoverySort
import android.os.Bundle

/** Chỉ chứa giá trị điều khiển chưa lưu; khôi phục bản nháp này không áp dụng bộ lọc lên kết quả. */
internal data class DiscoveryFilterDialogDraft(
    var sortId: Int,
    var costId: Int,
    var ratingId: Int,
    val tags: MutableSet<Int>
) {
    fun toBundle() = Bundle().apply {
        putBoolean("open", true)
        putInt("sort_id", sortId)
        putInt("cost_id", costId)
        putInt("rating_id", ratingId)
        putIntArray("tags", tags.toIntArray())
    }

    fun appliedFilters(allCategories: Boolean) = DiscoveryFilters(
        tags = if (allCategories) emptySet() else tags.toSet(),
        sort = when (sortId) {
            R.id.sort_rating -> DiscoverySort.RATING
            R.id.sort_cost -> DiscoverySort.COST_ASCENDING
            else -> DiscoverySort.RECOMMENDED
        },
        maxCostVnd = when (costId) {
            R.id.cost_150k -> 150_000L
            R.id.cost_300k -> 300_000L
            else -> null
        },
        freeOnly = costId == R.id.cost_free,
        minRating = when (ratingId) {
            R.id.rating_48 -> 4.8
            R.id.rating_47 -> 4.7
            else -> null
        }
    )

    companion object {
        fun fromFilters(filters: DiscoveryFilters) = DiscoveryFilterDialogDraft(
            sortId = when (filters.sort) {
                DiscoverySort.RECOMMENDED -> R.id.sort_recommended
                DiscoverySort.RATING -> R.id.sort_rating
                DiscoverySort.COST_ASCENDING -> R.id.sort_cost
            },
            costId = when {
                filters.freeOnly -> R.id.cost_free
                filters.maxCostVnd == 150_000L -> R.id.cost_150k
                filters.maxCostVnd == 300_000L -> R.id.cost_300k
                else -> R.id.cost_any
            },
            ratingId = when (filters.minRating) {
                4.8 -> R.id.rating_48
                4.7 -> R.id.rating_47
                else -> R.id.rating_any
            },
            tags = filters.tags.toMutableSet()
        )

        fun fromBundle(bundle: Bundle?): DiscoveryFilterDialogDraft? {
            if (bundle?.getBoolean("open") != true) return null
            return DiscoveryFilterDialogDraft(
                sortId = bundle.getInt("sort_id", R.id.sort_recommended)
                    .takeIf { it in setOf(R.id.sort_recommended, R.id.sort_rating, R.id.sort_cost) }
                    ?: R.id.sort_recommended,
                costId = bundle.getInt("cost_id", R.id.cost_any)
                    .takeIf { it in setOf(R.id.cost_any, R.id.cost_free, R.id.cost_150k, R.id.cost_300k) }
                    ?: R.id.cost_any,
                ratingId = bundle.getInt("rating_id", R.id.rating_any)
                    .takeIf { it in setOf(R.id.rating_any, R.id.rating_47, R.id.rating_48) }
                    ?: R.id.rating_any,
                tags = (bundle.getIntArray("tags") ?: intArrayOf()).toMutableSet()
            )
        }
    }
}
