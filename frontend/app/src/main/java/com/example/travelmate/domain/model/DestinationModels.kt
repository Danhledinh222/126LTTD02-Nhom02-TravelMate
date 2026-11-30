package com.example.travelmate.domain.model

import com.example.travelmate.domain.model.DestinationReview

data class DestinationSuggestion(
    val title: String,
    val subtitle: String,
    val image: Int,
    val destinationId: String? = null,
    val description: String = ""
)

data class DestinationSpec(
    val id: String,
    val name: String,
    val regionBadge: String,
    val image: Int,
    val highlights: String,
    val rating: String,
    val match: String,
    val description: String,
    val time: String,
    val duration: String,
    val budget: String,
    val locationArea: String,
    val locationTitle: String,
    val locationSubtitle: String,
    val mapArea: String,
    val mapFeature: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val reviewCount: Int,
    val reviews: List<DestinationReview>,
    val suggestions: List<DestinationSuggestion>,
    val heroRating: String = rating,
    val category: String = "",
    val areaId: String? = null,
    // Regional display pins are not stop coordinates. Only trusted place records set this.
    internal val hasExplicitCoordinates: Boolean = false
)
