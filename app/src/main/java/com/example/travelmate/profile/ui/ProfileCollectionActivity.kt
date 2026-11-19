package com.example.travelmate.profile.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity

/** Màn hình bộ sưu tập địa điểm và lịch trình của hồ sơ cá nhân. */
class ProfileCollectionActivity : AppCompatActivity() {
    companion object {
        fun intent(context: Context, page: String): Intent =
            Intent(context, ProfileCollectionActivity::class.java).putExtra("profile_collection_page", page)
    }
}
