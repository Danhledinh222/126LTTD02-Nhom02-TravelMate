package com.example.travelmate.domain.model

data class TravelPlace(
    val id: String,
    val title: String,
    val subtitle: String,
    val image: Int,
    val categoryId: Int,
    val imageUrl: String? = null
)

