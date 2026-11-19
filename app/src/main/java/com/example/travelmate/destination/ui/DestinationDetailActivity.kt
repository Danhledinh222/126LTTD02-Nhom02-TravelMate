package com.example.travelmate.destination.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity

/** Màn hình chi tiết điểm đến du lịch. */
class DestinationDetailActivity : AppCompatActivity() {
    companion object {
        const val PREFS_NAME = "destination_detail"
        const val EXTRA_DESTINATION = "destination_id"
        fun intent(context: Context, id: String): Intent {
            return Intent(context, DestinationDetailActivity::class.java).apply {
                putExtra(EXTRA_DESTINATION, id)
            }
        }
    }
}
