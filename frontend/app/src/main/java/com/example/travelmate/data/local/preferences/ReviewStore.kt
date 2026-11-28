package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.domain.model.DestinationReview

/**
 * Bộ chuyển đổi tương thích cho đánh giá địa điểm; dữ liệu hiện được lưu qua [ReviewRepository] (Room).
 */
class ReviewStore(context: Context, private val destinationId: String = "da_nang") {
    private val repository = ReviewRepository.from(context.applicationContext)

    fun ownReview(): DestinationReview? = repository.ownReview(destinationId)

    fun save(stars: Int, text: String) {
        repository.save(destinationId, stars, text)
    }

    fun reviews(): List<DestinationReview> = repository.reviews(destinationId)
}
