package com.example.travelmate.ui.weather

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.data.local.seed.*
import com.example.travelmate.data.remote.weather.*
import com.example.travelmate.data.repository.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.domain.logic.*

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.travelmate.R

/** Thẻ dùng chung cho thời tiết hiện tại/chi tiết và lịch trình theo đúng ngày. Yêu cầu chỉ tồn tại khi view còn được gắn. */
class WeatherPanelView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private var location: WeatherLocation? = null
    private var date: String? = null
    private var request: WeatherRequest? = null
    private var configured = false
    /** Nội dung mở rộng chỉ nằm trong bảng chi tiết có thể khôi phục. */
    internal var expanded = false
        set(value) {
            field = value
            isClickable = !value
            isFocusable = !value
            foreground = if (value) null else foreground
            if (value) setPadding(dp(16), dp(16), dp(16), dp(4))
        }
    init {
        orientation = VERTICAL
        background = WeatherUi.background(context, border = true)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        minimumHeight = dp(48)
        isFocusable = true
        val typed = android.util.TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, typed, true)
        if (typed.resourceId != 0) foreground = context.getDrawable(typed.resourceId)
        setOnClickListener { if (!expanded) WeatherDetailSheet.show(context, location, date) }
    }

    fun configure(location: WeatherLocation?, date: String? = null) {
        request?.cancel()
        this.location = location
        this.date = date
        configured = true
        loading()
        if (isAttachedToWindow) load()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (configured) load() }
    override fun onDetachedFromWindow() { request?.cancel(); request = null; super.onDetachedFromWindow() }

    private fun base() {
        removeAllViews()
        val heading = row()
        heading.addView(label(if (date == null) "THỜI TIẾT HIỆN TẠI" else "THỜI TIẾT NGÀY GHÉ", 11f, true, WeatherUi.TEAL), LayoutParams(0, -2, 1f))
        heading.addView(label("OpenWeather", 10f, false, WeatherUi.MUTED))
        addView(heading)
        gap(6)
        date?.let { addView(label(weatherDisplayDate(it), 12f, true)); gap(4) }
        location?.let {
            addView(label(if (it.isArea) "Khu vực ${it.label}" else it.label, 12f, true))
            if (it.scopeNote.isNotBlank()) {
                gap(4)
                addView(label(it.scopeNote, 11f, color = WeatherUi.MUTED))
            }
        }
        gap(12)
    }

    private fun loading() {
        if (!expanded) {
            summary("Đang cập nhật thời tiết…", scope())
            return
        }
        base()
        addView(label("Đang cập nhật thời tiết…", 14f, color = WeatherUi.MUTED))
        gap(16)
    }

    private fun load(forceRefresh: Boolean = false) {
        request?.cancel()
        val place = location
        if (place == null) {
            empty("Chưa xác định khu vực thời tiết", "Địa điểm chưa có vị trí hoặc khu vực phù hợp. Bạn vẫn có thể xem và chỉnh lịch trình.", false)
            return
        }
        // Chỉ xác định có dữ liệu sau khi tải, dựa vào ngày của nhà cung cấp và các khung dự báo thực có.
        // Giới hạn +5 ngày theo đồng hồ thiết bị có thể mâu thuẫn với phản hồi lưu cache hoặc thời điểm qua nửa đêm ở địa phương.
        loading()
        val repository = WeatherRepository.get(context)
        request = if (forceRefresh) repository.refresh(place) { displayResult(it) }
            else repository.load(place) { displayResult(it) }
    }

    private fun scope(): String = location?.let {
        (if (it.isArea) "Khu vực ${it.label}" else it.label) +
            if (it.scopeNote.isNotBlank()) " · ${it.scopeNote}" else ""
    } ?: ""

    private fun summary(headline: String, subline: String, iconId: Int? = null, night: Boolean = false, badgeText: String? = null, actionText: String = "Chi tiết ›") {
        removeAllViews()
        contentDescription = null
        val row = row()
        if (iconId != null) {
            row.addView(WeatherIconView(context).apply {
                conditionId = iconId
                this.night = night
            }, LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) })
        }
        val texts = LinearLayout(context).apply { orientation = VERTICAL }
        texts.addView(label(headline + (badgeText?.let { " · $it" } ?: ""), 14f, true))
        val datedSubline = listOfNotNull(date?.let(::weatherDisplayDate), subline.takeIf { it.isNotBlank() }).joinToString(" · ")
        if (datedSubline.isNotBlank()) {
            texts.addView(label(datedSubline, 11f, color = WeatherUi.MUTED))
        }
        row.addView(texts, LayoutParams(0, -2, 1f))
        if (actionText.isNotBlank()) {
            row.addView(label(actionText, 12f, true, WeatherUi.TEAL).apply {
                setPadding(dp(6), dp(4), dp(2), dp(4))
            })
        }
        addView(row)
    }

    internal fun displayResult(result: WeatherResult) {
        val snapshot = when (result) {
            is WeatherResult.Success -> result.snapshot
            is WeatherResult.Failure -> result.cached
        }
        if (snapshot == null) {
            empty("Chưa tải được thời tiết", (result as? WeatherResult.Failure)?.message
                ?: "Kiểm tra kết nối mạng và thử lại. Thông tin địa điểm vẫn khả dụng.", true)
            return
        }
        if (date == null) renderCurrent(snapshot) else renderDay(snapshot, date!!)
    }

    private fun renderCurrent(snapshot: WeatherSnapshot) {
        val current = snapshot.current
        if (current == null) {
            empty("Chưa có thời tiết hiện tại", "Dữ liệu hiện tại tạm thời không khả dụng. Vui lòng thử lại sau.", true)
            return
        }
        if (!expanded) {
            summary("${WeatherUi.degrees(current.temp)} · ${WeatherUi.condition(current.conditionId, current.description)}",
                "Hiện tại · ${scope()} · OpenWeather", current.conditionId, current.icon.endsWith("n"),
                if (snapshot.stale) "Dữ liệu đã lưu" else null)
            return
        }
        base()
        headline(current.conditionId, WeatherUi.degrees(current.temp), WeatherUi.condition(current.conditionId, current.description), night = current.icon.endsWith("n"))
        gap(10)
        addView(label("Cảm nhận ${WeatherUi.degrees(current.feelsLike)}  ·  Độ ẩm ${current.humidity?.let { "$it%" } ?: "—"}", 12f, color = WeatherUi.MUTED))
        gap(4)
        addView(label("Gió ${WeatherUi.number(current.windKmh, " km/h")}  ·  Quan trắc ${WeatherUi.time(current.observedAt, current.timezoneOffset, "HH:mm dd/MM")}", 12f, color = WeatherUi.MUTED))
        val upcoming = snapshot.forecast.filter { it.epochSeconds >= System.currentTimeMillis() / 1000 }.take(8)
        if (upcoming.isNotEmpty()) {
            gap(16)
            addView(label("Dự báo mỗi 3 giờ", 12f, true))
            gap(8)
            slots(upcoming)
        } else if (snapshot.forecastUnavailable) {
            gap(10)
            addView(label("Dự báo tạm thời chưa tải được.", 12f, color = WeatherUi.MUTED))
        }
        advice(WeatherUi.advice(current.conditionId, wind = current.windKmh))
        footer(snapshot)
    }

    private fun renderDay(snapshot: WeatherSnapshot, selectedDate: String) {
        val availability = snapshot.dateAvailability(selectedDate)
        val daily = availability.daily
        if (daily == null) {
            val range = if (availability.firstDate != null && availability.lastDate != null)
                "Các mốc trong phản hồi: ${weatherDisplayDate(availability.firstDate)} – ${weatherDisplayDate(availability.lastDate)}. " else ""
            val (title, explanation) = when (availability.status) {
                WeatherDateStatus.NO_REMAINING_TODAY -> "Hết mốc dự báo hôm nay" to
                    "Phản hồi không còn mốc dự báo cho ${weatherDisplayDate(selectedDate)}. OpenWeather cập nhật các mốc tương lai mỗi 3 giờ, không cung cấp lại các mốc đã qua như dữ liệu lịch sử. "
                WeatherDateStatus.PAST -> "Không có dự báo cho ngày đã qua" to
                    "Ngày đã chọn nằm trước ngày quan trắc trong phản hồi. OpenWeather cung cấp dự báo tương lai mỗi 3 giờ, không phải dữ liệu thời tiết lịch sử. "
                WeatherDateStatus.BEYOND_RANGE -> "Chưa có dự báo cho ngày này" to
                    "Dự báo chỉ có trong khoảng 5 ngày tới; ngày đã chọn nằm sau mốc cuối trong phản hồi. Hãy xem lại gần ngày khởi hành. "
                WeatherDateStatus.FORECAST_UNAVAILABLE -> "Chưa tải được dự báo" to
                    "Không thể tải dự báo 5 ngày. Thử lại khi kết nối ổn định. "
                else -> "Không có mốc dự báo cho ngày này" to
                    "Phản hồi không có mốc cho ngày đã chọn; chưa đủ dữ liệu để xác định đây là ngày đã qua hay đã hết mốc hôm nay. "
            }
            empty(title, explanation + range + "Không dùng thời tiết hiện tại thay cho dự báo ngày đã chọn.",
                availability.status == WeatherDateStatus.FORECAST_UNAVAILABLE,
                if (snapshot.stale) "Dữ liệu đã lưu" else null)
            if (expanded) {
                gap(6)
                addView(label(WeatherUi.updated(snapshot), 10f, color = if (snapshot.stale) WeatherUi.AMBER else WeatherUi.MUTED))
            }
            return
        }
        val representative = daily.slots.minByOrNull { kotlin.math.abs(WeatherUi.time(it.epochSeconds, it.timezoneOffset).substringBefore(':').toInt() - 12) }!!
        if (!expanded) {
            summary("${WeatherUi.degrees(daily.min)} – ${WeatherUi.degrees(daily.max)} · ${WeatherUi.condition(representative.conditionId, representative.description)}",
                "Mốc 3 giờ · Mưa tối đa ${WeatherUi.number(daily.maxRainProbability, "%")} · ${scope()} · OpenWeather",
                representative.conditionId, representative.icon.endsWith("n"), if (snapshot.stale) "Dữ liệu đã lưu" else null)
            return
        }
        base()
        headline(representative.conditionId,
            "${WeatherUi.degrees(daily.min)} – ${WeatherUi.degrees(daily.max)}",
            WeatherUi.condition(representative.conditionId, representative.description), 23f, representative.icon.endsWith("n"))
        gap(10)
        addView(label("Khả năng mưa cao nhất ${WeatherUi.number(daily.maxRainProbability, "%")}", 13f, true, WeatherUi.TEAL))
        gap(4)
        val firstTime = WeatherUi.time(daily.slots.first().epochSeconds, daily.slots.first().timezoneOffset, "HH:mm")
        val lastTime = WeatherUi.time(daily.slots.last().epochSeconds, daily.slots.last().timezoneOffset, "HH:mm")
        addView(label("Tổng hợp từ ${daily.slots.size} mốc dự báo 3 giờ ($firstTime – $lastTime) của ngày đã chọn; không phải cực trị cả ngày.", 11f, color = WeatherUi.MUTED))
        gap(12)
        slots(daily.slots)
        advice(WeatherUi.advice(representative.conditionId, daily.maxRainProbability, daily.slots.mapNotNull { it.windKmh }.maxOrNull()))
        footer(snapshot)
    }

    private fun headline(condition: Int?, temperature: String, description: String, size: Float = 30f, night: Boolean = false) {
        val line = row()
        line.addView(WeatherIconView(context).apply { conditionId = condition; this.night = night },  LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) })
        val column = LinearLayout(context).apply { orientation = VERTICAL }
        column.addView(label(temperature, size, true))
        column.addView(label(description, 13f, color = WeatherUi.MUTED))
        line.addView(column, LayoutParams(0, -2, 1f))
        addView(line)
    }

    private fun slots(values: List<ForecastSlot>) {
        val strip = row()
        values.forEach { slot ->
            val item = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                background = WeatherUi.background(context, Color.WHITE, 12)
                setPadding(dp(8), dp(10), dp(8), dp(10))
            }
            item.addView(label(WeatherUi.time(slot.epochSeconds, slot.timezoneOffset, "HH:mm"), 11f, color = WeatherUi.MUTED))
            // Các khung dự báo tiếp theo trong phần chi tiết có thể sang ngày mới; hiển thị rõ cả ngày.
            if (date == null) item.addView(label(WeatherUi.time(slot.epochSeconds, slot.timezoneOffset, "dd/MM"), 10f, color = WeatherUi.MUTED))
            item.addView(WeatherIconView(context).apply { conditionId = slot.conditionId; night = slot.icon.endsWith("n") },  LayoutParams(dp(32), dp(32)))
            item.addView(label(WeatherUi.degrees(slot.temp), 12f, true))
            item.addView(label("Mưa ${WeatherUi.number(slot.pop?.times(100), "%")}", 10f, color = WeatherUi.TEAL))
            item.contentDescription = "${WeatherUi.time(slot.epochSeconds, slot.timezoneOffset, "HH:mm dd/MM")}, ${WeatherUi.condition(slot.conditionId)}, ${WeatherUi.degrees(slot.temp)}, khả năng mưa ${WeatherUi.number(slot.pop?.times(100), "%")}"
            strip.addView(item, LayoutParams(dp(78), -2).apply { marginEnd = dp(6) })
        }
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }, LayoutParams(-1, -2))
    }

    private fun advice(text: String) {
        gap(12)
        addView(label(text, 12f, color = WeatherUi.MUTED))
        gap(5)
        addView(label("Không thay thế cảnh báo an toàn và hướng dẫn tại địa phương.", 10f, color = WeatherUi.MUTED))
    }

    private fun footer(snapshot: WeatherSnapshot) {
        gap(10)
        addView(label(WeatherUi.updated(snapshot), 10f, color = if (snapshot.stale) WeatherUi.AMBER else WeatherUi.MUTED))
        source()
    }

    private fun empty(title: String, description: String, retry: Boolean, badgeText: String? = null) {
        if (!expanded) {
            summary(title, "", badgeText = badgeText, actionText = "ⓘ")
            // Chỉ hiển thị một dòng trạng thái gọn; phần giải thích và nút thử lại nằm trong bảng chi tiết.
            contentDescription = "$title. ${date?.let(::weatherDisplayDate).orEmpty()}. ${scope()}. Nhấn để xem giải thích${if (retry) " và thử lại" else ""}."
            return
        }
        base()
        addView(label(title, 15f, true))
        gap(6)
        addView(label(description, 12f, color = WeatherUi.MUTED))
        if (retry) {
            addView(label("Thử lại", 13f, true, WeatherUi.TEAL).apply {
                id = R.id.weather_retry
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setOnClickListener { load(forceRefresh = true) }
                contentDescription = "Thử tải lại thời tiết"
            }, LayoutParams(-1, -2))
        }
        source()
    }

    private fun source() {
        addView(label("Nguồn: OpenWeather  ↗", 10f, false, WeatherUi.TEAL).apply {
            minimumHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Nguồn dữ liệu OpenWeather. Mở trang web"
            setOnClickListener {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openweathermap.org/"))) }
                catch (_: android.content.ActivityNotFoundException) { /* Ngoại tuyến/không có trình duyệt: vẫn để bảng hoạt động. */ }
            }
        }, LayoutParams(-1, -2))
    }

    private fun row() = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun label(value: String, size: Float = 13f, bold: Boolean = false, color: Int = WeatherUi.INK): TextView = WeatherUi.text(context, value, size, bold, color)
    private fun gap(size: Int) { addView(View(context), LayoutParams(1, dp(size))) }
    private fun dp(value: Int) = WeatherUi.dp(context, value)
}
