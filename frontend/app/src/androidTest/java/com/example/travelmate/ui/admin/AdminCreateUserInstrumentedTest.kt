package com.example.travelmate.ui.admin

import android.os.SystemClock
import android.view.ViewGroup
import android.widget.EditText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.isNotChecked
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminAccountCreateErrorReason
import com.example.travelmate.data.remote.AdminAccountCreateException
import com.example.travelmate.data.remote.AdminAccountRole
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.CreatedAdminAccount
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseUserInfo
import com.example.travelmate.data.remote.NewAdminAccount
import kotlinx.coroutines.CompletableDeferred
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AdminCreateUserInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val auth = FakeAuthGateway()
    private val session = FirebaseSession(auth)
    private val admin = online(ADMIN_UID, role = "admin")
    private val overview = AdminOverview(
        userCount = 10,
        lockedUserCount = 1,
        placeCount = 5,
        categories = emptyList()
    )

    @After
    fun clearInjection() {
        AdminDashboardActivity.debugSource = null
    }

    @Test
    fun excludedSessionsCannotOpenCreateUserDirectly() {
        val overviewCalls = AtomicInteger()
        val createCalls = AtomicInteger()
        val verifyRejected = {
            launch(
                overviewSource = {
                    overviewCalls.incrementAndGet()
                    overview
                },
                createSource = { _, _ ->
                    createCalls.incrementAndGet()
                    error("Must not create")
                }
            ).use { assertDestroyed(it) }
        }

        for (identity in listOf(
            FirebaseSession.Identity.SignedOut,
            FirebaseSession.Identity.Guest,
            FirebaseSession.Identity.Demo("Demo")
        )) {
            session.switchTo(identity)
            verifyRejected()
        }
        signIn(online(ADMIN_UID, role = "user"))
        verifyRejected()
        signIn(admin, anonymous = true)
        verifyRejected()
        assertEquals(0, overviewCalls.get())
        assertEquals(0, createCalls.get())
    }

    @Test
    fun serverDenialDuringOverviewCheckPreventsFormRender() {
        signIn(admin)
        for ((statusCode, message) in listOf(
            401 to R.string.admin_overview_auth_required,
            403 to R.string.admin_overview_forbidden
        )) {
            launch(overviewSource = { throw AdminRejectedException(statusCode) }).use {
                onView(withText(message)).check(matches(isDisplayed()))
                onView(withId(R.id.et_admin_create_email)).check(doesNotExist())
                onView(withId(R.id.btn_admin_create_submit)).check(doesNotExist())
            }
        }
    }

    @Test
    fun requiresOutOfBandEmailAttestationAndResetsWhenEmailChanges() {
        val createCalls = AtomicInteger()
        signIn(admin)
        launch(createSource = { _, _ ->
            createCalls.incrementAndGet()
            error("Unexpected create")
        }).use {
            fillForm("new.user@example.org", "Nguyen Van A", "Initial123")
            onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo(), click())
            onView(withId(R.id.tv_admin_create_error))
                .perform(scrollTo())
                .check(matches(withText(R.string.admin_create_user_error_attestation)))
            onView(withId(R.id.et_admin_create_password))
                .perform(scrollTo())
                .check(matches(withText("")))
            assertEquals(0, createCalls.get())

            onView(withId(R.id.cb_admin_create_email_verified)).perform(scrollTo(), click())
            onView(withId(R.id.et_admin_create_email))
                .perform(scrollTo(), replaceText("edited@example.org"), closeSoftKeyboard())
            onView(withId(R.id.cb_admin_create_email_verified))
                .perform(scrollTo())
                .check(matches(isNotChecked()))
        }
    }

    @Test
    fun userSubmitClearsPasswordShowsPendingAndRendersConfirmedServerResult() {
        val deferred = CompletableDeferred<CreatedAdminAccount>()
        val capturedEmail = AtomicReference<String>()
        val capturedRole = AtomicReference<AdminAccountRole>()
        val capturedAccount = AtomicReference<NewAdminAccount>()
        val createCalls = AtomicInteger()

        signIn(admin)
        launch(createSource = { identity, account ->
            assertTrue(identity === admin)
            createCalls.incrementAndGet()
            capturedEmail.set(account.email)
            capturedRole.set(account.role)
            capturedAccount.set(account)
            val payload = account.consumePayload()
            assertEquals("new.user@example.org", payload.getString("email"))
            assertEquals("Initial123", payload.getString("password"))
            assertEquals("Nguyen Van A", payload.getString("name"))
            assertEquals("user", payload.getString("role"))
            deferred.await()
        }).use {
            fillForm("New.User@Example.org", "Nguyen Van A", "Initial123")
            onView(withId(R.id.cb_admin_create_email_verified)).perform(scrollTo(), click())
            onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo(), click())

            onView(withId(R.id.layout_admin_create_pending)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.btn_admin_create_submit)).check(matches(not(isEnabled())))
            onView(withId(R.id.et_admin_create_password)).perform(scrollTo()).check(matches(withText("")))
            onView(withId(R.id.layout_admin_create_result)).check(doesNotExist())
            assertEquals(1, createCalls.get())
            assertFalse(capturedAccount.get().hasPendingPassword())

            deferred.complete(
                CreatedAdminAccount(
                    uid = "created-uid-1",
                    email = "new.user@example.org",
                    name = "Nguyen Van A",
                    role = AdminAccountRole.USER
                )
            )
            instrumentation.waitForIdleSync()

            onView(withId(R.id.layout_admin_create_result)).check(matches(isDisplayed()))
            onView(withId(R.id.tv_admin_created_uid)).check(matches(withText(containsString("created-uid-1"))))
            onView(withId(R.id.tv_admin_created_email)).check(matches(withText(containsString("new.user@example.org"))))
            onView(withId(R.id.tv_admin_created_name)).check(matches(withText(containsString("Nguyen Van A"))))
            onView(withId(R.id.et_admin_create_password)).check(doesNotExist())
            assertEquals("new.user@example.org", capturedEmail.get())
            assertEquals(AdminAccountRole.USER, capturedRole.get())
        }
    }

    @Test
    fun adminRoleRequiresSeparateConfirmationBeforeCallingServer() {
        val createCalls = AtomicInteger()
        val capturedRole = AtomicReference<AdminAccountRole>()
        signIn(admin)
        launch(createSource = { _, account ->
            createCalls.incrementAndGet()
            capturedRole.set(account.role)
            account.consumePayload()
            CreatedAdminAccount("created-admin-1", account.email, account.name, account.role)
        }).use {
            fillForm("second.admin@example.org", "Admin Two", "SecurePass9")
            onView(withId(R.id.rb_admin_create_role_admin)).perform(scrollTo(), click())
            onView(withText(R.string.admin_create_user_role_admin_warning))
                .perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.cb_admin_create_email_verified)).perform(scrollTo(), click())
            onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo(), click())

            onView(withText(R.string.admin_create_user_confirm_admin_title))
                .inRoot(isDialog()).check(matches(isDisplayed()))
            assertEquals(0, createCalls.get())
            onView(withText(R.string.admin_create_user_cancel))
                .inRoot(isDialog()).perform(click())
            instrumentation.waitForIdleSync()
            assertEquals(0, createCalls.get())

            onView(withId(R.id.et_admin_create_password))
                .perform(scrollTo(), replaceText("SecurePass9"), closeSoftKeyboard())
            onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo(), click())
            onView(withText(R.string.admin_create_user_confirm_admin_action))
                .inRoot(isDialog()).perform(click())
            instrumentation.waitForIdleSync()

            assertEquals(1, createCalls.get())
            assertEquals(AdminAccountRole.ADMIN, capturedRole.get())
            onView(withId(R.id.tv_admin_created_uid)).check(matches(withText(containsString("created-admin-1"))))
        }
    }

    @Test
    fun sanitizedErrorsAndRejectionsNeverShowOptimisticSuccess() {
        val failures = ArrayDeque<Throwable>(
            listOf(
                AdminAccountCreateException(AdminAccountCreateErrorReason.DUPLICATE_EMAIL),
                AdminAccountCreateException(AdminAccountCreateErrorReason.VALIDATION),
                IOException("raw-secret-detail"),
                AdminRejectedException(403)
            )
        )
        signIn(admin)
        launch(createSource = { _, account ->
            account.clearPassword()
            throw failures.removeFirst()
        }).use {
            val expectedMessages = listOf(
                R.string.admin_create_user_error_duplicate,
                R.string.admin_create_user_error_validation,
                R.string.admin_create_user_error_unavailable
            )
            for (expected in expectedMessages) {
                fillForm("dup@example.org", "Duplicate User", "Initial123")
                onView(withId(R.id.cb_admin_create_email_verified)).perform(scrollTo(), click())
                onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo(), click())
                instrumentation.waitForIdleSync()

                onView(withId(R.id.tv_admin_create_error))
                    .perform(scrollTo()).check(matches(withText(expected)))
                onView(withText("raw-secret-detail")).check(doesNotExist())
                onView(withId(R.id.layout_admin_create_result)).check(doesNotExist())
            }

            fillForm("dup@example.org", "Duplicate User", "Initial123")
            onView(withId(R.id.cb_admin_create_email_verified)).perform(scrollTo(), click())
            onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo(), click())
            instrumentation.waitForIdleSync()

            onView(withText(R.string.admin_overview_forbidden)).check(matches(isDisplayed()))
            onView(withId(R.id.et_admin_create_email)).check(doesNotExist())
        }
    }

    @Test
    fun pauseClearsPasswordInputAndRemovesSensitiveViews() {
        signIn(admin)
        launch().use { scenario ->
            fillForm("pause@example.org", "Pause User", "Sensitive123")
            val passwordRef = AtomicReference<EditText>()
            val contentRef = AtomicReference<ViewGroup>()
            scenario.onActivity { activity ->
                passwordRef.set(activity.findViewById(R.id.et_admin_create_password))
                contentRef.set(activity.findViewById(R.id.admin_create_user_content))
            }

            scenario.moveToState(Lifecycle.State.STARTED)
            instrumentation.runOnMainSync {
                assertEquals("", passwordRef.get().text.toString())
                assertEquals(0, contentRef.get().childCount)
            }

            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            onView(withId(R.id.et_admin_create_password))
                .perform(scrollTo()).check(matches(withText("")))
        }
    }

    @Test
    fun pauseDuringInFlightCreateShowsUncertainOutcomeWarningOnResume() {
        val pending = CompletableDeferred<CreatedAdminAccount>()
        val capturedAccount = AtomicReference<NewAdminAccount>()
        signIn(admin)
        launch(createSource = { _, account ->
            capturedAccount.set(account)
            pending.await()
        }).use { scenario ->
            fillForm("flight@example.org", "In Flight", "Sensitive123")
            onView(withId(R.id.cb_admin_create_email_verified)).perform(scrollTo(), click())
            onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo(), click())
            onView(withId(R.id.layout_admin_create_pending)).perform(scrollTo()).check(matches(isDisplayed()))

            scenario.moveToState(Lifecycle.State.STARTED)
            assertFalse(capturedAccount.get().hasPendingPassword())

            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            onView(withId(R.id.tv_admin_create_error))
                .perform(scrollTo())
                .check(matches(withText(R.string.admin_create_user_error_unavailable)))
        }
    }

    private fun fillForm(email: String, name: String, password: String) {
        onView(withId(R.id.et_admin_create_email))
            .perform(scrollTo(), replaceText(email), closeSoftKeyboard())
        onView(withId(R.id.et_admin_create_name))
            .perform(scrollTo(), replaceText(name), closeSoftKeyboard())
        onView(withId(R.id.et_admin_create_password))
            .perform(scrollTo(), replaceText(password), closeSoftKeyboard())
    }

    private fun launch(
        overviewSource: suspend (String) -> AdminOverview = { overview },
        createSource: suspend (FirebaseSession.Identity.Online, NewAdminAccount) -> CreatedAdminAccount = { _, _ ->
            error("Unexpected create")
        }
    ): ActivityScenario<AdminCreateUserActivity> {
        AdminDashboardActivity.debugSource = AdminDashboardActivity.Source(session, overviewSource, createSource)
        return ActivityScenario.launch(AdminCreateUserActivity::class.java)
    }

    private fun signIn(identity: FirebaseSession.Identity.Online, anonymous: Boolean = false) {
        auth.user = FirebaseUserInfo(identity.uid, identity.email, identity.name, null, anonymous)
        session.switchTo(identity)
    }

    private fun online(uid: String, role: String) =
        FirebaseSession.Identity.Online(uid, "admin@example.org", "Admin", role)

    private fun assertDestroyed(scenario: ActivityScenario<AdminCreateUserActivity>) {
        val deadline = SystemClock.uptimeMillis() + 4_000L
        while (scenario.state != Lifecycle.State.DESTROYED && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(25L)
        }
        assertEquals(Lifecycle.State.DESTROYED, scenario.state)
    }

    private class FakeAuthGateway : AuthGateway {
        @Volatile var user: FirebaseUserInfo? = null
        override fun isConfigured() = true
        override fun currentUser() = user
        override fun signInWithEmail(email: String, password: String): Nothing = error("Unused")
        override fun createUserWithEmail(name: String, email: String, password: String): Nothing = error("Unused")
        override fun signInWithGoogleIdToken(idToken: String): Nothing = error("Unused")
        override fun sendPasswordResetEmail(email: String): Nothing = error("Unused")
        override fun updateDisplayName(name: String): Nothing = error("Unused")
        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): Nothing = error("Unused")
        override fun signOut() { user = null }
    }

    private companion object {
        const val ADMIN_UID = "test-admin-uid"
    }
}
