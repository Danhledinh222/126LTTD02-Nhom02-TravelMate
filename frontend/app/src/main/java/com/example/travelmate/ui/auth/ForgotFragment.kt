package com.example.travelmate.ui.auth

import android.os.Bundle
import android.view.View
import androidx.fragment.app.activityViewModels
import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthActionResult

/** Gửi email đặt lại mật khẩu qua Firebase hoặc mở luồng khôi phục cục bộ cho tài khoản demo. */
class ForgotFragment : AuthFormFragment(R.layout.auth_forgot) {
    private val model: LoginViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        liveError(R.id.auth_forgot_error)
        done(R.id.auth_forgot_email) { requestReset() }
        click(R.id.auth_forgot_submit) { requestReset() }
        click(R.id.auth_forgot_to_login) { host.navigate(AuthActivity.Mode.LOGIN) }

        model.state.observe(viewLifecycleOwner) { state ->
            view.findViewById<View>(R.id.auth_forgot_submit).isEnabled = !state.busy
            state.resetRequestResult?.let { outcome ->
                model.consumeResetRequestResult()
                when (val res = outcome.result) {
                    is AuthActionResult.Success -> {
                        host.resetEmail = outcome.email
                        host.navigate(AuthActivity.Mode.CHECK)
                    }
                    is AuthActionResult.Failure -> showError(R.id.auth_forgot_error, res.message)
                }
            }
        }
    }

    fun prefillEmail(email: String) {
        if (view != null && edit(R.id.auth_forgot_email).text.isNullOrBlank()) {
            edit(R.id.auth_forgot_email).setText(email)
        }
    }

    fun selectEmail() {
        if (view != null) edit(R.id.auth_forgot_email).selectAll()
    }

    fun clearError() {
        if (view != null) {
            edit(R.id.auth_forgot_email).error = null
            showError(R.id.auth_forgot_error, "")
        }
    }

    private fun requestReset() {
        if (model.state.value?.busy == true) return
        val email = value(R.id.auth_forgot_email).trim()
        if (!validEmail(email, R.id.auth_forgot_email)) return
        clearError()
        host.hideKeyboard()
        model.requestReset(email)
    }
}
