package com.example.travelmate.core.location

/** Outcome of a foreground one-shot device location attempt. */
internal sealed interface LocationResolution {
    data class Available(val point: GeoPoint) : LocationResolution
    data object PermissionDenied : LocationResolution
    data object ProviderDisabled : LocationResolution
    data object Unavailable : LocationResolution
    data object TimedOut : LocationResolution
}
