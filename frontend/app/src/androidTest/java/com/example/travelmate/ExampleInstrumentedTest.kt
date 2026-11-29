package com.example.travelmate

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*

/**
 * Kiểm thử instrumented sẽ chạy trên thiết bị Android.
 *
 * Xem [tài liệu kiểm thử](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun useAppContext() {
        // Context của ứng dụng đang được kiểm thử.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.example.travelmate", appContext.packageName)
    }
}