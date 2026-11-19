package com.example.travelmate.destination.model

/** Đặc tả thông tin cơ bản của điểm đến du lịch. */
data class DestinationSpec(
    val id: String,
    val name: String,
    val rating: String = "4.9",
    val description: String = ""
)
