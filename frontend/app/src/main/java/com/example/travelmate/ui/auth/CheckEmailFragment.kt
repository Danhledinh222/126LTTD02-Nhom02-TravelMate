package com.example.travelmate.ui.auth

import android.os.Bundle
import android.view.View
import com.example.travelmate.R
import com.example.travelmate.data.repository.AuthRepository

/** Thông báo đã gửi email khôi phục Firebase hoặc cho phép đặt lại trực tiếp đối với tài khoản demo. */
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
        val root = view ?: return
        val isDemo = host.resetEmail.trim().equals(AuthRepository.DEMO_EMAIL, ignoreCase = true)
        text(R.id.auth_check_message_text).text = getString(
            if (isDemo) R.string.auth_check_message else R.string.auth_check_message_firebase,
            host.resetEmail
        )
        root.findViewById<View>(R.id.auth_check_demo_card).visibility =
            if (isDemo) View.VISIBLE else View.GONE
    }
}
