package com.example.travelmate

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ListView
import android.widget.ScrollView
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.PerformException
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withHint
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.util.HumanReadables
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.preferences.OnboardingStore
import com.example.travelmate.data.remote.AndroidFirebaseAuthGateway
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.ui.onboarding.OnboardingActivity
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.TypeSafeMatcher
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * Kiểm thử UI end-to-end khi có Firebase cấu hình thật và backend cục bộ đang chạy:
 * đăng ký/đăng nhập Email, quản lý chuyến đi giữa hai tài khoản và đồng bộ hồ sơ sau khi đăng nhập lại.
 * Chỉ chạy khi truyền instrumentation argument travelmateLiveSmoke=true: các bài test tạo tài khoản test thật.
 */
@RunWith(AndroidJUnit4::class)
class LiveFirebaseUiFlowInstrumentedTest {

    @Before
    fun verifyLivePrerequisitesAndReset() {
        assumeTrue(
            "Chỉ chạy kiểm thử live Firebase khi truyền -Pandroid.testInstrumentationRunnerArguments.travelmateLiveSmoke=true.",
            InstrumentationRegistry.getArguments().getString("travelmateLiveSmoke") == "true"
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "Bỏ qua test live Firebase vì chưa cấu hình Firebase client.",
            AndroidFirebaseAuthGateway(context).isConfigured()
        )
        assumeTrue(
            "Bỏ qua test live Firebase vì backend cục bộ chưa phản hồi.",
            isBackendReachable()
        )
        AuthRepository.from(context).logout()
        OnboardingStore(context).reset()
    }

    @Test
    fun liveFirebaseEmailAuth_tripCrudAndTwoAccountIsolation_workEndToEnd() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
        val emailA = "tm.live.a.$suffix@example.com"
        val emailB = "tm.live.b.$suffix@example.com"
        val password = "Tm9!${UUID.randomUUID()}"
        val editedNameA = "Đà Nẵng Live ${suffix.take(5)}"

        val launchIntent = Intent(context, OnboardingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }

        ActivityScenario.launch<OnboardingActivity>(launchIntent).use {
            // 1. Onboarding -> Auth
            waitForView(withId(R.id.onboarding_skip))
            onView(withId(R.id.onboarding_skip)).perform(click())

            // 2. Đăng ký tài khoản A qua Firebase + đồng bộ SQL Server
            registerAccount("Live User A", emailA, password)

            // 3. Đăng nhập tài khoản A -> MainActivity
            loginAccount(emailA, password)

            // 4. Tạo & sửa chuyến đi trên tài khoản A
            waitForView(withId(R.id.tab_trips))
            onView(withId(R.id.tab_trips)).perform(click())

            waitForView(withText("+ Tạo chuyến đi"), timeoutMs = 8_000L)
            onView(withText("+ Tạo chuyến đi")).perform(click())

            waitForView(withText("Tự lên lịch trình"))
            onView(withText("Tự lên lịch trình")).perform(click())

            waitForView(withContentDescription("Đà Nẵng, chọn"), timeoutMs = 15_000L)
            onView(withContentDescription("Đà Nẵng, chọn")).perform(scrollIntoView(), click())
            onView(withText("Tiếp tục")).perform(click())

            waitForView(withText("Bạn sẽ đi khi nào?"))
            val startCal = Calendar.getInstance()
            val endCal = (startCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 2) }
            val startLabel = TripDates.label(TripDates.iso(startCal))
            val endLabel = TripDates.label(TripDates.iso(endCal))
            val expectedDuration = "3 ngày 2 đêm"
            val expectedDateRange = "$startLabel – $endLabel"

            onView(withContentDescription("Chọn ngày $startLabel")).perform(scrollIntoView(), click())
            if (endCal.get(Calendar.MONTH) != startCal.get(Calendar.MONTH) ||
                endCal.get(Calendar.YEAR) != startCal.get(Calendar.YEAR)
            ) {
                onView(withContentDescription("Tháng sau")).perform(scrollIntoView(), click())
            }
            onView(withContentDescription("Chọn ngày $endLabel")).perform(scrollIntoView(), click())
            onView(withText("Tiếp tục")).perform(click())

            waitForView(withText("Tiếp tục"))
            onView(withText("Tiếp tục")).perform(click())

            waitForView(withText("Xem địa điểm phù hợp"))
            onView(withText("Xem địa điểm phù hợp")).perform(click())

            waitForView(withContentDescription("Chọn Biển Mỹ Khê"), timeoutMs = 15_000L)
            onView(withContentDescription("Chọn Biển Mỹ Khê")).perform(scrollIntoView(), click())
            onView(withText("Tạo lịch trình")).perform(click())

            waitForView(withText("Lưu chuyến đi"), timeoutMs = 6_000L)
            onView(withText("Lưu chuyến đi")).perform(click())

            waitForView(withText("Chuyến đi đã sẵn sàng!"), timeoutMs = 15_000L)
            onView(withText("Xem chuyến đi  →")).perform(scrollIntoView(), click())

            waitForView(withText("Chi tiết chuyến đi"), timeoutMs = 8_000L)
            onView(withContentDescription("Chỉnh sửa")).perform(scrollIntoView(), click())

            waitForView(withText("Lưu thay đổi"), timeoutMs = 5_000L)
            onView(withText("···")).perform(click())
            waitForView(withText("Đổi tên chuyến đi"))
            onView(withText("Đổi tên chuyến đi")).perform(click())

            waitForView(withHint("Tên chuyến đi"), inDialog = true)
            onView(withHint("Tên chuyến đi")).inRoot(isDialog()).perform(replaceText(editedNameA), closeSoftKeyboard())
            onView(withText("Lưu")).inRoot(isDialog()).perform(click())

            waitForView(withText("Lưu thay đổi"))
            onView(withText("Lưu thay đổi")).perform(click())

            waitForView(withText("Chuyến đi đã sẵn sàng!"), timeoutMs = 15_000L)
            onView(withText(editedNameA)).perform(scrollIntoView()).check(matches(isDisplayed()))
            onView(withText("Xem chuyến đi  →")).perform(scrollIntoView(), click())

            waitForView(withText("Chi tiết chuyến đi"), timeoutMs = 8_000L)
            onView(withText(editedNameA)).check(matches(isDisplayed()))

            // Quay lại Trips -> mở lại để kiểm tra đồng bộ sau cập nhật
            pressBack()
            waitForView(withId(R.id.tab_trips))
            onView(withId(R.id.tab_trips)).perform(click())

            val cardMatcher = withContentDescription("$editedNameA, chạm để xem chi tiết chuyến đi")
            waitForView(cardMatcher, timeoutMs = 10_000L)
            onView(cardMatcher).perform(scrollIntoView(), click())

            waitForView(withText("Chi tiết chuyến đi"), timeoutMs = 8_000L)
            onView(withText(editedNameA)).check(matches(isDisplayed()))
            onView(withText(containsString("$expectedDateRange  ·  $expectedDuration")))
                .check(matches(isDisplayed()))
            onView(withContentDescription("Tab Lịch trình")).perform(click())
            waitForView(withContentDescription("Xem chi tiết Biển Mỹ Khê"))
            onView(withContentDescription("Xem chi tiết Biển Mỹ Khê"))
                .perform(scrollIntoView()).check(matches(isDisplayed()))
            assertReopenedCatalogTrip(context, editedNameA)

            // Quay lại MainActivity để đăng xuất tài khoản A
            pressBack()

            // 5. Đăng xuất A -> Đăng ký & đăng nhập tài khoản B -> Xác nhận cô lập dữ liệu
            logoutToAuth()
            registerAccount("Live User B", emailB, password)
            loginAccount(emailB, password)

            waitForView(withId(R.id.tab_trips))
            onView(withId(R.id.tab_trips)).perform(click())
            waitForView(withText("+ Tạo chuyến đi"), timeoutMs = 10_000L)
            onView(withText(editedNameA)).check(doesNotExist())

            // 6. Đăng xuất B -> Đăng nhập lại A -> Xóa chuyến đi A để dọn dữ liệu kiểm thử
            logoutToAuth()
            loginAccount(emailA, password)

            waitForView(withId(R.id.tab_trips))
            onView(withId(R.id.tab_trips)).perform(click())
            waitForView(cardMatcher, timeoutMs = 10_000L)
            onView(cardMatcher).perform(scrollIntoView(), click())

            waitForView(withText("Chi tiết chuyến đi"), timeoutMs = 8_000L)
            onView(withContentDescription("Xóa")).perform(scrollIntoView(), click())
            waitForView(withText("Xóa chuyến đi?"), inDialog = true)
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())

            waitForView(withText("+ Tạo chuyến đi"), timeoutMs = 10_000L)
            onView(withText(editedNameA)).check(doesNotExist())
        }
    }

    @Test
    fun liveFirebaseEmailAuth_defaultAvatarAndEditedProfileRestoreAfterRelogin() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val auth = AuthRepository.from(context)
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
        val email = "tm.live.profile.$suffix@example.com"
        val password = "Tm9!${UUID.randomUUID()}"
        val initialName = "Live Profile $suffix"
        val editedName = "Hồ sơ Live $suffix"
        val editedLocation = "Hội An, Việt Nam $suffix"
        val nameField = withHint(R.string.settings_name_label)
        val locationField = withHint(R.string.settings_location_label)

        val launchIntent = Intent(context, OnboardingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }

        try {
            ActivityScenario.launch<OnboardingActivity>(launchIntent).use {
                waitForView(withId(R.id.onboarding_skip))
                onView(withId(R.id.onboarding_skip)).perform(click())
                registerAccount(initialName, email, password)
                loginAccount(email, password)
                assertEquals(email, auth.currentEmail())
                val uid = checkNotNull(auth.currentFirebaseUid()) { "Expected a real Firebase Email session" }

                openProfileSettings()
                assertDefaultAvatar(R.id.settings_avatar)
                waitForView(allOf(withId(R.id.settings_profile_name), withText(initialName), isDisplayed()), timeoutMs = 8_000L)
                pressBack()
                assertDefaultAvatar(R.id.profile_avatar)
                waitForView(allOf(withId(R.id.profile_name), withText(initialName), isDisplayed()), timeoutMs = 8_000L)

                waitForView(withId(R.id.profile_edit))
                onView(withId(R.id.profile_edit)).perform(scrollIntoView(), click())
                assertDefaultAvatar(R.id.profile_edit_avatar)
                onView(nameField).perform(scrollIntoView(), replaceText(editedName), closeSoftKeyboard())
                onView(locationField).perform(scrollIntoView(), replaceText(editedLocation), closeSoftKeyboard())
                onView(withId(R.id.profile_edit_save)).perform(scrollIntoView(), click())

                assertProfileDetails(editedName, editedLocation)
                verifyServerProfileByGet(context, uid, editedName, editedLocation)

                // Giữ tham chiếu DAO của đúng phạm vi UID trước khi đăng xuất; chỉ sửa một dòng cache.
                assertTrue("Expected a UID-scoped database", auth.activeStorageScopeKey().startsWith("uid_"))
                val dao = (context.applicationContext as TravelMateApplication).container.database.userProfileDao()
                logoutToAuth()
                assertNull(auth.currentFirebaseUid())
                runOnIoThread {
                    val cached = checkNotNull(dao.find(uid)) { "Expected a cached profile for the synthetic account" }
                    dao.upsert(
                        cached.copy(
                            name = "Stale name $suffix",
                            location = "Stale location $suffix",
                            updatedAt = 0L
                        )
                    )
                }

                loginAccount(email, password)
                assertEquals(uid, auth.currentFirebaseUid())
                waitForView(withId(R.id.tab_profile))
                onView(withId(R.id.tab_profile)).perform(click())
                assertProfileDetails(editedName, editedLocation)
                onView(withId(R.id.profile_admin_entry)).check(doesNotExist())

                onView(withId(R.id.profile_settings)).perform(click())
                waitForView(allOf(withId(R.id.settings_profile_name), withText(editedName), isDisplayed()), timeoutMs = 10_000L)
                assertDefaultAvatar(R.id.settings_avatar)
                onView(withText(R.string.settings_personal)).perform(scrollIntoView(), click())
                assertDefaultAvatar(R.id.profile_edit_avatar)
                onView(nameField).perform(scrollIntoView()).check(matches(allOf(withText(editedName), isDisplayed())))
                onView(locationField).perform(scrollIntoView()).check(matches(allOf(withText(editedLocation), isDisplayed())))
            }
        } finally {
            auth.logout()
        }
    }

    private fun assertProfileDetails(name: String, location: String) {
        waitForView(allOf(withId(R.id.profile_name), withText(name), isDisplayed()), timeoutMs = 15_000L)
        waitForView(allOf(withText(location), isDisplayed()), timeoutMs = 10_000L)
        assertDefaultAvatar(R.id.profile_avatar)
    }

    private fun assertDefaultAvatar(viewId: Int) {
        val avatar = withId(viewId)
        waitForView(avatar, timeoutMs = 8_000L)
        onView(avatar).perform(scrollIntoView())
            .check(matches(allOf(isDisplayed(), hasDrawableResource(R.drawable.ic_default_avatar))))
    }

    private fun registerAccount(name: String, email: String, password: String) {
        waitForView(withId(R.id.auth_login_register))
        onView(withId(R.id.auth_login_register)).perform(scrollIntoView(), click())

        waitForView(withId(R.id.auth_register_name))
        onView(withId(R.id.auth_register_name)).perform(scrollIntoView(), replaceText(name), closeSoftKeyboard())
        onView(withId(R.id.auth_register_email)).perform(scrollIntoView(), replaceText(email), closeSoftKeyboard())
        onView(withId(R.id.auth_register_password)).perform(scrollIntoView(), replaceText(password), closeSoftKeyboard())
        onView(withId(R.id.auth_register_confirm_password)).perform(scrollIntoView(), replaceText(password), closeSoftKeyboard())
        onView(withId(R.id.auth_register_terms_checkbox)).perform(scrollIntoView(), click())
        onView(withId(R.id.auth_register_submit)).perform(scrollIntoView(), click())

        waitForView(allOf(withId(R.id.auth_login_error), withText(containsString("Đăng ký thành công!"))), timeoutMs = 20_000L)
    }

    private fun loginAccount(email: String, password: String) {
        waitForView(withId(R.id.auth_login_email))
        onView(withId(R.id.auth_login_email)).perform(scrollIntoView(), replaceText(email), closeSoftKeyboard())
        onView(withId(R.id.auth_login_password)).perform(scrollIntoView(), replaceText(password), closeSoftKeyboard())
        onView(withId(R.id.auth_login_submit)).perform(scrollIntoView(), click())
        waitForView(withId(R.id.tab_trips), timeoutMs = 20_000L)
    }

    private fun openProfileSettings() {
        waitForView(withId(R.id.tab_profile))
        // Re-selecting the current tab can recreate Profile while its settings button is being tapped.
        var alreadyOnProfile = false
        onView(withId(R.id.profile_settings)).check { view, _ -> alreadyOnProfile = view?.isShown == true }
        if (!alreadyOnProfile) onView(withId(R.id.tab_profile)).perform(click())
        waitForView(withId(R.id.profile_settings))
        onView(withId(R.id.profile_settings)).perform(scrollIntoView(), click())
        waitForView(withId(R.id.settings_profile_name), timeoutMs = 8_000L)
    }

    private fun logoutToAuth() {
        openProfileSettings()
        waitForView(withText("Đăng xuất"))
        onView(withText("Đăng xuất")).perform(scrollIntoView(), click())
        waitForView(withText("Đăng xuất?"), inDialog = true)
        onView(withText("Đăng xuất")).inRoot(isDialog()).perform(click())
        waitForView(withId(R.id.auth_login_register), timeoutMs = 8_000L)
    }

    private fun isBackendReachable(): Boolean {
        val executor = Executors.newSingleThreadExecutor()
        return try {
            val future = executor.submit(Callable {
                val base = BuildConfig.TRAVELMATE_API_BASE_URL.trimEnd('/')
                if (base.isEmpty()) return@Callable false
                val conn = (URL("$base/swagger/v1/swagger.json").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2_000
                    readTimeout = 2_000
                    requestMethod = "GET"
                }
                try {
                    conn.responseCode in 200..299
                } finally {
                    conn.disconnect()
                }
            })
            future.get()
        } catch (_: Exception) {
            false
        } finally {
            executor.shutdownNow()
        }
    }

    private fun waitForView(matcher: Matcher<View>, timeoutMs: Long = 4_000L, inDialog: Boolean = false) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastError: Throwable? = null
        while (System.currentTimeMillis() < deadline) {
            try {
                val interaction = onView(matcher)
                if (inDialog) interaction.inRoot(isDialog())
                interaction.check { view, noViewFoundException ->
                    if (noViewFoundException != null) throw noViewFoundException
                    if (view == null) throw AssertionError("View matched null")
                }
                return
            } catch (t: Throwable) {
                lastError = t
                Thread.sleep(150L)
            }
        }
        throw AssertionError("Timed out waiting for view matching $matcher", lastError)
    }

    private fun scrollIntoView(): ViewAction = object : ViewAction {
        override fun getConstraints(): Matcher<View> = allOf(
            anyOf(
                withEffectiveAncestorVisibilityOrDirect(),
                isAssignableFrom(View::class.java)
            )
        )

        override fun getDescription(): String = "scroll view into parent scroll container"

        override fun perform(uiController: UiController, view: View) {
            if (view.isShown && isFullyVisible(view)) return
            var parent = view.parent
            while (parent is ViewGroup) {
                when (parent) {
                    is ScrollView, is HorizontalScrollView, is ListView -> {
                        androidx.test.espresso.action.ViewActions.scrollTo().perform(uiController, view)
                        uiController.loopMainThreadUntilIdle()
                    }
                    is NestedScrollView -> {
                        val rect = android.graphics.Rect()
                        view.getDrawingRect(rect)
                        parent.offsetDescendantRectToMyCoords(view, rect)
                        val targetY = (rect.bottom - parent.height + parent.paddingBottom + 48).coerceAtLeast(0)
                        parent.scrollTo(0, targetY)
                        uiController.loopMainThreadUntilIdle()
                    }
                }
                parent = parent.parent
            }
            if (!view.isShown) {
                throw PerformException.Builder()
                    .withActionDescription(description)
                    .withViewDescription(HumanReadables.describe(view))
                    .build()
            }
        }

        private fun isFullyVisible(view: View): Boolean {
            val rect = android.graphics.Rect()
            return view.getGlobalVisibleRect(rect) &&
                rect.height() >= (view.height * 0.9f) &&
                rect.width() >= (view.width * 0.9f)
        }
    }

    private fun verifyServerProfileByGet(
        context: Context,
        expectedUid: String,
        expectedName: String,
        expectedLocation: String
    ) {
        runOnIoThread {
            val idToken = AuthRepository.from(context).getFirebaseIdToken(expectedUid, forceRefresh = true)
            assertNotNull("Expected valid Firebase ID token when verifying backend profile", idToken)
            val response = TravelMateApiClient.from(context)
                .request("GET", TravelMateApiClient.PATH_AUTH_ME, idToken!!)
            assertTrue(
                "Expected GET ${TravelMateApiClient.PATH_AUTH_ME} to succeed, got ${response.statusCode}: ${response.body}",
                response.statusCode in 200..299
            )
            val json = JSONObject(response.body)
            assertEquals(expectedUid, json.optString("uid", "").trim())
            assertEquals(expectedName, json.optString("name", "").trim())
            assertEquals(expectedLocation, json.optString("location", "").trim())
            assertTrue(
                "Expected default null/blank avatarUrl for Email user, got ${json.optString("avatarUrl")}",
                json.isNull("avatarUrl") || json.optString("avatarUrl", "").trim().isEmpty()
            )
        }
    }

    private fun <T> runOnIoThread(block: () -> T): T {
        val executor = Executors.newSingleThreadExecutor()
        return try {
            executor.submit(Callable { block() }).get()
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun hasDrawableResource(expectedResId: Int): Matcher<View> =
        object : TypeSafeMatcher<View>() {
            override fun describeTo(description: Description) {
                description.appendText("ImageView with drawable matching resource $expectedResId")
            }

            override fun describeMismatchSafely(view: View, mismatchDescription: Description) {
                if (view !is ImageView) {
                    mismatchDescription.appendText("was not an ImageView (${view::class.java.simpleName})")
                    return
                }
                val actual = view.drawable
                val expected = ContextCompat.getDrawable(view.context, expectedResId)
                val size = 48
                val actualBmp = actual?.let { renderToBitmap(it, size, view.resources) }
                val expectedBmp = expected?.let { renderToBitmap(it, size, view.resources) }
                var diffCount = 0
                var firstDiff = ""
                if (actualBmp != null && expectedBmp != null) {
                    for (y in 0 until size) {
                        for (x in 0 until size) {
                            val p1 = actualBmp.getPixel(x, y)
                            val p2 = expectedBmp.getPixel(x, y)
                            if (p1 != p2) {
                                if (diffCount == 0) {
                                    firstDiff = "firstDiff=($x,$y):0x${Integer.toHexString(p1)}!=0x${Integer.toHexString(p2)}"
                                }
                                diffCount++
                            }
                        }
                    }
                    actualBmp.recycle()
                    expectedBmp.recycle()
                }
                mismatchDescription.appendText(
                    "had drawable=${actual?.javaClass?.name} " +
                        "sameConst=${actual?.constantState != null && actual.constantState == expected?.constantState} " +
                        "w=${actual?.intrinsicWidth} h=${actual?.intrinsicHeight} " +
                        "expW=${expected?.intrinsicWidth} expH=${expected?.intrinsicHeight} " +
                        "alpha=${actual?.alpha} expAlpha=${expected?.alpha} " +
                        "diffCount=$diffCount $firstDiff"
                )
            }

            override fun matchesSafely(view: View): Boolean {
                if (view !is ImageView) return false
                val actual = view.drawable ?: return false
                val expected = ContextCompat.getDrawable(view.context, expectedResId) ?: return false
                if (actual.constantState != null && actual.constantState == expected.constantState) {
                    return true
                }
                if (actual::class.java != expected::class.java ||
                    actual.intrinsicWidth != expected.intrinsicWidth ||
                    actual.intrinsicHeight != expected.intrinsicHeight
                ) {
                    return false
                }
                val size = 120
                val actualBitmap = renderToBitmap(actual, size, view.resources)
                val expectedBitmap = renderToBitmap(expected, size, view.resources)
                return try {
                    if (actualBitmap.sameAs(expectedBitmap)) {
                        true
                    } else {
                        var exactMatches = 0
                        val total = size * size
                        for (y in 0 until size) {
                            for (x in 0 until size) {
                                if (actualBitmap.getPixel(x, y) == expectedBitmap.getPixel(x, y)) {
                                    exactMatches++
                                }
                            }
                        }
                        exactMatches * 100 >= total * 90
                    }
                } finally {
                    actualBitmap.recycle()
                    expectedBitmap.recycle()
                }
            }

            private fun renderToBitmap(drawable: Drawable, size: Int, resources: android.content.res.Resources): Bitmap {
                val copy = drawable.constantState?.newDrawable(resources)?.mutate() ?: drawable
                val previousBounds = Rect(copy.bounds)
                val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                copy.setBounds(0, 0, size, size)
                copy.draw(canvas)
                if (copy === drawable) {
                    copy.bounds = previousBounds
                }
                return bitmap
            }
        }

    private fun withEffectiveAncestorVisibilityOrDirect(): Matcher<View> =
        androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility(
            androidx.test.espresso.matcher.ViewMatchers.Visibility.VISIBLE
        )
}
