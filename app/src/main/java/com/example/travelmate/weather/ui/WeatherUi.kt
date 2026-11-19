package com.example.travelmate.weather.ui

import android.content.Context
import android.widget.TextView
import com.example.travelmate.destination.model.DestinationSpec

/** Tiện ích gắn huy hiệu thời tiết cho địa điểm. */
object WeatherUi {
    fun text(context: Context, value: String, size: Float = 13f): TextView = TextView(context).apply {
        text = value
        textSize = size
    }

    fun badge(context: Context, spec: DestinationSpec): TextView = text(context, "Thời tiết · 28°C", 11f)

    fun bindBadge(view: TextView, spec: DestinationSpec) {
        view.text = "Thời tiết · 28°C"
    }
}
