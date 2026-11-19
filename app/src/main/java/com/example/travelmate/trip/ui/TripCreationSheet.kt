package com.example.travelmate.trip.ui

import android.content.Context
import androidx.appcompat.app.AppCompatActivity

/** Bảng chọn phương thức tạo chuyến đi mới. */
object TripCreationSheet {
    fun show(context: Context, onDismiss: (() -> Unit)? = null) {
        (context as? AppCompatActivity)?.let { show(it, onDismiss) }
    }

    fun show(activity: AppCompatActivity, onDismiss: (() -> Unit)? = null) {
    }
}
