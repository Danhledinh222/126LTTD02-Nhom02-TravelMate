package com.example.travelmate.journal.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity

/** Màn hình xem bài viết nhật ký hành trình. */
class TripJournalActivity : AppCompatActivity() {
    companion object {
        fun intent(context: Context, tripId: String, entryId: String? = null): Intent {
            return Intent(context, TripJournalActivity::class.java).apply {
                putExtra("trip_id", tripId)
                if (entryId != null) putExtra("entry_id", entryId)
            }
        }
    }
}
