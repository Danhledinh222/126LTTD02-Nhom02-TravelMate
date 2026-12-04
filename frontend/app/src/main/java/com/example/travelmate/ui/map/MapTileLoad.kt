package com.example.travelmate.ui.map

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import com.example.travelmate.R
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapsInitializer

/** The SDK has a one-shot tile-loaded signal, not an authorization/error callback. Neither
 * getMapAsync, a camera-idle event, nor a successfully added marker confirms basemap tiles. */
internal class MapTileLoad(private val timeoutMillis: Long = 20_000L, private val changed: (State) -> Unit) {
    enum class State(val message: Int = 0) {
        IDLE, LOADING(R.string.map_tiles_loading), LOADED,
        NOT_CONFIGURED(R.string.map_tiles_not_configured), UNAVAILABLE(R.string.map_tiles_unavailable),
        UNCONFIRMED(R.string.map_tiles_unconfirmed);

        val retryable get() = this == UNCONFIRMED || this == UNAVAILABLE || this == NOT_CONFIGURED
    }

    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    private var active = false
    var state = State.IDLE
        private set
    private val timeout = Runnable { if (state == State.LOADING) publish(State.UNCONFIRMED) }

    fun active(value: Boolean) {
        active = value
        scheduleTimeout()
    }

    private fun scheduleTimeout() {
        handler.removeCallbacks(timeout)
        if (active && state == State.LOADING) handler.postDelayed(timeout, timeoutMillis)
    }

    private fun publish(next: State) {
        if (state == next) return
        state = next
        changed(next)
    }

    fun reset(next: State = State.IDLE) {
        generation++
        publish(next)
        scheduleTimeout()
    }

    /** Register AFTER applying the target camera; late completions must not dismiss another attempt. */
    fun awaitTiles(map: GoogleMap): Unit = awaitTiles { callback -> map.setOnMapLoadedCallback { callback() } }

    internal fun awaitTiles(register: (() -> Unit) -> Unit) {
        reset(State.LOADING)
        val request = generation
        try {
            register {
                if (generation == request) {
                    handler.removeCallbacks(timeout)
                    publish(State.LOADED) // A slow map can recover after the timeout without a retry.
                }
            }
        } catch (_: RuntimeException) {
            reset(State.UNAVAILABLE)
        }
    }

    companion object {
        // Never log SDK exception messages, credential values, or unfiltered Maps authorization logs.
        @Suppress("DEPRECATION")
        fun preflight(context: Context): State? = try {
            val app = context.applicationContext
            val key = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA)
                .metaData?.getString("com.google.android.geo.API_KEY").orEmpty()
            when {
                key.isBlank() || key.startsWith("\u0024{") || key == "YOUR_API_KEY" -> State.NOT_CONFIGURED
                MapsInitializer.initialize(app) != ConnectionResult.SUCCESS -> State.UNAVAILABLE
                else -> null // Presence/SDK initialization is NOT a successful authorization or tile load.
            }
        } catch (_: Exception) {
            State.UNAVAILABLE
        }
    }
}
