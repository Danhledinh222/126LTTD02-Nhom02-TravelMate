package com.example.travelmate.ui.common

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatActivity
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.ui.auth.AuthActivity

/** Kiểm tra phiên trước khi khôi phục màn hình và mỗi khi quay lại ứng dụng. */
abstract class SignedInActivity(@param:StyleRes private val contentTheme: Int = 0) : AppCompatActivity() {
    private val auth by lazy { AuthRepository.from(this) }
    protected var hasVerifiedSession: Boolean = false
        private set

    final override fun onCreate(savedInstanceState: Bundle?) {
        if (contentTheme != 0) setTheme(contentTheme)
        val signedIn = auth.isSignedIn()
        hasVerifiedSession = signedIn
        // Không khôi phục Fragment hoặc bản nháp của màn hình cũ khi phiên đã mất.
        super.onCreate(if (signedIn) savedInstanceState else null)
        if (signedIn) onSignedInCreate(savedInstanceState) else redirectToLogin()
    }

    protected open fun onSignedInCreate(savedInstanceState: Bundle?) = Unit

    final override fun onStart() {
        requireSession()
        super.onStart()
    }

    final override fun onResume() {
        val signedIn = requireSession()
        super.onResume()
        if (signedIn) onSignedInResume()
    }

    protected open fun onSignedInResume() = Unit

    final override fun onNewIntent(intent: Intent) {
        if (!requireSession()) return
        super.onNewIntent(intent)
        onSignedInNewIntent(intent)
    }

    protected open fun onSignedInNewIntent(intent: Intent) = Unit

    final override fun onSaveInstanceState(outState: Bundle) {
        if (hasVerifiedSession && auth.isSignedIn()) onSignedInSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }

    protected open fun onSignedInSaveInstanceState(outState: Bundle) = Unit

    private fun requireSession(): Boolean {
        if (isFinishing || isDestroyed) return false
        if (auth.isSignedIn()) return true
        redirectToLogin()
        return false
    }

    private fun redirectToLogin() {
        window.decorView.visibility = View.INVISIBLE
        startActivity(AuthActivity.taskIntent(this))
        finish()
    }
}
