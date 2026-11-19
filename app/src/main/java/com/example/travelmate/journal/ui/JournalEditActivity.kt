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
            returnToTrip: Boolean = false,
            initialDate: String? = null,
            initialTitle: String? = null,
            stopId: String? = null
        ): Intent {
            return Intent(context, JournalEditActivity::class.java).apply {
                putExtra("trip_id", tripId)
                if (entryId != null) putExtra("entry_id", entryId)
                putExtra("return_to_trip", returnToTrip)
                if (initialDate != null) putExtra("initial_date", initialDate)
                if (initialTitle != null) putExtra("initial_title", initialTitle)
                if (stopId != null) putExtra("stop_id", stopId)
            }
        }
    }
}
