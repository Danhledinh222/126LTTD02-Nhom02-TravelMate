package com.example.travelmate.data.repository

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.local.preferences.RoomWeatherStore
import com.example.travelmate.data.local.preferences.WeatherRoomRunner
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.remote.weather.BackendWeatherTransport
import com.example.travelmate.data.remote.weather.WeatherTransport
import com.example.travelmate.domain.model.WeatherLocation
import com.example.travelmate.domain.model.WeatherResult
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

interface WeatherRequest {
    /** Ngừng chuyển kết quả đang chờ và giải phóng callback. Tác vụ mạng dùng chung vẫn có thể hoàn tất/lưu cache. */
    fun cancel()
}

/**
 * Kho thời tiết dùng Room cho cache (qua TripRepository.runOnIo) và nhóm luồng riêng cho mạng/phân tích
 * để độ trễ HTTP không làm nghẽn luồng IO dùng chung. Callback được gửi về luồng chính.
 */
class WeatherRepository internal constructor(
    database: TravelMateDatabase,
    legacyImporter: LegacyPreferencesImporter?,
    tripRepository: TripRepository,
    transport: WeatherTransport,
    now: () -> Long,
    post: (() -> Unit) -> Unit
) {
    constructor(
        database: TravelMateDatabase,
        legacyImporter: LegacyPreferencesImporter,
        tripRepository: TripRepository,
        apiClient: TravelMateApiClient
    ) : this(
        database = database,
        legacyImporter = legacyImporter,
        tripRepository = tripRepository,
        transport = BackendWeatherTransport(apiClient),
        now = System::currentTimeMillis,
        post = mainHandlerPoster()
    )

    private val workers = Executors.newFixedThreadPool(3) { runnable ->
        Thread(runnable, "travelmate-weather").apply { isDaemon = true }
    }
    private val engine = WeatherEngine(
        store = RoomWeatherStore(
            database = database,
            legacyImporter = legacyImporter,
            runIo = object : WeatherRoomRunner {
                override fun <T> run(block: () -> T): T = tripRepository.runOnIo(block)
            }
        ),
        transport = transport,
        execute = { workers.execute(it) },
        post = post,
        now = now
    )

    fun load(location: WeatherLocation, callback: (WeatherResult) -> Unit): WeatherRequest =
        engine.load(location, callback)

    /** Người dùng chủ động thử lại: bỏ qua cache còn mới, nhưng vẫn dùng dữ liệu cache trong giới hạn khi thất bại. */
    fun refresh(location: WeatherLocation, callback: (WeatherResult) -> Unit): WeatherRequest =
        engine.load(location, callback, forceRefresh = true)

    companion object {
        @Volatile
        private var fallbackInstance: WeatherRepository? = null

        fun get(context: Context): WeatherRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.weatherRepository
            return fallbackInstance ?: synchronized(this) {
                fallbackInstance ?: createFallback(appContext).also { fallbackInstance = it }
            }
        }

        private fun createFallback(appContext: Context): WeatherRepository {
            val database = TravelMateDatabase.getInstance(appContext)
            return WeatherRepository(
                database = database,
                legacyImporter = LegacyPreferencesImporter(appContext, database),
                tripRepository = TripRepository.from(appContext),
                apiClient = TravelMateApiClient.from(appContext)
            )
        }

        private fun mainHandlerPoster(): (() -> Unit) -> Unit {
            val handler = Handler(Looper.getMainLooper())
            return { task -> handler.post(task) }
        }
    }
}

internal class WeatherSubscription(callback: (WeatherResult) -> Unit) : WeatherRequest {
    private val callback = AtomicReference<((WeatherResult) -> Unit)?>(callback)
    override fun cancel() { callback.set(null) }
    fun deliver(result: WeatherResult) { callback.getAndSet(null)?.invoke(result) }
}
