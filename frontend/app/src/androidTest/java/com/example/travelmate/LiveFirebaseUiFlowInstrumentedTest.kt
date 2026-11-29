package com.example.travelmate

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ListView
import android.widget.ScrollView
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
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.ui.onboarding.OnboardingActivity
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.containsString
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Kiểm thử UI end-to-end khi có Firebase cấu hình thật (google-services.json) và backend cục bộ đang chạy:
 * Đăng ký Email/Password -> Đồng bộ /api/auth/login -> Đăng nhập -> Tạo/Sửa/Mở lại Trip (SQL Server + Room) ->
 * Đăng xuất -> Đăng ký/Đăng nhập tài khoản thứ 2 -> Xác nhận cô lập dữ liệu -> Đăng nhập lại tài khoản 1 -> Xóa Trip.
 * Chỉ chạy khi truyền instrumentation argument travelmateLiveSmoke=true: bài test tạo tài khoản test thật.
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

            waitForView(withText("Bạn muốn đi đâu?"))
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

            waitForView(withContentDescription("Chọn Biển Mỹ Khê"))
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

            waitForView(withHint("Tên chuyến đi"))
            onView(withHint("Tên chuyến đi")).perform(replaceText(editedNameA), closeSoftKeyboard())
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
            waitForView(withText("Xóa chuyến đi?"))
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())

            waitForView(withText("+ Tạo chuyến đi"), timeoutMs = 10_000L)
            onView(withText(editedNameA)).check(doesNotExist())
        }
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

    private fun logoutToAuth() {
        waitForView(withId(R.id.tab_profile))
        onView(withId(R.id.tab_profile)).perform(click())
        waitForView(withId(R.id.profile_settings))
        onView(withId(R.id.profile_settings)).perform(click())
        waitForView(withText("Đăng xuất"))
        onView(withText("Đăng xuất")).perform(scrollIntoView(), click())
        waitForView(withText("Đăng xuất?"))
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

    private fun waitForView(matcher: Matcher<View>, timeoutMs: Long = 4_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastError: Throwable? = null
        while (System.currentTimeMillis() < deadline) {
            try {
                onView(matcher).check { view, noViewFoundException ->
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

    private fun withEffectiveAncestorVisibilityOrDirect(): Matcher<View> =
        androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility(
            androidx.test.espresso.matcher.ViewMatchers.Visibility.VISIBLE
        )
}
