package com.example.travelmate.weather.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import com.example.travelmate.weather.model.WeatherLocation

/** Khung hiển thị thông tin thời tiết tích hợp cho điểm đến. */
class WeatherPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    fun configure(location: WeatherLocation?, date: String? = null) {
        // Cấu hình thông tin thời tiết cho địa điểm
    }
}
