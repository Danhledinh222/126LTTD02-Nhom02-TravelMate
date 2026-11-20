package com.example.travelmate.weather.repository

import com.example.travelmate.weather.data.local.*
import com.example.travelmate.weather.data.remote.*

import com.example.travelmate.weather.ui.*
import com.example.travelmate.weather.model.*
import com.example.travelmate.weather.util.*

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.travelmate.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

interface WeatherRequest {
    /** Ngừng chuyển kết quả đang chờ và giải phóng callback. Tác vụ mạng dùng chung vẫn có thể hoàn tất/lưu cache. */
    fun cancel()
}

/** Singleton; mọi thao tác đĩa/mạng/phân tích chạy ngoài luồng chính. Callback được gửi về luồng chính. */
class WeatherRepository private constructor(context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val workers = Executors.newFixedThreadPool(3)
    private val engine = WeatherEngine(
        store = PreferenceWeatherStore(context.applicationContext),
        transport = OpenWeatherTransport { BuildConfig.OPEN_WEATHER_API_KEY },
        execute = { workers.execute(it) },
        post = { handler.post(it) }
    )

    fun load(location: WeatherLocation, callback: (WeatherResult) -> Unit): WeatherRequest =
        engine.load(location, callback)

    /** Người dùng chủ động thử lại: bỏ qua cache còn mới, nhưng vẫn dùng dữ liệu cache trong giới hạn khi thất bại. */
    fun refresh(location: WeatherLocation, callback: (WeatherResult) -> Unit): WeatherRequest =
        engine.load(location, callback, forceRefresh = true)

    companion object {
        @Volatile private var instance: WeatherRepository? = null
        fun get(context: Context): WeatherRepository = instance ?: synchronized(this) {
            instance ?: WeatherRepository(context.applicationContext).also { instance = it }
        }
    }
}

internal class WeatherSubscription(callback: (WeatherResult) -> Unit) : WeatherRequest {
    private val callback = AtomicReference<((WeatherResult) -> Unit)?>(callback)
    override fun cancel() { callback.set(null) }
    fun deliver(result: WeatherResult) { callback.getAndSet(null)?.invoke(result) }
}
