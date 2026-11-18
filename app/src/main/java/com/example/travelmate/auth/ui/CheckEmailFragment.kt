package com.example.travelmate.auth.ui

import android.os.Bundle
import android.view.View
import com.example.travelmate.R

/** Giải thích rằng việc khôi phục được thực hiện trên thiết bị này, không qua email. */
class CheckEmailFragment : AuthFormFragment(R.layout.auth_check_email) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        click(R.id.auth_check_back_to_login) { host.navigate(AuthActivity.Mode.LOGIN) }
        click(R.id.auth_check_try_other) {
            host.navigate(AuthActivity.Mode.FORGOT)
            host.forgotFragment.selectEmail()
        }
        click(R.id.auth_check_open_demo) { host.showResetDialog() }
        updateEmail()
    }

    fun updateEmail() {
        if (view != null) text(R.id.auth_check_message_text).text = getString(R.string.auth_check_message, host.resetEmail)
    }
}
