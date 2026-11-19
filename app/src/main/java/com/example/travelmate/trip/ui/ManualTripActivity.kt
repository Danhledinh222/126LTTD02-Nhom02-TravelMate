package com.example.travelmate.trip.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity

/** Màn hình tạo và chỉnh sửa lịch trình thủ công. */
class ManualTripActivity : AppCompatActivity() {
    companion object {
        fun intentForPlace(context: Context, placeId: String, areaId: String?): Intent {
            return Intent(context, ManualTripActivity::class.java).apply {
                putExtra("place_id", placeId)
                putExtra("area_id", areaId)
            }
        }
    }
}
