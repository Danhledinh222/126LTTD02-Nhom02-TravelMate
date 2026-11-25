package com.example.travelmate.ui.auth

import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.View
import android.widget.CheckBox
import com.example.travelmate.R
import com.example.travelmate.domain.validation.AuthValidation

/** Tạo tài khoản cục bộ; việc băm mật khẩu chạy ngoài luồng UI. */
class RegisterFragment : AuthFormFragment(R.layout.auth_register) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toggle(R.id.auth_register_password, R.id.auth_register_password_toggle)
        toggle(R.id.auth_register_confirm_password, R.id.auth_register_confirm_password_toggle)
        listOf(R.id.auth_register_name_error, R.id.auth_register_email_error,
            R.id.auth_register_password_error, R.id.auth_register_confirm_password_error,
            R.id.auth_register_terms_error, R.id.auth_register_general_error).forEach(::liveError)
        configureTerms()
        click(R.id.auth_register_submit) { submit() }
        done(R.id.auth_register_confirm_password) { submit() }
        click(R.id.auth_register_to_login) { host.navigate(AuthActivity.Mode.LOGIN) }
    }

    private fun configureTerms() {
        val terms = getString(R.string.auth_terms_terms)
        val privacy = getString(R.string.auth_terms_privacy)
        val label = SpannableStringBuilder(getString(R.string.auth_terms_prefix))
        val termsStart = label.length
        label.append(terms)
        label.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) = host.infoDialog(R.string.auth_dialog_terms_title, R.string.auth_dialog_terms_body)
        }, termsStart, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        label.append(getString(R.string.auth_terms_and))
        val privacyStart = label.length
        label.append(privacy)
        label.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) = host.infoDialog(R.string.auth_dialog_privacy_title, R.string.auth_dialog_privacy_body)
        }, privacyStart, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text(R.id.auth_register_terms_text).apply {
            text = label
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }
    }

    fun clearErrors() {
        if (view == null) return
        listOf(R.id.auth_register_name_error, R.id.auth_register_email_error,
            R.id.auth_register_password_error, R.id.auth_register_confirm_password_error,
            R.id.auth_register_terms_error, R.id.auth_register_general_error).forEach { showError(it, "") }
        listOf(R.id.auth_register_name, R.id.auth_register_email,
            R.id.auth_register_password, R.id.auth_register_confirm_password).forEach { edit(it).error = null }
    }

    private fun submit() {
        clearErrors()
        val name = value(R.id.auth_register_name).trim()
        val email = value(R.id.auth_register_email).trim()
        val password = value(R.id.auth_register_password)
        val confirm = value(R.id.auth_register_confirm_password)
        if (name.isBlank()) { fieldError(R.id.auth_register_name, R.string.auth_err_name_empty); return }
        if (!validEmail(email, R.id.auth_register_email)) return
        if (!AuthValidation.validPassword(password)) {
            fieldError(R.id.auth_register_password, if (password.isEmpty()) R.string.auth_err_password_empty else R.string.auth_err_password_rule)
            return
        }
        if (password != confirm) { fieldError(R.id.auth_register_confirm_password, R.string.auth_err_password_mismatch); return }
        if (!requireView().findViewById<CheckBox>(R.id.auth_register_terms_checkbox).isChecked) {
            showError(R.id.auth_register_terms_error, getString(R.string.auth_err_terms_required))
            return
        }
        host.hideKeyboard()
        val created = host.authRepository.register(name, email, password)
        if (created) {
            host.loginFragment.setEmailAndClearPassword(email)
            host.navigate(AuthActivity.Mode.LOGIN, getString(R.string.auth_success_registered))
        } else {
            showError(R.id.auth_register_general_error, getString(R.string.auth_err_register_email_exists))
        }
    }
}
