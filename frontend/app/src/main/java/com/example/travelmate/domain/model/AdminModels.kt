package com.example.travelmate.domain.model

data class AdminDestination(
    val id: String,
    var name: String,
    var city: String,
    var category: String,
    var rating: Double,
    var price: Long,
    var isFeaturedHome: Boolean,
    var description: String,
    var address: String = "",
    var latitude: Double? = null,
    var longitude: Double? = null,
    var imageRes: Int = 0
)

data class AdminCategory(
    val id: String,
    var name: String,
    var iconType: String,
    var destinationCount: Int = 0
)

data class AdminUser(
    val id: String,
    var name: String,
    var email: String,
    var phone: String = "",
    var role: String = "Người dùng", // "Người dùng" hoặc "Quản trị viên"
    var status: String = "Hoạt động", // "Hoạt động" hoặc "Đã khóa"
    val createdAt: String = "12/09/2026",
    val avatarLetters: String = ""
)

data class AdminReview(
    val id: String,
    val authorName: String,
    val date: String,
    val destinationName: String,
    val rating: Int,
    var content: String,
    var status: String = "Hợp lệ", // "Hợp lệ", "Bị báo cáo", "Đã ẩn"
    var reportReason: String? = null
)
