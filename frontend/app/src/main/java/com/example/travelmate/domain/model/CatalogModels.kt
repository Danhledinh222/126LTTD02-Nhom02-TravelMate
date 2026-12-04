package com.example.travelmate.domain.model

data class CatalogRegion(
    val id: String,
    val name: String,
    val countryCode: String
)

data class CatalogPlace(
    val id: String,
    val name: String,
    val description: String,
    val category: String,
    val regionId: String,
    val regionName: String,
    val countryCode: String,
    val latitude: Double,
    val longitude: Double,
    val sourceUrl: String,
    val verifiedOn: String,
    val imageUrl: String? = null,
    val imageSourceUrl: String? = null,
    val imageCredit: String? = null,
    val imageLicense: String? = null,
    val distanceKm: Double? = null,
    val referenceBudget: PlaceReferenceBudget? = null,
    val categoryName: String? = null,
    val suggestedVisitTime: String? = null,
    val suggestedDuration: String? = null
) {
    // Catalog identifiers can overlap with old bundled destination identifiers.
    val savedStateId: String get() = "$SAVED_STATE_PREFIX$id"

    companion object {
        const val SAVED_STATE_PREFIX = "catalog:"
    }
}

data class CatalogPage(
    val items: List<CatalogPlace>,
    val page: Int,
    val pageSize: Int,
    val hasMore: Boolean
)
