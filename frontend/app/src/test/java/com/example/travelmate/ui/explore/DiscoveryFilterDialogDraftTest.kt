package com.example.travelmate.ui.explore

import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiscoveryFilterDialogDraftTest {
    @Test
    fun appliedCategoryAndRegion_normalizeValues() {
        val draft = DiscoveryFilterDialogDraft(
            categoryCode = "  FOOD  ",
            regionId = "  da_nang ",
            regionName = "  Đà Nẵng  "
        )
        assertEquals(DiscoveryCategory.FOOD, draft.appliedCategory())
        assertEquals(DiscoveryRegion("da_nang", "Đà Nẵng"), draft.appliedRegion())

        val nationwide = DiscoveryFilterDialogDraft(
            categoryCode = "unknown",
            regionId = "   ",
            regionName = "Ignored"
        )
        assertNull(nationwide.appliedCategory())
        assertNull(nationwide.appliedRegion())
    }

    @Test
    fun fromCriteria_capturesCurrentCategoryAndRegion() {
        val criteria = DiscoveryCatalogSearch.Criteria(
            query = "biển",
            category = DiscoveryCategory.BEACH,
            region = DiscoveryRegion("khanh_hoa", "Khánh Hòa")
        )
        val draft = DiscoveryFilterDialogDraft.fromCriteria(criteria)
        assertEquals("beach", draft.categoryCode)
        assertEquals("khanh_hoa", draft.regionId)
        assertEquals("Khánh Hòa", draft.regionName)
    }

    @Test
    fun fromBundle_nullReturnsNull() {
        assertNull(DiscoveryFilterDialogDraft.fromBundle(null as Bundle?))
    }
}
