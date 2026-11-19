package com.example.travelmate.review.model

data class DestinationReview(
    val author: String,
    val initials: String,
    val stars: Int,
    val text: String,
    val dateLabel: String,
    val own: Boolean = false
)

