package com.example.travelmate.data.repository

import com.example.travelmate.data.repository.CatalogRepository.BrowseScope
import com.example.travelmate.data.repository.CatalogRepository.LocationPreferenceMode

/** OFFERED suppresses repeat prompts. REQUESTED is Yes without an active Android foreground grant. */
internal enum class HomeLocationConsent { OFFERED, DECLINED, REQUESTED, ACCEPTED }

internal fun homeBrowseScope(fallback: BrowseScope, nearbySelected: Boolean, consent: HomeLocationConsent?): BrowseScope =
    when {
        consent == HomeLocationConsent.ACCEPTED && nearbySelected -> BrowseScope(LocationPreferenceMode.DEVICE_LOCATION)
        fallback.mode == LocationPreferenceMode.MANUAL_REGION -> fallback
        else -> BrowseScope(LocationPreferenceMode.NATIONWIDE)
    }
