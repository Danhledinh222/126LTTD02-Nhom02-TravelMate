package com.example.travelmate.ui.auth

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthActionResult
import com.example.travelmate.data.repository.AuthRepository
import java.util.concurrent.Executors

/** Điều phối các thao tác xác thực bất đồng bộ ngoài luồng UI và giữ trạng thái qua vòng đời cấu hình lại. */
class LoginViewModel(application: Application) : AndroidViewModel(application) {
    data class ResetRequestOutcome(
        val email: String,
        val result: AuthActionResult
    )

    enum class Operation(@get:StringRes val title: Int, @get:StringRes val body: Int) {
        LOGIN(R.string.loading_login_title, R.string.loading_login_body),
        GOOGLE(R.string.loading_google_title, R.string.loading_google_body),
        REGISTER(R.string.loading_register_title, R.string.loading_register_body),
        RESET(R.string.loading_reset_title, R.string.loading_reset_body)
    }

    data class State(
        val operation: Operation? = null,
        val loginResult: AuthActionResult? = null,
        val registerResult: AuthActionResult? = null,
        val resetRequestResult: ResetRequestOutcome? = null
    ) {
        val busy: Boolean get() = operation != null
    }

    val state = MutableLiveData(State())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "travelmate-auth-ui").apply { isDaemon = true }
    }

    fun login(email: String, password: String, remember: Boolean) {
        if (state.value?.busy == true) return
        state.value = State(operation = Operation.LOGIN)
        worker.execute {
            val outcome = runCatching {
                AuthRepository.from(getApplication()).loginWithResult(email, password, remember)
            }.getOrElse {
                AuthActionResult.Failure("Không thể đăng nhập lúc này. Vui lòng thử lại.")
            }
            state.postValue(State(loginResult = outcome))
        }
    }

    fun loginWithGoogle(googleIdToken: String, remember: Boolean) {
        if (state.value?.busy == true) return
        state.value = State(operation = Operation.GOOGLE)
        worker.execute {
            val outcome = runCatching {
                AuthRepository.from(getApplication()).loginWithGoogleWithResult(googleIdToken, remember)
            }.getOrElse {
                AuthActionResult.Failure("Không thể đăng nhập bằng Google lúc này. Vui lòng thử lại.")
            }
            state.postValue(State(loginResult = outcome))
        }
    }

    fun register(name: String, email: String, password: String) {
        if (state.value?.busy == true) return
        state.value = State(operation = Operation.REGISTER)
        worker.execute {
            val outcome = runCatching {
                AuthRepository.from(getApplication()).registerWithResult(name, email, password)
            }.getOrElse {
                AuthActionResult.Failure("Không thể tạo tài khoản lúc này. Vui lòng thử lại.")
            }
            state.postValue(State(registerResult = outcome))
        }
    }

    fun requestReset(email: String) {
        if (state.value?.busy == true) return
        state.value = State(operation = Operation.RESET)
        worker.execute {
            val outcome = runCatching {
                AuthRepository.from(getApplication()).requestResetWithResult(email)
            }.getOrElse {
                AuthActionResult.Failure("Không thể gửi yêu cầu đặt lại mật khẩu. Vui lòng thử lại.")
            }
            state.postValue(State(resetRequestResult = ResetRequestOutcome(email, outcome)))
        }
    }

    fun consumeLoginResult() {
        state.value = state.value?.copy(loginResult = null) ?: State()
    }

    fun consumeRegisterResult() {
        state.value = state.value?.copy(registerResult = null) ?: State()
    }

    fun consumeResetRequestResult() {
        state.value = state.value?.copy(resetRequestResult = null) ?: State()
    }

    override fun onCleared() {
        worker.shutdownNow()
    }
}
