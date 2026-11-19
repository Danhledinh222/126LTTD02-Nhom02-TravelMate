package com.example.travelmate.explore.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity

/** Màn hình tìm kiếm và khám phá trải nghiệm du lịch. */
class DiscoveryActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CATEGORY = "extra_category"
        const val EXTRA_QUERY = "extra_query"
        const val EXTRA_ALL_CATEGORIES = "extra_all_categories"
        const val EXTRA_OPEN_FILTERS = "extra_open_filters"

        fun intent(context: Context, categoryIndex: Int, query: String = ""): Intent {
            return Intent(context, DiscoveryActivity::class.java).apply {
                putExtra(EXTRA_CATEGORY, categoryIndex)
                putExtra(EXTRA_QUERY, query)
            }
        }
    }
}
