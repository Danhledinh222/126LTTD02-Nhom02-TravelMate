package com.example.travelmate.journal.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity

/** Màn hình soạn thảo nhật ký hành trình. */
class JournalEditActivity : AppCompatActivity() {
    companion object {
        fun intent(
            context: Context,
            tripId: String,
            entryId: String? = null,
            initialDate: String? = null,
            initialTitle: String? = null,
            stopId: String? = null
        ): Intent {
            return Intent(context, JournalEditActivity::class.java).apply {
                putExtra("trip_id", tripId)
                putExtra("entry_id", entryId)
                putExtra("initial_date", initialDate)
                putExtra("initial_title", initialTitle)
                putExtra("stop_id", stopId)
            }
        }
    }
}
