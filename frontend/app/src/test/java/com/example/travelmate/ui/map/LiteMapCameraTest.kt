package com.example.travelmate.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test

class LiteMapCameraTest {
    @Test
    fun homePreviewFitsThreeCanThoPinsAtCityZoom() {
        // Bến Ninh Kiều, Cồn Sơn and Mỹ Khánh in a 360 x 226 dp card with 20 dp margins.
        val camera = LiteMapCamera.fit(9.992772, 105.705427, 10.086119, 105.78862, 320.0, 186.0)
        assertEquals(11, camera.zoom)
        assertEquals(10.039449, camera.latitude, 0.000001)
        assertEquals(105.747024, camera.longitude, 0.000001)
    }

    @Test
    fun explorePreviewFitsElevenCanThoPinsAtCityZoom() {
        val camera = LiteMapCamera.fit(9.9896795, 105.7037191, 10.086119, 105.78862, 320.0, 198.0)
        assertEquals(11, camera.zoom)
        assertEquals(10.037903, camera.latitude, 0.000001)
        assertEquals(105.746170, camera.longitude, 0.000001)
    }

    @Test
    fun nationwidePreviewFitsHaNoiDaNangAndCanThoAtCountryZoom() {
        val camera = LiteMapCamera.fit(9.9896795, 105.35833, 21.07806, 108.2868, 320.0, 198.0)
        assertEquals(4, camera.zoom)
        assertEquals(15.608736, camera.latitude, 0.000001)
        assertEquals(106.822565, camera.longitude, 0.000001)
    }

    @Test
    fun horizontalSpanUsesMeasuredWidthAndWrapsAcrossDateLine() {
        val narrow = LiteMapCamera.fit(10.0, 179.5, 10.0, -179.5, 160.0, 198.0)
        val wide = LiteMapCamera.fit(10.0, 179.5, 10.0, -179.5, 320.0, 198.0)
        assertEquals(7, narrow.zoom)
        assertEquals(8, wide.zoom)
        assertEquals(-180.0, wide.longitude, 0.000001)
    }
}
