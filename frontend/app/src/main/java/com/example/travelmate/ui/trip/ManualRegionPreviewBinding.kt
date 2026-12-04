package com.example.travelmate.ui.trip

import com.example.travelmate.ui.trip.ManualTripCatalog.RegionPreview

/** Metadata for one mounted region card. The card starts with a placeholder and no tags. */
internal class ManualRegionPreviewBinding(
    private val loadImage: (String?) -> Unit,
    private val setPhotoDescription: (String?) -> Unit,
    private val setCategories: (Set<String>) -> Unit
) {
    private var previous: RegionPreview? = null

    fun update(preview: RegionPreview?) {
        val before = previous
        if (preview == before) return
        previous = preview
        if (before?.photo?.url != preview?.photo?.url) loadImage(preview?.photo?.url)
        if (before?.photo?.placeName != preview?.photo?.placeName) setPhotoDescription(preview?.photo?.placeName)
        if (before?.categoryCodes.orEmpty() != preview?.categoryCodes.orEmpty()) setCategories(preview?.categoryCodes.orEmpty())
    }
}
