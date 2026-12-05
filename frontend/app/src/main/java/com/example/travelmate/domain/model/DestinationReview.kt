package com.example.travelmate.domain.model

data class DestinationReview(
    val author: String,
    val initials: String,
    val stars: Int,
    val text: String,
    val dateLabel: String,
    val own: Boolean = false,
    // Opaque, short-lived, report-only handle on public rows; never saved in Room or view state.
    val reportRef: String? = null
)

