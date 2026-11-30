package com.example.travelmate.ui.explore

import android.os.Bundle

/** Chỉ chứa giá trị bộ lọc chưa lưu của hộp thoại; khôi phục bản nháp này không tự áp dụng lên kết quả. */
internal data class DiscoveryFilterDialogDraft(
    var categoryCode: String?,
    var regionId: String?,
    var regionName: String?
) {
    fun toBundle(): Bundle = Bundle().apply {
        putBoolean(KEY_OPEN, true)
        putString(KEY_CATEGORY_CODE, categoryCode)
        putString(KEY_REGION_ID, regionId)
        putString(KEY_REGION_NAME, regionName)
    }

    fun appliedCategory(): DiscoveryCategory? = DiscoveryCategory.fromCode(categoryCode)

    fun appliedRegion(): DiscoveryRegion? =
        regionId?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
            DiscoveryRegion(id, regionName?.trim()?.takeIf { it.isNotEmpty() })
        }

    companion object {
        private const val KEY_OPEN = "open"
        private const val KEY_CATEGORY_CODE = "category_code"
        private const val KEY_REGION_ID = "region_id"
        private const val KEY_REGION_NAME = "region_name"

        fun fromCriteria(criteria: DiscoveryCatalogSearch.Criteria): DiscoveryFilterDialogDraft =
            DiscoveryFilterDialogDraft(
                categoryCode = criteria.category?.code,
                regionId = criteria.region?.id,
                regionName = criteria.region?.name
            )

        fun fromBundle(bundle: Bundle?): DiscoveryFilterDialogDraft? {
            if (bundle?.getBoolean(KEY_OPEN) != true) return null
            val category = DiscoveryCategory.fromCode(bundle.getString(KEY_CATEGORY_CODE))?.code
            val regionId = bundle.getString(KEY_REGION_ID)?.trim()?.takeIf { it.isNotEmpty() }
            val regionName = if (regionId != null) {
                bundle.getString(KEY_REGION_NAME)?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            return DiscoveryFilterDialogDraft(
                categoryCode = category,
                regionId = regionId,
                regionName = regionName
            )
        }
    }
}
