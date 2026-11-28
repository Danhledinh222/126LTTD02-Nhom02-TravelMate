package com.example.travelmate.ui.auth

import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.View
import android.widget.CheckBox
import androidx.fragment.app.activityViewModels
import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthActionResult
import com.example.travelmate.domain.validation.AuthValidation

/** Đăng ký tài khoản qua Firebase Auth và đồng bộ với backend ngoài luồng UI. */
class RegisterFragment : AuthFormFragment(R.layout.auth_register) {
    private val model: LoginViewModel by activityViewModels()
    private var pendingEmail = ""

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        pendingEmail = savedInstanceState?.getString(KEY_PENDING_EMAIL).orEmpty()
        toggle(R.id.auth_register_password, R.id.auth_register_password_toggle)
        toggle(R.id.auth_register_confirm_password, R.id.auth_register_confirm_password_toggle)
        listOf(
            R.id.auth_register_name_error,
            R.id.auth_register_email_error,
            R.id.auth_register_password_error,
            R.id.auth_register_confirm_password_error,
            R.id.auth_register_terms_error,
            R.id.auth_register_general_error
        ).forEach(::liveError)
        configureTerms()
        click(R.id.auth_register_submit) { submit() }
        done(R.id.auth_register_confirm_password) { submit() }
        click(R.id.auth_register_to_login) { host.navigate(AuthActivity.Mode.LOGIN) }

        model.state.observe(viewLifecycleOwner) { state ->
            view.findViewById<View>(R.id.auth_register_submit).isEnabled = !state.busy
            state.registerResult?.let { result ->
                model.consumeRegisterResult()
                when (result) {
                    is AuthActionResult.Success -> {
                        val registeredEmail = pendingEmail.ifBlank {
                            value(R.id.auth_register_email).trim()
                        }
                        pendingEmail = ""
                        host.loginFragment.setEmailAndClearPassword(registeredEmail)
                        host.navigate(
                            AuthActivity.Mode.LOGIN,
                            result.message ?: getString(R.string.auth_success_registered)
                        )
                    }
                    is AuthActionResult.Failure -> {
                        pendingEmail = ""
                        showError(R.id.auth_register_general_error, result.message)
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PENDING_EMAIL, pendingEmail)
    }

    private fun configureTerms() {
        val terms = getString(R.string.auth_terms_terms)
        val privacy = getString(R.string.auth_terms_privacy)
        val label = SpannableStringBuilder(getString(R.string.auth_terms_prefix))
        val termsStart = label.length
        label.append(terms)
        label.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) =
                host.infoDialog(R.string.auth_dialog_terms_title, R.string.auth_dialog_terms_body)
        }, termsStart, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        label.append(getString(R.string.auth_terms_and))
        val privacyStart = label.length
        label.append(privacy)
        label.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) =
                host.infoDialog(R.string.auth_dialog_privacy_title, R.string.auth_dialog_privacy_body)
        }, privacyStart, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text(R.id.auth_register_terms_text).apply {
            text = label
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }
    }

    fun clearErrors() {
        if (view == null) return
        listOf(
            R.id.auth_register_name_error,
            R.id.auth_register_email_error,
            R.id.auth_register_password_error,
            R.id.auth_register_confirm_password_error,
            R.id.auth_register_terms_error,
            R.id.auth_register_general_error
        ).forEach { showError(it, "") }
        listOf(
            R.id.auth_register_name,
            R.id.auth_register_email,
            R.id.auth_register_password,
            R.id.auth_register_confirm_password
        ).forEach { edit(it).error = null }
    }

    private fun submit() {
        if (model.state.value?.busy == true) return
        clearErrors()
        val name = value(R.id.auth_register_name).trim()
        val email = value(R.id.auth_register_email).trim()
        val password = value(R.id.auth_register_password)
        val confirm = value(R.id.auth_register_confirm_password)
        if (name.isBlank()) {
            fieldError(R.id.auth_register_name, R.string.auth_err_name_empty)
            return
        }
        if (!validEmail(email, R.id.auth_register_email)) return
        if (!AuthValidation.validPassword(password)) {
            fieldError(
                R.id.auth_register_password,
                if (password.isEmpty()) R.string.auth_err_password_empty else R.string.auth_err_password_rule
            )
            return
        }
        if (password != confirm) {
            fieldError(R.id.auth_register_confirm_password, R.string.auth_err_password_mismatch)
            return
        }
        if (!requireView().findViewById<CheckBox>(R.id.auth_register_terms_checkbox).isChecked) {
            showError(R.id.auth_register_terms_error, getString(R.string.auth_err_terms_required))
            return
        }
        host.hideKeyboard()
        pendingEmail = email
        model.register(name, email, password)
    }

    private companion object {
        const val KEY_PENDING_EMAIL = "pending_register_email"
    }
}
