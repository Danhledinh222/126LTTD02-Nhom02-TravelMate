package com.example.travelmate

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ListView
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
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
import com.example.travelmate.data.repository.AuthActionResult
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.admin.AdminCreateUserActivity
import com.example.travelmate.ui.admin.AdminDashboardActivity
import com.example.travelmate.ui.admin.AdminPlaceFormActivity
import com.example.travelmate.ui.admin.AdminPlacesActivity
import com.example.travelmate.ui.onboarding.OnboardingActivity
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar
import java.util.UUID

/**
 * Kiểm thử UI end-to-end trên emulator cho luồng Khách:
 * Onboarding -> Auth -> Guest -> Home -> Trips -> Tạo chuyến đi thủ công ->
 * Lưu -> Chi tiết chuyến đi -> Chỉnh sửa & đổi tên -> Lưu thay đổi ->
 * Quay lại Trips & mở lại để xác nhận bền vững -> Xóa & xác nhận biến mất.
 */
@RunWith(AndroidJUnit4::class)
class GuestUiFlowInstrumentedTest {

    @Before
    fun resetSessionAndOnboarding() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AuthRepository.from(context).logout()
        OnboardingStore(context).reset()
    }

    @Test
    fun guestFlow_createEditReopenAndDeleteTrip_persistsAndNavigatesCorrectly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val launchIntent = Intent(context, OnboardingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }

        ActivityScenario.launch<OnboardingActivity>(launchIntent).use {
            // 1. Onboarding -> Skip -> AuthActivity
            waitForView(withId(R.id.onboarding_skip))
            onView(withId(R.id.onboarding_skip)).perform(click())

            // 2. AuthActivity -> kiểm tra không tự điền tài khoản Demo, rồi vào Guest -> MainActivity (Home)
            waitForView(withId(R.id.auth_login_email))
            onView(withId(R.id.auth_login_email)).check(matches(withText("")))
            onView(withId(R.id.auth_login_password)).check(matches(withText("")))
            waitForView(withId(R.id.auth_guest))
            onView(withId(R.id.auth_guest)).perform(scrollIntoView(), click())

            // 3. Home -> tab Trips -> + Tạo chuyến đi -> Tự lên lịch trình
            waitForView(withId(R.id.tab_trips))
            onView(withId(R.id.tab_trips)).perform(click())

            waitForView(withText("+ Tạo chuyến đi"))
            onView(withText("+ Tạo chuyến đi")).perform(click())

            waitForView(withText("Tự lên lịch trình"))
            onView(withText("Tự lên lịch trình")).perform(click())

            // 4. ManualTripActivity Bước 0: Chọn Đà Nẵng
            waitForView(withContentDescription("Đà Nẵng, chọn"), timeoutMs = 15_000L)
            onView(withContentDescription("Đà Nẵng, chọn")).perform(scrollIntoView(), click())
            onView(withText("Tiếp tục")).perform(click())

            // 5. Bước 1: Thời gian & số người (chọn ngày bắt đầu & kết thúc trực tiếp trên lịch)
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

            // 6. Bước 2: Ngân sách & loại chuyến đi
            waitForView(withText("Tiếp tục"))
            onView(withText("Tiếp tục")).perform(click())

            // 7. Bước 3: Sở thích & nhịp độ
            waitForView(withText("Xem địa điểm phù hợp"))
            onView(withText("Xem địa điểm phù hợp")).perform(click())

            // 8. Bước 4: Chọn ít nhất 1 điểm dừng (Biển Mỹ Khê) -> Tạo lịch trình
            waitForView(withContentDescription("Chọn Biển Mỹ Khê"), timeoutMs = 15_000L)
            onView(withContentDescription("Chọn Biển Mỹ Khê")).perform(scrollIntoView(), click())
            onView(withText("Tạo lịch trình")).perform(click())

            // 9. Bước 5: Chờ tạo lịch trình (1.1s) -> Lưu chuyến đi
            waitForView(withText("Lưu chuyến đi"), timeoutMs = 6_000L)
            onView(withContentDescription("Lịch trình chi tiết")).check(matches(isDisplayed()))
            onView(withText("Lưu chuyến đi")).perform(click())

            // 10. Bước 6: Màn hình thành công -> Xem chuyến đi
            waitForView(withText("Chuyến đi đã sẵn sàng!"), timeoutMs = 5_000L)
            onView(withText("Chuyến đi Đà Nẵng")).perform(scrollIntoView()).check(matches(isDisplayed()))
            onView(withText("Xem chuyến đi  →")).perform(scrollIntoView(), click())

            // 11. TripDetailActivity -> Xác nhận tên ban đầu -> Chỉnh sửa
            waitForView(withText("Chi tiết chuyến đi"))
            onView(withText("Chuyến đi Đà Nẵng")).check(matches(isDisplayed()))
            onView(withContentDescription("Chỉnh sửa")).perform(scrollIntoView(), click())

            // 12. ManualTripActivity (chế độ chỉnh sửa) -> Đổi tên -> Lưu thay đổi
            val editedName = "Đà Nẵng UI ${UUID.randomUUID().toString().take(6)}"
            waitForView(withText("Lưu thay đổi"), timeoutMs = 5_000L)
            onView(withText("···")).perform(click())
            waitForView(withText("Đổi tên chuyến đi"))
            onView(withText("Đổi tên chuyến đi")).perform(click())

            waitForView(withHint("Tên chuyến đi"), inDialog = true)
            onView(withHint("Tên chuyến đi")).inRoot(isDialog()).perform(replaceText(editedName), closeSoftKeyboard())
            onView(withText("Lưu")).inRoot(isDialog()).perform(click())

            waitForView(withText("Lưu thay đổi"))
            onView(withText("Lưu thay đổi")).perform(click())

            // 13. Màn hình thành công sau sửa -> Xem chuyến đi
            waitForView(withText("Chuyến đi đã sẵn sàng!"), timeoutMs = 5_000L)
            onView(withText(editedName)).perform(scrollIntoView()).check(matches(isDisplayed()))
            onView(withText("Xem chuyến đi  →")).perform(scrollIntoView(), click())

            // 14. TripDetailActivity hiển thị tên mới -> Quay lại -> tab Trips -> mở lại
            waitForView(withText("Chi tiết chuyến đi"))
            onView(withText(editedName)).check(matches(isDisplayed()))

            pressBack()
            waitForView(withId(R.id.tab_trips))
            onView(withId(R.id.tab_trips)).perform(click())

            val cardMatcher = withContentDescription("$editedName, chạm để xem chi tiết chuyến đi")
            waitForView(cardMatcher, timeoutMs = 5_000L)
            onView(cardMatcher).perform(scrollIntoView(), click())

            // 15. Xác nhận tên, ngày và điểm dừng sau khi mở lại -> Xóa chuyến đi
            waitForView(withText("Chi tiết chuyến đi"))
            onView(withText(editedName)).check(matches(isDisplayed()))
            onView(withText(containsString("$expectedDateRange  ·  $expectedDuration")))
                .check(matches(isDisplayed()))
            onView(withText("Đã chọn 1 địa điểm")).perform(scrollIntoView()).check(matches(isDisplayed()))
            onView(withContentDescription("Tab Lịch trình")).perform(click())
            waitForView(withContentDescription("Xem chi tiết Biển Mỹ Khê"))
            onView(withContentDescription("Xem chi tiết Biển Mỹ Khê"))
                .perform(scrollIntoView()).check(matches(isDisplayed()))
            assertReopenedCatalogTrip(context, editedName)
            onView(withContentDescription("Tab Tổng quan")).perform(click())
            waitForView(withContentDescription("Xóa"))
            onView(withContentDescription("Xóa")).perform(scrollIntoView(), click())

            waitForView(withText("Xóa chuyến đi?"), inDialog = true)
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())

            // 16. Quay lại TripsFragment và xác nhận chuyến đi đã bị xóa
            waitForView(withText("+ Tạo chuyến đi"), timeoutMs = 5_000L)
            onView(withText(editedName)).check(doesNotExist())
        }
    }

    @Test
    fun nonAdminSessions_hideProfileAdminEntryAndRejectAdminDashboardLaunch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val auth = AuthRepository.from(context)

        // 1. Signed-out cannot open AdminDashboardActivity.
        auth.logout()
        assertFalse(auth.isAdmin())
        assertVerifiedAdminScreensRejected(context)

        // 2. Guest cannot see admin entry in Profile and cannot open AdminDashboardActivity.
        auth.enterGuest()
        assertFalse(auth.isAdmin())
        OnboardingStore(context).complete()
        ActivityScenario.launch<MainActivity>(
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        ).use {
            waitForView(withId(R.id.tab_profile))
            onView(withId(R.id.tab_profile)).perform(click())
            waitForView(withId(R.id.profile_edit))
            onView(withId(R.id.profile_admin_entry)).check(doesNotExist())
        }
        assertVerifiedAdminScreensRejected(context)

        // 3. Offline Demo user cannot see admin entry in Profile and cannot open AdminDashboardActivity.
        val demoResult = auth.loginWithResult(
            AuthRepository.DEMO_EMAIL,
            AuthRepository.DEMO_PASSWORD,
            remember = false
        )
        assertTrue(demoResult is AuthActionResult.Success)
        assertFalse(auth.isAdmin())
        ActivityScenario.launch<MainActivity>(
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        ).use {
            waitForView(withId(R.id.tab_profile))
            onView(withId(R.id.tab_profile)).perform(click())
            waitForView(withId(R.id.profile_edit))
            onView(withId(R.id.profile_admin_entry)).check(doesNotExist())
        }
        assertVerifiedAdminScreensRejected(context)
    }

    private fun assertVerifiedAdminScreensRejected(context: android.content.Context) {
        for (activityClass in listOf(
            AdminDashboardActivity::class.java,
            AdminCreateUserActivity::class.java,
            AdminPlacesActivity::class.java,
            AdminPlaceFormActivity::class.java
        )) {
            val intent = Intent(context, activityClass).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ActivityScenario.launch<android.app.Activity>(intent).use { scenario ->
                val deadline = System.currentTimeMillis() + 4_000L
                while (System.currentTimeMillis() < deadline && scenario.state != Lifecycle.State.DESTROYED) {
                    Thread.sleep(50L)
                }
                assertEquals(Lifecycle.State.DESTROYED, scenario.state)
            }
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
                Thread.sleep(100L)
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
