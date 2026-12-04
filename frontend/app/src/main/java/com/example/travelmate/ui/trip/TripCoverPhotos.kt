package com.example.travelmate.ui.trip

import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.domain.model.ManualTrip
import java.net.URI

internal object TripCoverPhotos {
    const val MIN_DECODE_DIMENSION = 64
    const val MAX_DECODE_DIMENSION = 1440
    const val MAX_CANDIDATES = 4

    fun requests(trip: ManualTrip, size: Int): List<CommonsThumbnails.Request> {
        val boundedSize = size.coerceIn(MIN_DECODE_DIMENSION, MAX_DECODE_DIMENSION)
        return (sequenceOf(trip.coverImageUrl) + trip.stops.asSequence().map { it.imageUrl })
            .mapNotNull { it?.trim()?.takeIf { url -> TripRemoteGateway.isValidPublicHttpsUrl(url) } }
            .map { CommonsThumbnails.forDisplay(it, boundedSize) }
            // An original and its matching thumbnail share one network URL. Fragments aren't sent.
            .distinctBy { URI(it.url.substringBefore('#')) }
            .take(MAX_CANDIDATES)
            .toList()
    }

    fun <T : Any> firstAvailable(
        requests: List<CommonsThumbnails.Request>,
        shouldStop: () -> Boolean,
        load: (CommonsThumbnails.Request) -> T?
    ): T? {
        for (request in requests) {
            if (shouldStop()) return null
            load(request)?.let { return it }
        }
        return null
    }
}
