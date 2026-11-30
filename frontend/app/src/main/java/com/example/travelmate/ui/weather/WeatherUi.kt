package com.example.travelmate.ui.weather
import com.example.travelmate.domain.model.DestinationSpec

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.data.local.seed.*
import com.example.travelmate.data.remote.weather.*
import com.example.travelmate.data.repository.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.domain.logic.*

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.example.travelmate.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** Chỉ dùng để hiển thị. Không chứa khóa API, không thay đổi địa điểm hay chỉnh sửa lịch trình theo thời tiết. */
object WeatherUi {
    const val INK = 0xFF173C3A.toInt()
    const val MUTED = 0xFF597572.toInt()
    const val TEAL = 0xFF087E80.toInt()
    const val PALE = 0xFFEAF6F3.toInt()
    const val BORDER = 0xFFD2E8E2.toInt()
    const val AMBER = 0xFF885512.toInt()

    fun dp(context: Context, value: Int) = (context.resources.displayMetrics.density * value + .5f).toInt()
    fun background(context: Context, color: Int = PALE, radius: Int = 16, border: Boolean = false) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(context, radius).toFloat()
        if (border) setStroke(dp(context, 1), BORDER)
    }

    fun text(context: Context, value: String, size: Float = 13f, bold: Boolean = false, color: Int = INK) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = ResourcesCompat.getFont(context, if (bold) R.font.inter_bold else R.font.inter_regular)
            ?: Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding = false
        setLineSpacing(dp(context, 3).toFloat(), 1f)
    }

    fun badge(context: Context, spec: DestinationSpec): TextView = text(context, "", 11f).also { bindBadge(it, spec) }

    fun bindBadge(view: TextView, spec: DestinationSpec) {
        bindLocationBadge(view, WeatherLocations.forSpec(spec))
    }

    fun bindBadge(view: TextView, place: CatalogPlace) {
        bindLocationBadge(view, WeatherLocations.forCatalogPlace(place))
    }

    private fun bindLocationBadge(view: TextView, location: WeatherLocation?) {
        (view.getTag(R.id.weather_view_binding) as? BadgeBinding)?.dispose()
        view.textSize = 11f
        view.setTextColor(TEAL)
        view.typeface = ResourcesCompat.getFont(view.context, R.font.inter_medium)
        view.includeFontPadding = false
        view.background = background(view.context, radius = 8)
        view.setPadding(dp(view.context, 7), dp(view.context, 6), dp(view.context, 7), dp(view.context, 6))
        val binding = BadgeBinding(view, location)
        view.setTag(R.id.weather_view_binding, binding)
        view.addOnAttachStateChangeListener(binding)
        if (view.isAttachedToWindow) binding.start() else binding.loading()
    }

    private class BadgeBinding(val view: TextView, val location: WeatherLocation?) : View.OnAttachStateChangeListener {
        var request: WeatherRequest? = null
        fun loading() { view.text = if (location == null) "Thời tiết · Chưa rõ khu vực" else "Thời tiết · Đang tải…" }
        fun start() {
            request?.cancel()
            loading()
            val place = location ?: return
            request = WeatherRepository.get(view.context).load(place) { result ->
                val snapshot = when (result) {
                    is WeatherResult.Success -> result.snapshot
                    is WeatherResult.Failure -> result.cached
                }
                val current = snapshot?.current
                if (current != null) {
                    val temperature = degrees(current.temp)
                    val label = condition(current.conditionId, current.description)
                    view.text = "$temperature · $label${if (snapshot.stale) " · Đã lưu" else ""}${if (place.isArea) "\nKhu vực ${place.label}" else ""}"
                    view.contentDescription = "Thời tiết hiện tại ${place.label}: ${view.text}. Nguồn OpenWeather. ${updated(snapshot)}"
                } else {
                    view.text = "Thời tiết · Tạm chưa có dữ liệu"
                    view.contentDescription = "Chưa tải được thời tiết ${place.label}. Thông tin địa điểm vẫn khả dụng."
                }
            }
        }
        fun dispose() { request?.cancel(); view.removeOnAttachStateChangeListener(this) }
        override fun onViewAttachedToWindow(v: View) = start()
        override fun onViewDetachedFromWindow(v: View) { request?.cancel(); request = null }
    }

    fun degrees(value: Double?) = value?.takeIf { it.isFinite() }?.let { "${it.roundToInt()}°C" } ?: "—"
    fun number(value: Double?, suffix: String) = value?.takeIf { it.isFinite() }?.let { "${it.roundToInt()}$suffix" } ?: "—"
    fun condition(code: Int?, fallback: String = ""): String = when (code) {
        in 200..299 -> "Dông"
        in 300..399 -> "Mưa phùn"
        in 500..599 -> "Mưa"
        in 600..699 -> "Tuyết"
        701, 711, 721, 741 -> "Sương mù"
        in 700..799 -> "Tầm nhìn hạn chế"
        800 -> "Trời quang"
        801 -> "Ít mây"
        802 -> "Mây rải rác"
        803, 804 -> "Nhiều mây"
        else -> fallback.replaceFirstChar { it.uppercase() }.ifBlank { "Chưa rõ trạng thái" }
    }

    fun time(epoch: Long, offset: Int, pattern: String = "HH:mm"): String = SimpleDateFormat(pattern, Locale.forLanguageTag("vi-VN")).apply {
        timeZone = TimeZone.getTimeZone("GMT").apply { rawOffset = offset * 1000 }
    }.format(Date(epoch * 1000))

    fun updated(snapshot: WeatherSnapshot): String {
        val offset = snapshot.current?.timezoneOffset ?: snapshot.forecast.firstOrNull()?.timezoneOffset ?: 25200
        val stamp = time(snapshot.fetchedAt / 1000, offset, "HH:mm dd/MM")
        return if (snapshot.stale) "Dữ liệu đã lưu · $stamp (có thể đã cũ)" else "Cập nhật $stamp"
    }

    fun advice(condition: Int?, rain: Double? = null, wind: Double? = null): String = when {
        condition in 200..299 -> "Có dự báo dông. Kiểm tra cảnh báo địa phương trước hoạt động ngoài trời."
        (rain != null && rain >= 60) || condition in 300..599 -> "Mang theo áo mưa; cân nhắc hoạt động trong nhà nếu trời mưa."
        wind != null && wind >= 30 -> "Gió khá mạnh. Kiểm tra hướng dẫn tại điểm đến trước khi đi."
        else -> "Dự báo có thể thay đổi. Kiểm tra lại gần giờ khởi hành."
    }
}
