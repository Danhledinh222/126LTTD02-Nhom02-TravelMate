package com.example.travelmate

import com.example.travelmate.data.local.preferences.AuthStore
import org.junit.Test

import org.junit.Assert.*

/**
 * Unit test cục bộ mẫu, chạy trên máy phát triển (host).
 *
 * Xem [tài liệu kiểm thử](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun authStore_passwordValidation() {
        assertTrue(AuthStore.validPassword("TravelMate123"))
        assertFalse(AuthStore.validPassword("short1"))
        assertFalse(AuthStore.validPassword("onlyletters"))
        assertFalse(AuthStore.validPassword("12345678"))
    }
}