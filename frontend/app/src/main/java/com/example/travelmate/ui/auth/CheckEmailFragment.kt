package com.example.travelmate.ui.auth

import android.os.Bundle
import android.view.View
import com.example.travelmate.R

/** Thông báo đã gửi email đặt lại mật khẩu qua Firebase. */
class CheckEmailFragment : AuthFormFragment(R.layout.auth_check_email) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        click(R.id.auth_check_back_to_login) { host.navigate(AuthActivity.Mode.LOGIN) }
        click(R.id.auth_check_try_other) {
            host.navigate(AuthActivity.Mode.FORGOT)
            host.forgotFragment.selectEmail()
        }
        updateEmail()
    }

    fun updateEmail() {
        if (view == null) return
        text(R.id.auth_check_message_text).text = getString(
            R.string.auth_check_message_firebase,
            host.resetEmail
        )
    }
}
