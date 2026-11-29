package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.R
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.DestinationReviewEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.domain.model.DestinationSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Kho đánh giá cá nhân và cộng đồng theo từng địa điểm, lưu đánh giá cá nhân trong Room. */
class ReviewRepository(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val destinationRepository: DestinationRepository,
    private val tripRepository: TripRepository
) {
    private val appContext = context.applicationContext
    private val reviewDao = database.destinationReviewDao()

    fun ownReview(destinationId: String): DestinationReview? {
        if (destinationId.isBlank()) return null
        return withReviews {
            reviewDao.find(destinationId)?.let(::toDomain)
        }
    }

    fun save(destinationId: String, stars: Int, text: String) {
        val trimmed = text.trim()
        require(destinationId.isNotBlank() && stars in 1..5 && trimmed.isNotEmpty())
        withReviews {
            reviewDao.upsert(
                DestinationReviewEntity(
                    destinationId = destinationId,
                    stars = stars,
                    text = trimmed,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
    }

    fun reviews(destinationId: String): List<DestinationReview> {
        val destination = destinationRepository.getDestination(destinationId)
        return listOfNotNull(ownReview(destinationId)) + destination?.reviews.orEmpty()
    }

    fun ownReviews(): List<Pair<DestinationSpec, DestinationReview>> {
        val byId = withReviews {
            reviewDao.getAll().mapNotNull { entity ->
                toDomain(entity)?.let { entity.destinationId to it }
            }.toMap()
        }
        return destinationRepository.allDestinationSpecs().mapNotNull { spec ->
            byId[spec.id]?.let { spec to it }
        }
    }

    private fun toDomain(entity: DestinationReviewEntity): DestinationReview? {
        val text = entity.text.trim()
        if (text.isEmpty() || entity.stars !in 1..5) return null
        val date = if (entity.timestamp > 0L) {
            SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")).format(Date(entity.timestamp))
        } else {
            appContext.getString(R.string.review_local_date)
        }
        return DestinationReview(
            author = appContext.getString(R.string.review_you),
            initials = "M",
            stars = entity.stars,
            text = text,
            dateLabel = date,
            own = true
        )
    }

    private fun <T> withReviews(block: () -> T): T = tripRepository.runOnIo {
        legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.DESTINATION_REVIEWS)
        block()
    }

    companion object {
        fun from(context: Context): ReviewRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.reviewRepository
            val database = TravelMateDatabase.getInstance(appContext)
            return ReviewRepository(
                context = appContext,
                database = database,
                legacyImporter = LegacyPreferencesImporter(appContext, database),
                destinationRepository = DestinationRepository.from(appContext),
                tripRepository = TripRepository.from(appContext)
            )
        }
    }
}
