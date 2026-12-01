package com.example.travelmate.ui.admin

import android.content.Intent
import android.os.SystemClock
import android.view.ViewGroup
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
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.R
import com.example.travelmate.data.remote.AdminAccountRole
import com.example.travelmate.data.remote.AdminManagedUser
import com.example.travelmate.data.remote.AdminManagedUserPage
import com.example.travelmate.data.remote.AdminOverview
import com.example.travelmate.data.remote.AdminRejectedException
import com.example.travelmate.data.remote.AdminUserApiException
import com.example.travelmate.data.remote.AdminUserErrorReason
import com.example.travelmate.data.remote.AdminUserProfileDraft
import com.example.travelmate.data.remote.AdminUserRoleFilter
import com.example.travelmate.data.remote.AdminUserStatus
import com.example.travelmate.data.remote.AdminUserStatusFilter
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.FirebaseUserInfo
import kotlinx.coroutines.CompletableDeferred
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AdminUsersInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val auth = FakeAuthGateway()
    private val session = FirebaseSession(auth)
    private val admin = online(ADMIN_UID, role = "admin")
    private val overview = AdminOverview(12, 2, 5, emptyList())
    private val targetUser = AdminManagedUser(
        uid = "user-uid-1",
        email = "traveler1@example.org",
        name = "Nguyễn Văn A",
        location = "Hà Nội",
        role = "user",
        status = AdminUserStatus.ACTIVE,
        version = "v1"
    )
    private val selfAdminUser = AdminManagedUser(
        uid = ADMIN_UID,
        email = admin.email,
        name = admin.name,
        location = "Đà Nẵng",
        role = "admin",
        status = AdminUserStatus.ACTIVE,
        version = "v1"
    )

    @After
    fun clearInjection() {
        AdminDashboardActivity.debugSource = null
    }

    @Test
    fun bothScreensWithholdControlsUntilOverviewIsConfirmed() {
        signIn(admin)
        val decision = CompletableDeferred<AdminOverview>()
        inject(overviewSource = { decision.await() })
        val assertListWithheld = {
            onView(withId(R.id.et_admin_users_search)).check(doesNotExist())
            onView(withId(R.id.btn_admin_users_create)).check(doesNotExist())
            onView(withId(R.id.layout_admin_users_list)).check(doesNotExist())
        }
        val assertDetailWithheld = {
            onView(withId(R.id.et_admin_user_edit_name)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_save_profile)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_save_role)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_lock)).check(doesNotExist())
        }

        ActivityScenario.launch(AdminUsersActivity::class.java).use {
            onView(withText(R.string.admin_overview_loading)).check(matches(isDisplayed()))
            assertListWithheld()
            decision.completeExceptionally(AdminRejectedException(403))
            instrumentation.waitForIdleSync()
            onView(withText(R.string.admin_overview_forbidden)).check(matches(isDisplayed()))
            assertListWithheld()
        }
        launchDetail(targetUser.uid).use {
            onView(withText(R.string.admin_overview_forbidden)).check(matches(isDisplayed()))
            assertDetailWithheld()
        }
    }

    @Test
    fun excludedSessionsAndMissingUidCannotOpenScreensDirectly() {
        val overviewCalls = AtomicInteger()
        val userCalls = AtomicInteger()
        inject(
            users = AdminDashboardActivity.UsersSource(
                list = { _, _, _, _, _, _ -> userCalls.incrementAndGet(); error("Unexpected list") },
                get = { _, _ -> userCalls.incrementAndGet(); error("Unexpected get") }
            ),
            overviewSource = {
                overviewCalls.incrementAndGet()
                overview
            }
        )
        val verifyRejected = {
            ActivityScenario.launch(AdminUsersActivity::class.java).use { assertDestroyed(it) }
            launchDetail(targetUser.uid).use { assertDestroyed(it) }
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
        assertEquals(0, userCalls.get())

        signIn(admin)
        ActivityScenario.launch(AdminUserDetailActivity::class.java).use { assertDestroyed(it) }
        ActivityScenario.launch<AdminUserDetailActivity>(
            Intent(context, AdminUserDetailActivity::class.java)
                .putExtra(AdminUserDetailActivity.EXTRA_USER_UID, "   ")
        ).use { assertDestroyed(it) }
        assertEquals(0, userCalls.get())
    }

    @Test
    fun dashboardOpensUsersAndSearchFiltersPaginationAndDetailNavigationWork() {
        signIn(admin)
        val requests = mutableListOf<ListRequest>()
        val first = targetUser.copy(
            uid = "admin-locked-1",
            email = "locked.admin1@example.org",
            name = "Nguyễn Quản Trị 1",
            role = "admin",
            status = AdminUserStatus.LOCKED
        )
        val second = first.copy(
            uid = "admin-locked-2",
            email = "locked.admin2@example.org",
            name = "Nguyễn Quản Trị 2"
        )
        val getCalls = AtomicInteger()
        inject(AdminDashboardActivity.UsersSource(
            list = { identity, q, role, status, page, size ->
                assertSame(admin, identity)
                requests += ListRequest(q, role, status, page, size)
                val combined = q == "Nguyễn" &&
                    role == AdminUserRoleFilter.ADMIN &&
                    status == AdminUserStatusFilter.LOCKED
                when {
                    combined && page == 2 -> AdminManagedUserPage(listOf(second), page, size, hasMore = false)
                    combined -> AdminManagedUserPage(listOf(first), page, size, hasMore = true)
                    else -> AdminManagedUserPage(listOf(selfAdminUser, targetUser), page, size, hasMore = false)
                }
            },
            get = { identity, uid ->
                assertSame(admin, identity)
                assertEquals(second.uid, uid)
                getCalls.incrementAndGet()
                second
            }
        ))

        ActivityScenario.launch(AdminDashboardActivity::class.java).use {
            tap(R.id.btn_admin_open_users)
            onView(withText(R.string.admin_users_badge_self)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.et_admin_users_search))
                .perform(scrollTo(), replaceText("  Nguyễn  "), closeSoftKeyboard())
            tap(R.id.btn_admin_users_search)
            tap(R.id.chip_admin_users_role_admin)
            tap(R.id.chip_admin_users_status_locked)

            onView(withText(first.name)).perform(scrollTo()).check(matches(isDisplayed()))
            tap(R.id.btn_admin_users_load_more)
            onView(withText(second.name)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText(first.name)).check(matches(withText(first.name)))
            onView(withId(R.id.btn_admin_users_load_more)).check(matches(not(isDisplayed())))

            instrumentation.runOnMainSync {
                assertEquals(
                    listOf(
                        ListRequest(null, AdminUserRoleFilter.ALL, AdminUserStatusFilter.ALL, 1, 20),
                        ListRequest("Nguyễn", AdminUserRoleFilter.ALL, AdminUserStatusFilter.ALL, 1, 20),
                        ListRequest("Nguyễn", AdminUserRoleFilter.ADMIN, AdminUserStatusFilter.ALL, 1, 20),
                        ListRequest("Nguyễn", AdminUserRoleFilter.ADMIN, AdminUserStatusFilter.LOCKED, 1, 20),
                        ListRequest("Nguyễn", AdminUserRoleFilter.ADMIN, AdminUserStatusFilter.LOCKED, 2, 20)
                    ),
                    requests
                )
            }

            onView(withContentDescription("${context.getString(R.string.admin_users_open_detail)} ${second.email}"))
                .perform(scrollTo(), click())
            onView(withId(R.id.tv_admin_user_detail_uid))
                .perform(scrollTo()).check(matches(withText(containsString(second.uid))))
            onView(withId(R.id.tv_admin_user_detail_email))
                .perform(scrollTo()).check(matches(withText(containsString(second.email))))
            assertEquals(1, getCalls.get())

            onView(withId(R.id.btn_admin_user_detail_back)).perform(click())
            onView(withId(R.id.et_admin_users_search)).perform(scrollTo()).check(matches(withText("Nguyễn")))
            onView(withId(R.id.btn_admin_users_back)).perform(click())
        }
    }

    @Test
    fun listLoadErrorShowsRetryAndRecoversWithoutLeakingRawError() {
        signIn(admin)
        val calls = AtomicInteger()
        inject(AdminDashboardActivity.UsersSource(
            list = { _, _, _, _, page, size ->
                if (calls.incrementAndGet() == 1) {
                    throw IOException("raw-network-secret")
                }
                AdminManagedUserPage(listOf(targetUser), page, size, hasMore = false)
            }
        ))

        ActivityScenario.launch(AdminUsersActivity::class.java).use {
            onView(withId(R.id.tv_admin_users_status))
                .perform(scrollTo()).check(matches(withText(R.string.admin_users_load_error)))
            onView(withText("raw-network-secret")).check(doesNotExist())
            tap(R.id.btn_admin_users_retry)
            onView(withText(targetUser.name)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.btn_admin_users_retry)).check(matches(not(isDisplayed())))
            assertEquals(2, calls.get())
        }
    }

    @Test
    fun profileValidationUpdateAndRoleConfirmationsUpdateUserWithCurrentVersion() {
        signIn(admin)
        var current = targetUser
        val profileDrafts = mutableListOf<Pair<String, AdminUserProfileDraft>>()
        val roleChanges = mutableListOf<Triple<AdminAccountRole, Boolean, String>>()
        inject(AdminDashboardActivity.UsersSource(
            get = { identity, uid ->
                assertSame(admin, identity)
                assertEquals(targetUser.uid, uid)
                current
            },
            updateProfile = { identity, uid, version, draft ->
                assertSame(admin, identity)
                assertEquals(targetUser.uid, uid)
                profileDrafts += version to draft
                current = current.copy(name = draft.name, location = draft.location, version = "v2")
                current
            },
            updateRole = { identity, uid, role, confirmAdmin, version ->
                assertSame(admin, identity)
                assertEquals(targetUser.uid, uid)
                roleChanges += Triple(role, confirmAdmin, version)
                current = current.copy(
                    role = role.wireValue,
                    version = if (role == AdminAccountRole.ADMIN) "v3" else "v4"
                )
                current
            }
        ))

        launchDetail(targetUser.uid).use {
            fill(R.id.et_admin_user_edit_name, "   ")
            tap(R.id.btn_admin_user_save_profile)
            assertDetailError(R.string.admin_user_error_name)
            assertEquals(0, profileDrafts.size)

            fill(R.id.et_admin_user_edit_name, "  Trần Thị B  ")
            fill(R.id.et_admin_user_edit_location, "   ")
            tap(R.id.btn_admin_user_save_profile)
            onView(withId(R.id.et_admin_user_edit_name))
                .perform(scrollTo()).check(matches(withText("Trần Thị B")))
            onView(withId(R.id.et_admin_user_edit_location))
                .perform(scrollTo()).check(matches(withText("")))

            tap(R.id.btn_admin_user_save_role)
            assertDetailError(R.string.admin_user_error_role_unchanged)
            assertEquals(0, roleChanges.size)

            tap(R.id.rb_admin_user_role_admin)
            onView(withText(R.string.admin_user_role_admin_warning))
                .perform(scrollTo()).check(matches(isDisplayed()))
            tap(R.id.btn_admin_user_save_role)
            onView(withText(R.string.admin_user_confirm_promote_title))
                .inRoot(isDialog()).check(matches(isDisplayed()))
            onView(withText(R.string.admin_create_user_cancel))
                .inRoot(isDialog()).perform(click())
            instrumentation.waitForIdleSync()
            assertEquals(0, roleChanges.size)

            tap(R.id.btn_admin_user_save_role)
            onView(withText(R.string.admin_user_confirm_promote_action))
                .inRoot(isDialog()).perform(click())
            instrumentation.waitForIdleSync()
            onView(withId(R.id.tv_admin_user_detail_role))
                .perform(scrollTo())
                .check(matches(withText(containsString(context.getString(R.string.admin_users_role_admin)))))

            tap(R.id.rb_admin_user_role_user)
            tap(R.id.btn_admin_user_save_role)
            onView(withText(R.string.admin_user_confirm_demote_title))
                .inRoot(isDialog()).check(matches(isDisplayed()))
            onView(withText(R.string.admin_user_confirm_demote_action))
                .inRoot(isDialog()).perform(click())
            instrumentation.waitForIdleSync()
            onView(withId(R.id.tv_admin_user_detail_role))
                .perform(scrollTo())
                .check(matches(withText(containsString(context.getString(R.string.admin_users_role_user)))))

            instrumentation.runOnMainSync {
                assertEquals(listOf("v1" to AdminUserProfileDraft("Trần Thị B", null)), profileDrafts)
                assertEquals(
                    listOf(
                        Triple(AdminAccountRole.ADMIN, true, "v2"),
                        Triple(AdminAccountRole.USER, false, "v3")
                    ),
                    roleChanges
                )
            }
        }
    }

    @Test
    fun statusLockUnlockSoftDeleteAndRestoreRequireConfirmationAndRespectDeletedGuards() {
        signIn(admin)
        var current = targetUser
        val statusChanges = mutableListOf<Pair<AdminUserStatus, String>>()
        inject(AdminDashboardActivity.UsersSource(
            get = { _, uid ->
                assertEquals(targetUser.uid, uid)
                current
            },
            updateStatus = { identity, uid, nextStatus, version ->
                assertSame(admin, identity)
                assertEquals(targetUser.uid, uid)
                statusChanges += nextStatus to version
                val nextVersion = when (nextStatus) {
                    AdminUserStatus.LOCKED -> if (current.status == AdminUserStatus.DELETED) "v5" else "v2"
                    AdminUserStatus.ACTIVE -> "v3"
                    AdminUserStatus.DELETED -> "v4"
                }
                current = current.copy(status = nextStatus, version = nextVersion)
                current
            }
        ))

        launchDetail(targetUser.uid).use {
            confirmStatus(R.id.btn_admin_user_lock, R.string.admin_user_confirm_lock_title, R.string.admin_user_action_lock, confirm = false)
            assertEquals(0, statusChanges.size)

            confirmStatus(R.id.btn_admin_user_lock, R.string.admin_user_confirm_lock_title, R.string.admin_user_action_lock)
            confirmStatus(R.id.btn_admin_user_unlock, R.string.admin_user_confirm_unlock_title, R.string.admin_user_action_unlock)
            confirmStatus(R.id.btn_admin_user_delete, R.string.admin_user_confirm_delete_title, R.string.admin_user_action_delete)

            onView(withId(R.id.tv_admin_user_deleted_notice)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.et_admin_user_edit_name)).perform(scrollTo()).check(matches(not(isEnabled())))
            onView(withId(R.id.et_admin_user_edit_location)).perform(scrollTo()).check(matches(not(isEnabled())))
            onView(withId(R.id.btn_admin_user_save_profile)).perform(scrollTo()).check(matches(not(isEnabled())))
            onView(withId(R.id.rg_admin_user_role)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_save_role)).check(doesNotExist())

            confirmStatus(R.id.btn_admin_user_restore, R.string.admin_user_confirm_restore_title, R.string.admin_user_action_restore, confirm = false)
            assertEquals(3, statusChanges.size)

            confirmStatus(R.id.btn_admin_user_restore, R.string.admin_user_confirm_restore_title, R.string.admin_user_action_restore)
            onView(withId(R.id.tv_admin_user_deleted_notice)).check(doesNotExist())
            onView(withId(R.id.tv_admin_user_detail_status))
                .perform(scrollTo())
                .check(matches(withText(containsString(context.getString(R.string.admin_users_badge_locked)))))
            onView(withId(R.id.btn_admin_user_unlock)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.et_admin_user_edit_name)).perform(scrollTo()).check(matches(isEnabled()))
            onView(withId(R.id.rg_admin_user_role)).perform(scrollTo()).check(matches(isDisplayed()))

            instrumentation.runOnMainSync {
                assertEquals(
                    listOf(
                        AdminUserStatus.LOCKED to "v1",
                        AdminUserStatus.ACTIVE to "v2",
                        AdminUserStatus.DELETED to "v3",
                        AdminUserStatus.LOCKED to "v4"
                    ),
                    statusChanges
                )
            }
        }
    }

    @Test
    fun selfDetailWithholdsRoleAndStatusActionsWhileAllowingProfileEdit() {
        signIn(admin)
        var current = selfAdminUser
        inject(AdminDashboardActivity.UsersSource(
            get = { _, uid ->
                assertEquals(ADMIN_UID, uid)
                current
            },
            updateProfile = { _, uid, version, draft ->
                assertEquals(ADMIN_UID, uid)
                assertEquals("v1", version)
                current = current.copy(name = draft.name, location = draft.location, version = "v2")
                current
            }
        ))

        launchDetail(ADMIN_UID).use {
            onView(withId(R.id.tv_admin_user_self_notice)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.rg_admin_user_role)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_save_role)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_lock)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_delete)).check(doesNotExist())

            fill(R.id.et_admin_user_edit_name, "Admin Updated")
            tap(R.id.btn_admin_user_save_profile)
            onView(withId(R.id.et_admin_user_edit_name))
                .perform(scrollTo()).check(matches(withText("Admin Updated")))
        }
    }

    @Test
    fun versionAndStateConflictsLockMutationsUntilReloadLatestLoadsCurrentVersion() {
        signIn(admin)
        val loads = AtomicInteger()
        var current = targetUser
        val sentProfileVersions = mutableListOf<String>()
        val sentStatusVersions = mutableListOf<String>()

        inject(AdminDashboardActivity.UsersSource(
            get = { _, _ ->
                when (loads.incrementAndGet()) {
                    1 -> current
                    2 -> {
                        current = current.copy(name = "Tên mới từ phiên khác", version = "v2")
                        current
                    }
                    else -> {
                        current = current.copy(status = AdminUserStatus.LOCKED, version = "v3")
                        current
                    }
                }
            },
            updateProfile = { _, _, version, draft ->
                sentProfileVersions += version
                if (version == "v1") {
                    throw AdminUserApiException(409, AdminUserErrorReason.VERSION_CONFLICT)
                }
                current = current.copy(name = draft.name, location = draft.location, version = "v4")
                current
            },
            updateStatus = { _, _, _, version ->
                sentStatusVersions += version
                throw AdminUserApiException(409, AdminUserErrorReason.STATE_CONFLICT)
            }
        ))

        launchDetail(targetUser.uid).use {
            fill(R.id.et_admin_user_edit_name, "Chỉnh sửa cũ")
            tap(R.id.btn_admin_user_save_profile)

            onView(withId(R.id.tv_admin_user_conflict_message))
                .perform(scrollTo()).check(matches(withText(R.string.admin_user_conflict_message)))
            onView(withId(R.id.btn_admin_user_save_profile)).perform(scrollTo()).check(matches(not(isEnabled())))
            onView(withId(R.id.btn_admin_user_save_role)).perform(scrollTo()).check(matches(not(isEnabled())))
            onView(withId(R.id.btn_admin_user_lock)).perform(scrollTo()).check(matches(not(isEnabled())))
            assertEquals(1, loads.get())

            tap(R.id.btn_admin_user_reload_latest)
            onView(withId(R.id.layout_admin_user_conflict)).check(matches(not(isDisplayed())))
            onView(withId(R.id.et_admin_user_edit_name))
                .perform(scrollTo()).check(matches(withText("Tên mới từ phiên khác")))
            onView(withId(R.id.btn_admin_user_save_profile)).perform(scrollTo()).check(matches(isEnabled()))

            confirmStatus(R.id.btn_admin_user_lock, R.string.admin_user_confirm_lock_title, R.string.admin_user_action_lock)
            onView(withId(R.id.tv_admin_user_conflict_message))
                .perform(scrollTo()).check(matches(withText(R.string.admin_user_error_state_conflict)))
            onView(withId(R.id.btn_admin_user_save_profile)).perform(scrollTo()).check(matches(not(isEnabled())))

            tap(R.id.btn_admin_user_reload_latest)
            onView(withId(R.id.layout_admin_user_conflict)).check(matches(not(isDisplayed())))
            fill(R.id.et_admin_user_edit_name, "Chỉnh sửa hợp lệ")
            tap(R.id.btn_admin_user_save_profile)
            onView(withId(R.id.et_admin_user_edit_name))
                .perform(scrollTo()).check(matches(withText("Chỉnh sửa hợp lệ")))

            assertEquals(3, loads.get())
            instrumentation.runOnMainSync {
                assertEquals(listOf("v1", "v3"), sentProfileVersions)
                assertEquals(listOf("v2"), sentStatusVersions)
            }
        }
    }

    @Test
    fun pauseClearsSensitiveViewsAndInFlightMutationRequiresReloadOnResume() {
        signIn(admin)
        val listCalls = AtomicInteger()
        val getCalls = AtomicInteger()
        val pendingSave = CompletableDeferred<AdminManagedUser>()
        inject(AdminDashboardActivity.UsersSource(
            list = { _, _, _, _, page, size ->
                listCalls.incrementAndGet()
                AdminManagedUserPage(listOf(targetUser), page, size, hasMore = false)
            },
            get = { _, _ ->
                getCalls.incrementAndGet()
                targetUser
            },
            updateProfile = { _, _, _, _ -> pendingSave.await() }
        ))

        ActivityScenario.launch(AdminUsersActivity::class.java).use { scenario ->
            onView(withText(targetUser.name)).perform(scrollTo()).check(matches(isDisplayed()))
            val contentRef = AtomicReference<ViewGroup>()
            scenario.onActivity { contentRef.set(it.findViewById(R.id.admin_users_content)) }

            scenario.moveToState(Lifecycle.State.STARTED)
            instrumentation.runOnMainSync { assertEquals(0, contentRef.get().childCount) }

            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            onView(withText(targetUser.name)).perform(scrollTo()).check(matches(isDisplayed()))
            assertEquals(2, listCalls.get())
        }

        launchDetail(targetUser.uid).use { scenario ->
            onView(withId(R.id.et_admin_user_edit_name))
                .perform(scrollTo()).check(matches(withText(targetUser.name)))
            val contentRef = AtomicReference<ViewGroup>()
            scenario.onActivity { contentRef.set(it.findViewById(R.id.admin_user_detail_content)) }

            fill(R.id.et_admin_user_edit_name, "Đang gửi")
            tap(R.id.btn_admin_user_save_profile)
            onView(withId(R.id.layout_admin_user_detail_pending))
                .perform(scrollTo()).check(matches(isDisplayed()))

            scenario.moveToState(Lifecycle.State.STARTED)
            instrumentation.runOnMainSync { assertEquals(0, contentRef.get().childCount) }

            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            onView(withId(R.id.tv_admin_user_conflict_message))
                .perform(scrollTo()).check(matches(withText(R.string.admin_user_error_outcome_unknown)))
            onView(withId(R.id.btn_admin_user_save_profile)).perform(scrollTo()).check(matches(not(isEnabled())))

            tap(R.id.btn_admin_user_reload_latest)
            onView(withId(R.id.layout_admin_user_conflict)).check(matches(not(isDisplayed())))
            onView(withId(R.id.btn_admin_user_save_profile)).perform(scrollTo()).check(matches(isEnabled()))
            assertEquals(3, getCalls.get())
        }
    }

    @Test
    fun roleLossAndAccountSwitchDiscardStaleResponsesAndRejectionsWithholdControls() {
        signIn(admin)
        val deferredUser = CompletableDeferred<AdminManagedUser>()
        inject(AdminDashboardActivity.UsersSource(
            list = { _, _, _, _, page, size ->
                AdminManagedUserPage(listOf(targetUser), page, size, hasMore = false)
            },
            get = { _, _ -> deferredUser.await() }
        ))

        ActivityScenario.launch(AdminUsersActivity::class.java).use { scenario ->
            onView(withText(targetUser.name)).perform(scrollTo()).check(matches(isDisplayed()))
            val contentRef = AtomicReference<ViewGroup>()
            scenario.onActivity {
                contentRef.set(it.findViewById(R.id.admin_users_content))
                session.switchTo(admin.copy(role = "user"))
            }
            assertDestroyed(scenario)
            instrumentation.runOnMainSync { assertEquals(0, contentRef.get().childCount) }
        }

        signIn(admin)
        launchDetail(targetUser.uid).use { scenario ->
            onView(withText(R.string.admin_user_detail_loading)).check(matches(isDisplayed()))
            val contentRef = AtomicReference<ViewGroup>()
            scenario.onActivity {
                contentRef.set(it.findViewById(R.id.admin_user_detail_content))
                signIn(online("another-admin-uid", role = "admin"))
                deferredUser.complete(targetUser)
            }
            assertDestroyed(scenario)
            instrumentation.runOnMainSync { assertEquals(0, contentRef.get().childCount) }
        }

        signIn(admin)
        inject(AdminDashboardActivity.UsersSource(
            get = { _, _ -> targetUser },
            updateStatus = { _, _, _, _ -> throw AdminRejectedException(403) }
        ))
        launchDetail(targetUser.uid).use {
            confirmStatus(R.id.btn_admin_user_lock, R.string.admin_user_confirm_lock_title, R.string.admin_user_action_lock)
            onView(withText(R.string.admin_overview_forbidden)).check(matches(isDisplayed()))
            onView(withId(R.id.et_admin_user_edit_name)).check(doesNotExist())
            onView(withId(R.id.btn_admin_user_lock)).check(doesNotExist())
        }
    }

    private fun inject(
        users: AdminDashboardActivity.UsersSource = AdminDashboardActivity.UsersSource(),
        overviewSource: suspend (String) -> AdminOverview = { overview }
    ) {
        AdminDashboardActivity.debugSource = AdminDashboardActivity.Source(session, overviewSource, users = users)
    }

    private fun launchDetail(uid: String): ActivityScenario<AdminUserDetailActivity> = ActivityScenario.launch(
        Intent(context, AdminUserDetailActivity::class.java).putExtra(AdminUserDetailActivity.EXTRA_USER_UID, uid)
    )

    private fun tap(id: Int) = onView(withId(id)).perform(scrollTo(), click())

    private fun fill(id: Int, text: String) =
        onView(withId(id)).perform(scrollTo(), replaceText(text), closeSoftKeyboard())

    private fun assertDetailError(message: Int) =
        onView(withId(R.id.tv_admin_user_detail_error)).perform(scrollTo()).check(matches(withText(message)))

    private fun confirmStatus(buttonId: Int, title: Int, actionLabel: Int, confirm: Boolean = true) {
        tap(buttonId)
        onView(withText(title)).inRoot(isDialog()).check(matches(isDisplayed()))
        onView(withText(if (confirm) actionLabel else R.string.admin_create_user_cancel))
            .inRoot(isDialog()).perform(click())
        instrumentation.waitForIdleSync()
    }

    private fun signIn(identity: FirebaseSession.Identity.Online, anonymous: Boolean = false) {
        auth.user = FirebaseUserInfo(identity.uid, identity.email, identity.name, null, anonymous)
        session.switchTo(identity)
    }

    private fun online(uid: String, role: String) =
        FirebaseSession.Identity.Online(uid, "admin@example.org", "Admin", role)

    private fun assertDestroyed(scenario: ActivityScenario<*>) {
        val deadline = SystemClock.uptimeMillis() + 15_000L
        while (scenario.state != Lifecycle.State.DESTROYED && SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            SystemClock.sleep(50L)
        }
        assertEquals(Lifecycle.State.DESTROYED, scenario.state)
    }

    private data class ListRequest(
        val query: String?,
        val role: AdminUserRoleFilter,
        val status: AdminUserStatusFilter,
        val page: Int,
        val size: Int
    )

    private class FakeAuthGateway : AuthGateway {
        @Volatile
        var user: FirebaseUserInfo? = null
        override fun isConfigured() = true
        override fun currentUser() = user
        override fun signInWithEmail(email: String, password: String): Nothing = error("Unused")
        override fun createUserWithEmail(name: String, email: String, password: String): Nothing = error("Unused")
        override fun signInWithGoogleIdToken(idToken: String): Nothing = error("Unused")
        override fun sendPasswordResetEmail(email: String): Nothing = error("Unused")
        override fun updateDisplayName(name: String): Nothing = error("Unused")
        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): Nothing = error("Unused")
        override fun signOut() {
            user = null
        }
    }

    private companion object {
        const val ADMIN_UID = "users-admin-uid"
    }
}
