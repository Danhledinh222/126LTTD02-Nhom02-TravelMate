package com.example.travelmate.weather.ui

import android.widget.TextView
import com.example.travelmate.destination.model.DestinationSpec

/** Tiện ích gắn huy hiệu thời tiết cho địa điểm. */
object WeatherUi {
    fun bindBadge(view: TextView, spec: DestinationSpec) {
        view.text = "Thời tiết · 28°C"
    }
}
