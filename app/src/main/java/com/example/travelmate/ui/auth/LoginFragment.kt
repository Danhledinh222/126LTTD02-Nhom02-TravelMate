package com.example.travelmate.ui.auth

import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import androidx.fragment.app.activityViewModels
import com.example.travelmate.R

/** Biểu mẫu đăng nhập bằng email, giữ lại bản nháp khi activity chuyển chế độ. */
class LoginFragment : AuthFormFragment(R.layout.auth_login) {
    private val model: LoginViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toggle(R.id.auth_login_password, R.id.auth_login_toggle)
        liveError(R.id.auth_login_error)
        click(R.id.auth_login_submit) { submit() }
        done(R.id.auth_login_password) { submit() }
        click(R.id.auth_login_forgot) {
            host.navigate(AuthActivity.Mode.FORGOT)
            host.forgotFragment.prefillEmail(value(R.id.auth_login_email).trim())
        }
        click(R.id.auth_login_register) { host.navigate(AuthActivity.Mode.REGISTER) }
        click(R.id.auth_google) { host.showSocialInfo() }
        click(R.id.auth_facebook) { host.showSocialInfo() }
        click(R.id.auth_guest) { host.authRepository.enterGuest(); host.openHome() }
        model.state.observe(viewLifecycleOwner) { state ->
            view.findViewById<View>(R.id.auth_login_submit).isEnabled = !state.busy
            if (state.busy) host.showLoading(false) else host.hideLoading()
            state.result?.let { success ->
                model.consumeResult()
                if (success) host.openHome()
                else showNotice(getString(R.string.auth_err_login_failed))
            }
        }
    }

    private fun submit() {
        if (model.state.value?.busy == true) return
        val email = value(R.id.auth_login_email).trim()
        if (!validEmail(email, R.id.auth_login_email)) return
        val password = value(R.id.auth_login_password)
        if (password.isEmpty()) { fieldError(R.id.auth_login_password, R.string.auth_err_password_empty); return }
        showNotice("")
        host.hideKeyboard()
        model.login(email, password, requireView().findViewById<CheckBox>(R.id.auth_remember).isChecked)
    }

    fun showNotice(message: String) {
        if (view != null) showError(R.id.auth_login_error, message)
    }

    fun setEmailAndClearPassword(email: String) {
        if (view == null) return
        edit(R.id.auth_login_email).setText(email)
        edit(R.id.auth_login_password).text.clear()
        edit(R.id.auth_login_password).error = null
        showNotice("")
    }
}
