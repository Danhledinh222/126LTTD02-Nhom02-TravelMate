package com.example.travelmate.ui.admin

import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import android.widget.EditText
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
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminPlace
import com.example.travelmate.data.remote.AdminPlaceApiException
import com.example.travelmate.data.remote.AdminPlaceDraft
import com.example.travelmate.data.remote.AdminPlaceErrorReason
import com.example.travelmate.data.remote.AdminPlacePage
import com.example.travelmate.data.remote.AdminPlaceVisibilityFilter
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseUserInfo
import kotlinx.coroutines.CompletableDeferred
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AdminPlacesInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val admin = FirebaseSession.Identity.Online("places-admin", "places@example.org", "Admin", "admin")
    private val session = FirebaseSession(FakeAuth(admin)).apply { switchTo(admin) }
    private val overview = AdminOverview(5, 0, 2, emptyList())
    private val place = AdminPlace(
        id = "hoan_kiem",
        name = "Hồ Hoàn Kiếm",
        description = "Hồ tại trung tâm Hà Nội.",
        category = "culture",
        regionId = "ha_noi",
        regionName = "Hà Nội",
        countryCode = "VN",
        latitude = 21.0289,
        longitude = 105.8525,
        sourceUrl = "https://example.org/hoan-kiem",
        verifiedOn = "2025-03-01",
        isHidden = false,
        version = "v1"
    )

    @After
    fun clearInjection() {
        AdminDashboardActivity.debugSource = null
    }

    @Test
    fun bothScreensWithholdControlsUntilOverviewIsConfirmed() {
        val decision = CompletableDeferred<AdminOverview>()
        inject(overviewSource = { decision.await() })
        val assertWithheld = {
            onView(withId(R.id.btn_admin_places_add)).check(doesNotExist())
            onView(withId(R.id.et_admin_places_search)).check(doesNotExist())
            onView(withId(R.id.et_admin_place_name)).check(doesNotExist())
            onView(withId(R.id.btn_admin_place_form_submit)).check(doesNotExist())
        }
        ActivityScenario.launch(AdminPlacesActivity::class.java).use {
            onView(withText(R.string.admin_overview_loading)).check(matches(isDisplayed()))
            assertWithheld()
            decision.completeExceptionally(AdminRejectedException(403))
            instrumentation.waitForIdleSync()
            onView(withText(R.string.admin_overview_forbidden)).check(matches(isDisplayed()))
            assertWithheld()
        }
        launchForm(place.id).use {
            onView(withText(R.string.admin_overview_forbidden)).check(matches(isDisplayed()))
            assertWithheld()
        }
    }

    @Test
    fun regularFirebaseUserCannotLaunchEitherScreenDirectly() {
        session.switchTo(admin.copy(role = "user"))
        val checks = AtomicInteger()
        inject(overviewSource = { checks.incrementAndGet(); overview })
        for (screen in listOf(AdminPlacesActivity::class.java, AdminPlaceFormActivity::class.java)) {
            ActivityScenario.launch(screen).use { scenario ->
                val deadline = SystemClock.uptimeMillis() + 4000L
                while (scenario.state != Lifecycle.State.DESTROYED && SystemClock.uptimeMillis() < deadline) {
                    SystemClock.sleep(25L)
                }
                assertEquals(Lifecycle.State.DESTROYED, scenario.state)
            }
        }
        assertEquals(0, checks.get())
    }

    @Test
    fun dashboardOpensPlacesAndServerSearchFiltersAndPaginationKeepTheirScope() {
        val requests = mutableListOf<ListRequest>()
        val first = place.copy(isHidden = true)
        val second = first.copy(id = "van_mieu", name = "Văn Miếu")
        inject(AdminDashboardActivity.PlacesSource(list = { identity, q, category, region, visibility, page, size ->
            assertSame(admin, identity)
            assertNull(region)
            requests += ListRequest(q, category, visibility, page, size)
            val combined = q == "Hà Nội" && category == "culture" && visibility == AdminPlaceVisibilityFilter.HIDDEN
            AdminPlacePage(
                items = if (combined && page == 2) listOf(second) else listOf(first),
                page = page,
                pageSize = size,
                hasMore = combined && page == 1
            )
        }))
        ActivityScenario.launch(AdminDashboardActivity::class.java).use {
            tap(R.id.btn_admin_open_places)
            onView(withId(R.id.et_admin_places_search)).perform(scrollTo(), replaceText(" Hà Nội "), closeSoftKeyboard())
            tap(R.id.btn_admin_places_search)
            tap(R.id.chip_admin_places_vis_hidden)
            tap(R.id.chip_admin_places_cat_culture)
            onView(withText(first.name)).perform(scrollTo()).check(matches(isDisplayed()))
            tap(R.id.btn_admin_places_load_more)
            onView(withText(second.name)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText(first.name)).check(matches(withText(first.name)))
            onView(withId(R.id.btn_admin_places_load_more)).check(matches(not(isDisplayed())))
            instrumentation.runOnMainSync {
                assertEquals(listOf(
                    ListRequest(null, null, AdminPlaceVisibilityFilter.ALL, 1, 20),
                    ListRequest("Hà Nội", null, AdminPlaceVisibilityFilter.ALL, 1, 20),
                    ListRequest("Hà Nội", null, AdminPlaceVisibilityFilter.HIDDEN, 1, 20),
                    ListRequest("Hà Nội", "culture", AdminPlaceVisibilityFilter.HIDDEN, 1, 20),
                    ListRequest("Hà Nội", "culture", AdminPlaceVisibilityFilter.HIDDEN, 2, 20)
                ), requests)
            }
            onView(withId(R.id.btn_admin_places_back)).perform(click())
        }
    }

    @Test
    fun createFormValidatesBeforeSubmittingAndRefreshesListAfterSuccess() {
        val listCalls = AtomicInteger()
        val created = AtomicReference<AdminPlaceDraft>()
        inject(AdminDashboardActivity.PlacesSource(
            list = { _, _, _, _, _, page, size ->
                listCalls.incrementAndGet()
                AdminPlacePage(if (created.get() == null) emptyList() else listOf(place), page, size, false)
            },
            create = { identity, draft ->
                assertSame(admin, identity)
                created.set(draft)
                place
            }
        ))
        ActivityScenario.launch(AdminPlacesActivity::class.java).use {
            tap(R.id.btn_admin_places_add)
            onView(withId(R.id.et_admin_place_country_code)).check(matches(withText("VN")))
            tap(R.id.btn_admin_place_form_submit)
            assertFormError(R.string.admin_place_error_name)
            fill(R.id.et_admin_place_name, place.name)
            fill(R.id.et_admin_place_description, place.description)
            tap(R.id.rb_admin_place_cat_culture)
            fill(R.id.et_admin_place_region_id, place.regionId)
            fill(R.id.et_admin_place_region_name, place.regionName)
            fill(R.id.et_admin_place_latitude, "0")
            fill(R.id.et_admin_place_longitude, "0")
            fill(R.id.et_admin_place_source_url, place.sourceUrl)
            fill(R.id.et_admin_place_verified_on, place.verifiedOn)
            tap(R.id.btn_admin_place_form_submit)
            assertFormError(R.string.admin_place_error_coordinates)
            fill(R.id.et_admin_place_latitude, place.latitude.toString())
            fill(R.id.et_admin_place_longitude, place.longitude.toString())
            fill(R.id.et_admin_place_image_credit, "Nguồn ảnh")
            tap(R.id.btn_admin_place_form_submit)
            assertFormError(R.string.admin_place_error_image_incomplete)
            assertNull(created.get())
            fill(R.id.et_admin_place_image_credit, "")
            tap(R.id.btn_admin_place_form_submit)
            onView(withText(place.name)).perform(scrollTo()).check(matches(isDisplayed()))
            val draft = requireNotNull(created.get())
            assertEquals(place.name, draft.name)
            assertEquals("culture", draft.category)
            assertEquals("VN", draft.countryCode)
            assertNull(draft.id)
            assertNull(draft.imageUrl)
            assertEquals(2, listCalls.get())
        }
    }

    @Test
    fun editConflictRequiresReloadBeforeSavingWithCurrentVersion() {
        val latest = place.copy(name = "Hồ Hoàn Kiếm (đã cập nhật)", version = "v2")
        val loads = AtomicInteger()
        val sentVersions = mutableListOf<String>()
        inject(AdminDashboardActivity.PlacesSource(
            get = { identity, id ->
                assertSame(admin, identity)
                assertEquals(place.id, id)
                if (loads.incrementAndGet() == 1) place else latest
            },
            update = { identity, id, version, draft ->
                assertSame(admin, identity)
                assertEquals(place.id, id)
                assertNull(draft.id)
                sentVersions += version
                if (version == place.version) throw AdminPlaceApiException(409, AdminPlaceErrorReason.VERSION_CONFLICT)
                latest.copy(name = draft.name, version = "v3")
            }
        ))
        launchForm(place.id).use {
            onView(withId(R.id.et_admin_place_id)).check { view, error ->
                if (error != null) throw error
                val input = view as EditText
                assertEquals(place.id, input.text.toString())
                assertNull(input.keyListener)
            }
            fill(R.id.et_admin_place_name, "Chỉnh sửa cũ")
            tap(R.id.btn_admin_place_form_submit)
            onView(withId(R.id.tv_admin_place_conflict_message)).check(matches(isDisplayed()))
            onView(withId(R.id.btn_admin_place_form_submit)).check(matches(not(isEnabled())))
            assertEquals(1, loads.get())
            tap(R.id.btn_admin_place_reload_latest)
            onView(withId(R.id.et_admin_place_name)).check(matches(withText(latest.name)))
            onView(withId(R.id.layout_admin_place_conflict)).check(matches(not(isDisplayed())))
            fill(R.id.et_admin_place_name, "Chỉnh sửa mới")
            tap(R.id.btn_admin_place_form_submit)
            instrumentation.runOnMainSync { assertEquals(listOf("v1", "v2"), sentVersions) }
            assertEquals(2, loads.get())
        }
    }

    @Test
    fun hideAndRestoreRequireConfirmationAndConflictRefreshesWithoutReplaying() {
        var current = place
        val listCalls = AtomicInteger()
        val changes = mutableListOf<Pair<Boolean, String>>()
        inject(AdminDashboardActivity.PlacesSource(
            list = { _, _, _, _, _, page, size ->
                listCalls.incrementAndGet()
                AdminPlacePage(listOf(current), page, size, false)
            },
            setVisibility = { identity, id, hidden, version ->
                assertSame(admin, identity)
                assertEquals(place.id, id)
                changes += hidden to version
                if (version == "v1") {
                    current = current.copy(version = "v2")
                    throw AdminPlaceApiException(409, AdminPlaceErrorReason.VERSION_CONFLICT)
                }
                current = current.copy(isHidden = hidden, version = if (hidden) "v3" else "v4")
                current
            }
        ))
        ActivityScenario.launch(AdminPlacesActivity::class.java).use {
            confirmVisibility(R.string.admin_places_hide, R.string.admin_places_confirm_hide_title, confirm = false)
            assertEquals(1, listCalls.get())
            confirmVisibility(R.string.admin_places_hide, R.string.admin_places_confirm_hide_title)
            onView(withId(R.id.tv_admin_places_conflict)).perform(scrollTo())
                .check(matches(withText(R.string.admin_places_version_conflict_reloaded)))
            instrumentation.runOnMainSync { assertEquals(listOf(true to "v1"), changes) }
            assertEquals(2, listCalls.get())

            confirmVisibility(R.string.admin_places_hide, R.string.admin_places_confirm_hide_title)
            confirmVisibility(R.string.admin_places_restore, R.string.admin_places_confirm_restore_title)
            onView(withContentDescription("${context.getString(R.string.admin_places_hide)} ${place.name}"))
                .perform(scrollTo()).check(matches(isDisplayed()))
            instrumentation.runOnMainSync {
                assertEquals(listOf(true to "v1", true to "v2", false to "v3"), changes)
            }
            assertEquals(4, listCalls.get())
        }
    }

    private fun inject(
        places: AdminDashboardActivity.PlacesSource = AdminDashboardActivity.PlacesSource(),
        overviewSource: suspend (String) -> AdminOverview = { overview }
    ) {
        AdminDashboardActivity.debugSource = AdminDashboardActivity.Source(session, overviewSource, places = places)
    }

    private fun launchForm(id: String): ActivityScenario<AdminPlaceFormActivity> = ActivityScenario.launch(
        Intent(context, AdminPlaceFormActivity::class.java).putExtra(AdminPlaceFormActivity.EXTRA_PLACE_ID, id)
    )

    private fun tap(id: Int) = onView(withId(id)).perform(scrollTo(), click())

    private fun fill(id: Int, text: String) = onView(withId(id)).perform(scrollTo(), replaceText(text), closeSoftKeyboard())

    private fun assertFormError(message: Int) =
        onView(withId(R.id.tv_admin_place_form_error)).perform(scrollTo()).check(matches(withText(message)))

    private fun confirmVisibility(action: Int, title: Int, confirm: Boolean = true) {
        onView(withContentDescription("${context.getString(action)} ${place.name}")).perform(scrollTo(), click())
        onView(withText(title)).inRoot(isDialog()).check(matches(isDisplayed()))
        onView(withText(if (confirm) action else R.string.admin_create_user_cancel)).inRoot(isDialog()).perform(click())
    }

    private data class ListRequest(
        val query: String?, val category: String?, val visibility: AdminPlaceVisibilityFilter, val page: Int, val size: Int
    )

    private class FakeAuth(identity: FirebaseSession.Identity.Online) : AuthGateway {
        private val user = FirebaseUserInfo(identity.uid, identity.email, identity.name, null)
        override fun isConfigured() = true
        override fun currentUser() = user
        override fun signInWithEmail(email: String, password: String): Nothing = error("Unused")
        override fun createUserWithEmail(name: String, email: String, password: String): Nothing = error("Unused")
        override fun signInWithGoogleIdToken(idToken: String): Nothing = error("Unused")
        override fun sendPasswordResetEmail(email: String): Nothing = error("Unused")
        override fun updateDisplayName(name: String): Nothing = error("Unused")
        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): Nothing = error("Unused")
        override fun signOut(): Nothing = error("Unused")
    }
}
