package com.example.travelmate.weather.model

fun validWeatherCoordinates(lat: Double?, lon: Double?): Boolean =
    lat != null && lon != null && lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

data class WeatherLocation(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val isCity: Boolean = false,
    val scopeNote: String? = null
)
