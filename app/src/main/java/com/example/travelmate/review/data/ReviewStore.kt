package com.example.travelmate.review.data
import com.example.travelmate.destination.data.destinationSpec

import com.example.travelmate.R
import com.example.travelmate.destination.ui.DestinationDetailActivity
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import com.example.travelmate.review.model.DestinationReview

/** Các đánh giá cộng đồng mẫu và một đánh giá có thể chỉnh sửa chỉ được lưu trên thiết bị này. */
class ReviewStore(private val context: Context, destinationId: String = "da_nang") {
    private val destination = destinationSpec(context, destinationId)
    private val id = destinationId
    private val textKey = "user_review_text_$id"
    private val starsKey = "user_review_stars_$id"
    private val timeKey = "user_review_time_$id"
    private val prefs = context.getSharedPreferences(DestinationDetailActivity.PREFS_NAME, Context.MODE_PRIVATE)

    fun ownReview(): DestinationReview? {
        val text = prefs.getString(textKey, null)?.trim().orEmpty()
        val stars = prefs.getInt(starsKey, 0)
        if (text.isEmpty() || stars !in 1..5) return null
        val timestamp = prefs.getLong(timeKey, 0)
        val date = if (timestamp > 0) SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")).format(Date(timestamp))
            else context.getString(R.string.review_local_date)
        return DestinationReview(context.getString(R.string.review_you), "M", stars, text, date, true)
    }

    fun save(stars: Int, text: String) {
        require(stars in 1..5 && text.isNotBlank())
        prefs.edit()
            .putInt(starsKey, stars)
            .putString(textKey, text.trim())
            .putLong(timeKey, System.currentTimeMillis())
            .apply()
    }

    fun reviews(): List<DestinationReview> = listOfNotNull(ownReview()) + (destination?.reviews.orEmpty())
}
