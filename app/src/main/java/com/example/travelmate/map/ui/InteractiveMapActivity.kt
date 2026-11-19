package com.example.travelmate.map.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity

/** Màn hình bản đồ tương tác hiển thị các địa điểm theo khu vực. */
class InteractiveMapActivity : AppCompatActivity() {
    companion object {
        fun areaIntent(context: Context, areaId: String): Intent {
            return Intent(context, InteractiveMapActivity::class.java).apply {
                putExtra("area_id", areaId)
            }
        }
        fun placeIntent(context: Context, placeId: String): Intent {
            return Intent(context, InteractiveMapActivity::class.java).apply {
                putExtra("place_id", placeId)
            }
        }
    }
}
