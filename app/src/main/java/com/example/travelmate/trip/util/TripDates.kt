package com.example.travelmate.trip.util
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object TripDates {
    private const val DATE_PATTERN = "yyyy-MM-dd"
    private val DATE_REGEX = Regex("""\d{4}-\d{2}-\d{2}""")
    private val TIME_REGEX = Regex("""\d{2}:\d{2}""")
    private val UTC_ZONE = TimeZone.getTimeZone("UTC")

    fun iso(cal: Calendar): String = formatter().format(cal.time)

    fun parse(date: String): Calendar? {
        if (!date.matches(DATE_REGEX)) return null
        return try {
            val parsed = formatter().parse(date) ?: return null
            if (formatter().format(parsed) != date) return null
            Calendar.getInstance(Locale.ROOT).apply { time = parsed }
        } catch (_: Exception) {
            null
        }
    }

    fun label(date: String): String = parse(date)?.let { SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).format(it.time) } ?: ""

    fun plus(date: String, days: Int): String = parse(date)?.apply { add(Calendar.DAY_OF_MONTH, days) }?.let(::iso) ?: ""

    fun days(start: String, end: String): Int {
        val from = parse(start) ?: return 0
        val to = parse(end) ?: return 0
        // Dùng số ngày thực theo lịch, không tính bằng YEAR * 1000 + DAY_OF_YEAR.
        // Dựng lại mỗi ngày tại nửa đêm UTC để giờ mùa hè không làm ngày ngắn hoặc dài hơn.
        fun utcMidnight(cal: Calendar): Long = Calendar.getInstance(UTC_ZONE, Locale.ROOT).apply {
            clear()
            set(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis

        val fromMs = utcMidnight(from)
        val toMs = utcMidnight(to)
        if (toMs < fromMs) return 0
        val diffDays = (toMs - fromMs) / 86_400_000L
        return (diffDays + 1).toInt()
    }

    /** Trả về true khi [time] khớp định dạng HH:mm trong khoảng 00:00..23:59. */
    fun validTime(time: String): Boolean {
        if (!time.matches(TIME_REGEX)) return false
        val parts = time.split(":")
        val h = parts[0].toIntOrNull() ?: return false
        val m = parts[1].toIntOrNull() ?: return false
        return h in 0..23 && m in 0..59
    }

    fun money(amount: Long): String = DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }).format(amount) + " ₫"

    private fun formatter() = SimpleDateFormat(DATE_PATTERN, Locale.ROOT).apply { isLenient = false }
}
