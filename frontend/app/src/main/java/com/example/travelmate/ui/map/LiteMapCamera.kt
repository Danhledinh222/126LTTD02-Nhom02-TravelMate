package com.example.travelmate.ui.map

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.sinh
import kotlin.math.tan

internal data class LiteMapCamera(val latitude: Double, val longitude: Double, val zoom: Int) {
    companion object {
        private const val MAX_LATITUDE = 85.05112878
        private const val MAX_ZOOM = 18

        /** Fits bounds into the usable (already padded) viewport, in density-independent pixels. */
        fun fit(south: Double, west: Double, north: Double, east: Double, widthDp: Double, heightDp: Double): LiteMapCamera {
            // Work in projected space so the north and south edges are equally far from center.
            val southY = mercatorY(south)
            val northY = mercatorY(north)
            val latitude = Math.toDegrees(atan(sinh((northY + southY) / 2)))
            val degrees = if (east < west) east + 360 - west else east - west
            val longitude = (west + degrees / 2).let { if (it >= 180) it - 360 else it }
            val widthFraction = degrees / 360
            val heightFraction = (northY - southY) / (2 * PI)

            // Maps' world is 256 dp wide at zoom 0. Lite mode only renders integer levels.
            val zoom = (MAX_ZOOM downTo 1).firstOrNull { level ->
                val worldDp = 256.0 * (1 shl level)
                widthFraction * worldDp <= widthDp && heightFraction * worldDp <= heightDp
            } ?: 0
            return LiteMapCamera(latitude, longitude, zoom)
        }

        private fun mercatorY(latitude: Double): Double =
            asinh(tan(Math.toRadians(latitude.coerceIn(-MAX_LATITUDE, MAX_LATITUDE))))
    }
}
