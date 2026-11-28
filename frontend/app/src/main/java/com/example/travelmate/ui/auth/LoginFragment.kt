package com.example.travelmate.ui.auth

import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.fragment.app.activityViewModels
import com.example.travelmate.R
import com.example.travelmate.data.remote.AndroidFirebaseAuthGateway
import com.example.travelmate.data.repository.AuthActionResult
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Biểu mẫu đăng nhập bằng email hoặc Google, giữ lại bản nháp khi activity chuyển chế độ. */
class LoginFragment : AuthFormFragment(R.layout.auth_login) {
    private val model: LoginViewModel by activityViewModels()
    private var launchingGoogle = false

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
        click(R.id.auth_google) { launchGoogleSignIn() }
        click(R.id.auth_facebook) { host.showSocialInfo() }
        click(R.id.auth_guest) { host.authRepository.enterGuest(); host.openHome() }

        model.state.observe(viewLifecycleOwner) { state ->
            view.findViewById<View>(R.id.auth_login_submit).isEnabled = !state.busy && !launchingGoogle
            view.findViewById<View>(R.id.auth_google).isEnabled = !state.busy && !launchingGoogle
            state.loginResult?.let { result ->
                model.consumeLoginResult()
                when (result) {
                    is AuthActionResult.Success -> host.openHome()
                    is AuthActionResult.Failure -> showNotice(result.message)
                }
            }
        }
    }

    private fun submit() {
        if (model.state.value?.busy == true || launchingGoogle) return
        val email = value(R.id.auth_login_email).trim()
        if (!validEmail(email, R.id.auth_login_email)) return
        val password = value(R.id.auth_login_password)
        if (password.isEmpty()) {
            fieldError(R.id.auth_login_password, R.string.auth_err_password_empty)
            return
        }
        showNotice("")
        host.hideKeyboard()
        val remember = requireView().findViewById<CheckBox>(R.id.auth_remember).isChecked
        model.login(email, password, remember)
    }

    private fun launchGoogleSignIn() {
        if (model.state.value?.busy == true || launchingGoogle) return
        val activity = activity ?: return
        val webClientId = AndroidFirebaseAuthGateway.resolveGoogleWebClientId(activity)
        if (webClientId.isNullOrBlank()) {
            showNotice(getString(R.string.auth_err_google_not_configured))
            return
        }
        showNotice("")
        host.hideKeyboard()
        launchingGoogle = true
        view?.findViewById<View>(R.id.auth_login_submit)?.isEnabled = false
        view?.findViewById<View>(R.id.auth_google)?.isEnabled = false

        val remember = requireView().findViewById<CheckBox>(R.id.auth_remember).isChecked
        val googleOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleOption)
            .build()

        CredentialManager.create(activity).getCredentialAsync(
            context = activity,
            request = request,
            cancellationSignal = null,
            executor = ContextCompat.getMainExecutor(activity),
            callback = object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    launchingGoogle = false
                    updateGoogleButtonState()
                    val credential = result.credential
                    if (credential is CustomCredential &&
                        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                    ) {
                        val idToken = runCatching {
                            GoogleIdTokenCredential.createFrom(credential.data).idToken
                        }.getOrNull()
                        if (!idToken.isNullOrBlank()) {
                            model.loginWithGoogle(idToken, remember)
                            return
                        }
                    }
                    showNotice(getString(R.string.auth_err_google_failed))
                }

                override fun onError(e: GetCredentialException) {
                    launchingGoogle = false
                    updateGoogleButtonState()
                    if (e is GetCredentialCancellationException) return
                    val messageRes = if (e is NoCredentialException) {
                        R.string.auth_err_google_no_credential
                    } else {
                        R.string.auth_err_google_failed
                    }
                    showNotice(getString(messageRes))
                }
            }
        )
    }

    private fun updateGoogleButtonState() {
        val busy = model.state.value?.busy == true || launchingGoogle
        view?.findViewById<View>(R.id.auth_login_submit)?.isEnabled = !busy
        view?.findViewById<View>(R.id.auth_google)?.isEnabled = !busy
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
