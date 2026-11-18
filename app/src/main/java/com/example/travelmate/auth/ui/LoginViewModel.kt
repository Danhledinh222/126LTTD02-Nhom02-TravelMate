package com.example.travelmate.auth.ui

import com.example.travelmate.auth.data.AuthStore
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import java.util.concurrent.Executors

/** Không xác minh mật khẩu trên luồng UI và vẫn tồn tại khi màn hình xác thực được tạo lại. */
class LoginViewModel(application: Application) : AndroidViewModel(application) {
    data class State(val busy: Boolean = false, val result: Boolean? = null)
    val state = MutableLiveData(State())
    private val worker = Executors.newSingleThreadExecutor()

    fun login(email: String, password: String, remember: Boolean) {
        if (state.value?.busy == true) return
        state.value = State(busy = true)
        worker.execute {
            val success = runCatching {
                AuthStore(getApplication()).login(email, password, remember)
            }.getOrDefault(false)
            state.postValue(State(result = success))
        }
    }

    fun consumeResult() { state.value = State() }

    override fun onCleared() {
        worker.shutdownNow()
    }
}
