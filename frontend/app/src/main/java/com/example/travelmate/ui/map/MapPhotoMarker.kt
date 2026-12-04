package com.example.travelmate.ui.map

import android.content.Context
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.ui.trip.TripImages
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.Marker

/** Uses the same validated, sized HTTPS photo source as place/stop cards. A completion may
 * only update a marker owned by the current drawing, map instance and (for trips) user scope. */
internal object MapPhotoMarker {
    fun update(
        context: Context,
        marker: Marker,
        rawUrl: String?,
        fallback: Int,
        color: Int,
        number: Int? = null,
        sizeDp: Float,
        isCurrent: () -> Boolean
    ) {
        val url = rawUrl?.trim()?.takeIf(TripRemoteGateway::isValidPublicHttpsUrl) ?: return
        val app = context.applicationContext
        // Same request size as the expanded card; enough for a 48dp marker at 4x and avoids
        // downloading this image again for each density, preview diameter, or navigation step.
        TripImages.fetchBitmapAsync(app, url, 220) { bitmap ->
            if (bitmap == null || bitmap.isRecycled || !isCurrent()) return@fetchBitmapAsync
            try {
                marker.setIcon(MapPinRenderer.createPhotoPin(app, bitmap, fallback, color, number, sizeDp))
                // At overview zoom multiple catalog places can share the same screen pixels.
                // Keep an actual photo in front of neutral pins; don't reorder numbered trip stops.
                if (number == null) marker.zIndex = 1f
            } catch (_: RuntimeException) {
                // This SDK-owned marker can be removed while replacing a renderer. Leave its fallback alone.
            }
        }
    }
}

/** Bounded cache for the fallback descriptors, scoped to a map instance (not to remote images). */
internal class MapFallbackPins {
    private data class Style(val res: Int, val color: Int, val number: Int?, val sizeDp: Float)
    private val icons = android.util.LruCache<Style, BitmapDescriptor>(40)

    fun get(context: Context, res: Int, color: Int, number: Int? = null, sizeDp: Float): BitmapDescriptor {
        val style = Style(res, color, number, sizeDp)
        return icons.get(style) ?: MapPinRenderer.createPhotoPin(context, res, color, number, sizeDp)
            .also { icons.put(style, it) }
    }

    fun clear() = icons.evictAll()
}
