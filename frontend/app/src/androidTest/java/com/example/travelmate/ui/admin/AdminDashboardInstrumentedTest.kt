package com.example.travelmate.ui.admin

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withResourceName
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminCategoryCount
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseUserInfo
import com.example.travelmate.ui.review.ReviewsActivity
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AdminDashboardInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val auth = FakeAuthGateway()
    private val session = FirebaseSession(auth)
    private val admin = online(ADMIN_UID, role = "admin")
    private val overview = AdminOverview(
        userCount = 42,
        lockedUserCount = 3,
        placeCount = 11,
        categories = listOf(
            AdminCategoryCount("beach", 2),
            AdminCategoryCount("nature", 7),
            AdminCategoryCount("food", 0),
            AdminCategoryCount("culture", 2)
        )
    )

    @After
    fun clearInjection() {
        AdminDashboardActivity.debugSource = null
    }

    @Test
    fun showsLoadingThenBackendCountsWithNoLegacyNavigation() {
        val response = CompletableDeferred<AdminOverview>()
        val requestedUid = AtomicReference<String>()
        signIn(admin)
        launch { uid ->
            requestedUid.set(uid)
            response.await()
        }.use {
            onView(withText(R.string.admin_overview_loading)).check(matches(isDisplayed()))
            assertNoMetrics()
            assertEquals(ADMIN_UID, requestedUid.get())

            response.complete(overview)
            instrumentation.waitForIdleSync()
            assertCount(R.id.tv_metric_users_count, 42)
            assertCount(R.id.tv_metric_locked_users_count, 3)
            assertCount(R.id.tv_metric_destinations_count, 11)
            assertCategory("Biển", 2)
            assertCategory("Thiên nhiên", 7)
            assertCategory("Ẩm thực", 0)
            assertCategory("Văn hóa", 2)
            onView(withText(R.string.admin_overview_loading)).check(doesNotExist())
            onView(withId(R.id.btn_admin_open_create_user)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.btn_admin_open_places)).perform(scrollTo()).check(matches(withText(R.string.admin_places_open_button)))
            onView(withText(R.string.admin_overview_reviews_unavailable))
                .perform(scrollTo()).check(matches(isDisplayed()))
            onView(withResourceName("admin_bottom_nav_root")).check(doesNotExist())
        }
    }

    @Test
    fun reloadFailureClearsOldCountsAndRetryLoadsEmptyOverview() {
        val calls = AtomicInteger()
        val failure = CompletableDeferred<AdminOverview>()
        signIn(admin)
        launch { uid ->
            assertEquals(ADMIN_UID, uid)
            when (calls.incrementAndGet()) {
                1 -> overview
                2 -> failure.await()
                3 -> AdminOverview(0, 0, 0, overview.categories.map { it.copy(count = 0) })
                else -> error("Unexpected overview request")
            }
        }.use { scenario ->
            assertCount(R.id.tv_metric_users_count, 42)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            onView(withText(R.string.admin_overview_loading)).check(matches(isDisplayed()))
            assertNoMetrics()

            failure.completeExceptionally(IOException("Raw failure details must not reach the UI"))
            instrumentation.waitForIdleSync()
            onView(withText(R.string.admin_overview_load_error)).check(matches(isDisplayed()))
            onView(withText("Raw failure details must not reach the UI")).check(doesNotExist())
            assertNoMetrics()

            onView(withText(R.string.admin_overview_retry)).perform(scrollTo(), click())
            onView(withText(R.string.admin_overview_empty)).check(matches(isDisplayed()))
            onView(withText(R.string.admin_overview_categories_empty)).perform(scrollTo())
                .check(matches(isDisplayed()))
            onView(withText(R.string.admin_overview_load_error)).check(doesNotExist())
            assertCount(R.id.tv_metric_users_count, 0)
            assertCount(R.id.tv_metric_locked_users_count, 0)
            assertCount(R.id.tv_metric_destinations_count, 0)
            assertEquals(3, calls.get())
        }
    }

    @Test
    fun serverCanDenyAccessEvenWhenLocalRoleIsAdmin() {
        signIn(admin)
        for ((statusCode, message) in listOf(
            401 to R.string.admin_overview_auth_required,
            403 to R.string.admin_overview_forbidden
        )) {
            launch { throw AdminRejectedException(statusCode) }.use {
                onView(withText(message)).check(matches(isDisplayed()))
                assertNoMetrics()
                onView(withText(R.string.admin_overview_retry)).check(doesNotExist())
            }
        }
    }

    @Test
    fun responseForOldUidIsNotRenderedAfterAccountSwitch() {
        val response = CompletableDeferred<AdminOverview>()
        signIn(admin)
        launch { response.await() }.use { scenario ->
            onView(withText(R.string.admin_overview_loading)).check(matches(isDisplayed()))
            val content = AtomicReference<ViewGroup>()
            scenario.onActivity { activity ->
                content.set(activity.findViewById(R.id.admin_overview_content))
                signIn(online("another-admin-uid", role = "admin"))
                response.complete(overview)
            }
            assertDestroyed(scenario)
            instrumentation.runOnMainSync { assertEquals(0, content.get().childCount) }
        }
    }

    @Test
    fun roleLossClearsAnAlreadyRenderedOverviewWithoutAnotherRequest() {
        val calls = AtomicInteger()
        signIn(admin)
        launch {
            calls.incrementAndGet()
            overview
        }.use { scenario ->
            assertCount(R.id.tv_metric_users_count, 42)
            val content = AtomicReference<ViewGroup>()
            scenario.onActivity { activity ->
                content.set(activity.findViewById(R.id.admin_overview_content))
                session.switchTo(admin.copy(role = "user"))
            }
            assertDestroyed(scenario)
            instrumentation.runOnMainSync { assertEquals(0, content.get().childCount) }
            assertEquals(1, calls.get())
        }
    }

    @Test
    fun excludedSessionsCannotLoadTheOverview() {
        val calls = AtomicInteger()
        val verifyRejected = {
            launch {
                calls.incrementAndGet()
                overview
            }.use { assertDestroyed(it) }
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
        assertEquals(0, calls.get())
    }

    @Test
    fun explicitIntentsCannotOpenLegacyAdminScreensAndUserReviewsRemainRegistered() {
        signIn(admin)
        val legacyScreens = listOf(
            "destination.AdminDestinationListActivity", "destination.AdminDestinationEditActivity",
            "category.AdminCategoryListActivity", "category.AdminCategoryEditActivity",
            "user.AdminUserListActivity", "user.AdminUserDetailActivity", "user.AdminUserEditActivity",
            "review.AdminReviewListActivity"
        )
        launch { overview }.use {
            for (screen in legacyScreens) {
                val directIntent = Intent().setClassName(context, "com.example.travelmate.ui.admin.$screen")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                assertThrows(screen, ActivityNotFoundException::class.java) {
                    context.startActivity(directIntent)
                }
            }
            @Suppress("DEPRECATION")
            val dashboardInfo = context.packageManager.getActivityInfo(
                ComponentName(context, AdminDashboardActivity::class.java), 0
            )
            assertFalse(dashboardInfo.exported)
            @Suppress("DEPRECATION")
            val createUserInfo = context.packageManager.getActivityInfo(
                ComponentName(context, AdminCreateUserActivity::class.java), 0
            )
            assertFalse(createUserInfo.exported)
            for (screen in listOf(AdminPlacesActivity::class.java, AdminPlaceFormActivity::class.java)) {
                @Suppress("DEPRECATION")
                val info = context.packageManager.getActivityInfo(ComponentName(context, screen), 0)
                assertFalse(info.exported)
            }
            assertNotNull(Intent(context, ReviewsActivity::class.java).resolveActivity(context.packageManager))
        }
    }

    @Test
    fun createAccountEntryOpensFormAfterConfirmedOverview() {
        signIn(admin)
        launch { overview }.use {
            onView(withId(R.id.btn_admin_open_create_user)).perform(scrollTo(), click())
            instrumentation.waitForIdleSync()
            onView(withId(R.id.et_admin_create_email)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.btn_admin_create_submit)).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }

    private fun launch(source: suspend (String) -> AdminOverview): ActivityScenario<AdminDashboardActivity> {
        AdminDashboardActivity.debugSource = AdminDashboardActivity.Source(session, source)
        return ActivityScenario.launch(AdminDashboardActivity::class.java)
    }

    private fun signIn(identity: FirebaseSession.Identity.Online, anonymous: Boolean = false) {
        auth.user = FirebaseUserInfo(identity.uid, identity.email, identity.name, null, anonymous)
        session.switchTo(identity)
    }

    private fun online(uid: String, role: String) =
        FirebaseSession.Identity.Online(uid, "admin@example.org", "Admin", role)

    private fun assertNoMetrics() {
        onView(withId(R.id.tv_metric_users_count)).check(doesNotExist())
        onView(withId(R.id.tv_metric_locked_users_count)).check(doesNotExist())
        onView(withId(R.id.tv_metric_destinations_count)).check(doesNotExist())
        onView(withId(R.id.btn_admin_open_create_user)).check(doesNotExist())
        onView(withId(R.id.btn_admin_open_places)).check(doesNotExist())
    }

    private fun assertCount(id: Int, value: Int) {
        onView(withId(id)).check(matches(withText(value.toString())))
    }

    private fun assertCategory(label: String, count: Int) {
        onView(withText(label)).check { view, error ->
            if (error != null) throw error
            val row = requireNotNull(view).parent as ViewGroup
            assertEquals(count.toString(), (row.getChildAt(1) as TextView).text.toString())
            assertFalse(row.isClickable)
        }
    }

    private fun assertDestroyed(scenario: ActivityScenario<AdminDashboardActivity>) {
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
