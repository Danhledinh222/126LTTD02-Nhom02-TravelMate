package com.example.travelmate.weather.model

data class WeatherLocation(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val isArea: Boolean = false,
    val scopeNote: String = ""
) {
    fun hasValidCoordinates(): Boolean = validWeatherCoordinates(latitude, longitude)
}

fun validWeatherCoordinates(lat: Double?, lon: Double?): Boolean =
    lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0
