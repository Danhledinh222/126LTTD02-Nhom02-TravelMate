package com.example.travelmate.ui.auth

import android.os.Bundle
import android.view.View
import com.example.travelmate.R

/** Bắt đầu đặt lại mật khẩu cục bộ mà không tiết lộ tài khoản có tồn tại hay không. */
class ForgotFragment : AuthFormFragment(R.layout.auth_forgot) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        liveError(R.id.auth_forgot_error)
        done(R.id.auth_forgot_email) { requestReset() }
        click(R.id.auth_forgot_submit) { requestReset() }
        click(R.id.auth_forgot_to_login) { host.navigate(AuthActivity.Mode.LOGIN) }
    }

    fun prefillEmail(email: String) {
        if (view != null && edit(R.id.auth_forgot_email).text.isNullOrBlank()) edit(R.id.auth_forgot_email).setText(email)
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
        val email = value(R.id.auth_forgot_email).trim()
        if (!validEmail(email, R.id.auth_forgot_email)) return
        clearError()
        host.authRepository.requestReset(email)
        host.resetEmail = email
        host.navigate(AuthActivity.Mode.CHECK)
    }
}
