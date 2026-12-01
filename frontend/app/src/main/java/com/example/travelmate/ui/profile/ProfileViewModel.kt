package com.example.travelmate.ui.profile

import android.app.Application
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import com.example.travelmate.data.repository.ProfileRepository

/** Giữ vị trí cuộn trong khi đọc lại dữ liệu hồ sơ và chuyến đi cục bộ mỗi lần quay lại. */
class ProfileViewModel(application: Application) : AndroidViewModel(application) {
    // A retained view model must not keep reading the previous account's Room scope.
    private val repository get() = ProfileRepository.from(getApplication<Application>())
    var dashboard: ProfileRepository.Dashboard = repository.dashboard()
        private set
    var scrollY: Int = 0
        private set

    fun refresh() {
        dashboard = repository.dashboard()
    }

    fun setScrollY(value: Int) { scrollY = value }

    fun restore(state: Bundle?) {
        if (state != null) scrollY = state.getInt(STATE_SCROLL, scrollY)
    }

    fun save(state: Bundle) { state.putInt(STATE_SCROLL, scrollY) }

    private companion object { const val STATE_SCROLL = "profile_scroll_y" }
}
