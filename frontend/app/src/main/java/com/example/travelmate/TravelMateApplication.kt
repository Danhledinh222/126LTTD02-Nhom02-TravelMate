package com.example.travelmate

import android.app.Application
import com.example.travelmate.di.AppContainer

/** Điểm khởi tạo toàn ứng dụng cho hệ thống lưu trữ Room và bộ nhập dữ liệu cũ. */
class TravelMateApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Chỉ nhập khi kho Room tương ứng bắt đầu phục vụ ứng dụng; tránh chốt bản sao cũ.
        container = AppContainer(this)
    }
}
