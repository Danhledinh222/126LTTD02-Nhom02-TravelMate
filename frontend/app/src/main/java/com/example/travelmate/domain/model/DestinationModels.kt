package com.example.travelmate.domain.model

import java.io.Serializable

/** Display data for a recorded local place or an explicit stop snapshot, never a public catalog fallback. */
data class DestinationSpec(
    val id: String,
    val name: String,
    val regionBadge: String = "",
    val image: Int = 0,
    val highlights: String = "",
    val description: String = "",
    val time: String = "",
    val budget: String = "",
    val locationArea: String = "",
    val locationTitle: String = "",
    val locationSubtitle: String = "",
    val mapArea: String = "",
    val mapFeature: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val category: String = "",
    val areaId: String? = null,
    val imageUrl: String? = null,
    internal val hasExplicitCoordinates: Boolean = false
) : Serializable
