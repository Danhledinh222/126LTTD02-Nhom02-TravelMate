package com.example.travelmate

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.remote.AuthGateway
import com.example.travelmate.data.remote.FirebaseUserInfo
import com.example.travelmate.data.remote.GatewayResult
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.repository.AuthActionResult
import com.example.travelmate.data.repository.AuthRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class AuthRepositoryIsolationInstrumentedTest {
    private lateinit var authDb: TravelMateDatabase
    private val executor = Executors.newSingleThreadExecutor()

    private class FakeAuthGateway : AuthGateway {
        var current: FirebaseUserInfo? = null
        var nextLoginResult: GatewayResult<FirebaseUserInfo>? = null
        var tokenValue: String? = "fb-id-token"

        override fun isConfigured(): Boolean = true
        override fun currentUser(): FirebaseUserInfo? = current
        override fun signInWithEmail(email: String, password: String): GatewayResult<FirebaseUserInfo> {
            val result = nextLoginResult ?: GatewayResult.Success(
                FirebaseUserInfo("uid-$email", email, "User", null)
            )
            if (result is GatewayResult.Success) current = result.data
            return result
        }
        override fun createUserWithEmail(name: String, email: String, password: String): GatewayResult<FirebaseUserInfo> {
            val info = FirebaseUserInfo("uid-reg-$email", email, name, null)
            current = info
            return GatewayResult.Success(info)
        }
        override fun signInWithGoogleIdToken(idToken: String): GatewayResult<FirebaseUserInfo> {
            val info = FirebaseUserInfo("uid-google", "google@test.vn", "Google User", null)
            current = info
            return GatewayResult.Success(info)
        }
        override fun sendPasswordResetEmail(email: String): GatewayResult<Unit> = GatewayResult.Success(Unit)
        override fun updateDisplayName(name: String): GatewayResult<Unit> = GatewayResult.Success(Unit)
        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): String? =
            if (current?.uid == expectedUid) tokenValue else null
        override fun signOut() {
            current = null
        }
    }

    private fun apiClientWith(handler: (String, String, String, String?) -> TravelMateApiClient.ApiResponse) =
        TravelMateApiClient(
            "https://api.travelmate.example",
            object : TravelMateApiClient.HttpTransport {
                override fun execute(method: String, url: String, idToken: String, body: String?) =
                    handler(method, url, idToken, body)
                override fun executeMultipart(
                    method: String,
                    url: String,
                    idToken: String,
                    file: TravelMateApiClient.MultipartFile,
                    fields: Map<String, String>
                ) = TravelMateApiClient.ApiResponse(200, "{}")
            }
        )

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        authDb = Room.inMemoryDatabaseBuilder(context, TravelMateDatabase::class.java)
            .addMigrations(TravelMateDatabase.MIGRATION_1_2).build()
        context.getSharedPreferences("travelmate_firebase_session", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        authDb.close()
        executor.shutdownNow()
    }

    @Test
    fun loginSyncsBackendIsolatesScopesAndClearsOnLogout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val gateway = FakeAuthGateway()
        var scopeChanges = 0
        val repo = AuthRepository(
            context = context,
            database = authDb,
            legacyImporter = LegacyPreferencesImporter(context, authDb, importLegacySharedPrefs = true),
            ioExecutor = executor,
            gateway = gateway,
            apiClient = apiClientWith { _, _, _, _ ->
                TravelMateApiClient.ApiResponse(
                    200,
                    """{"uid":"uid-a@test.vn","email":"a@test.vn","name":"Alice","role":"User","avatarUrl":null,"isLocked":false}"""
                )
            },
            clock = { 1_000_000L },
            onScopeChanged = { scopeChanges++ }
        )

        val result = repo.loginWithResult("a@test.vn", "TravelMate123", remember = true)
        assertTrue(result is AuthActionResult.Success)
        assertEquals("uid-a@test.vn", repo.currentFirebaseUid())
        assertTrue(repo.activeStorageScopeKey().startsWith("uid_"))
        val uidScope = repo.activeStorageScopeKey()

        // Chuyển sang demo phải cô lập hoàn toàn khỏi phiên Firebase trước đó.
        val demoResult = repo.loginWithResult(AuthRepository.DEMO_EMAIL, AuthRepository.DEMO_PASSWORD, remember = false)
        assertTrue(demoResult is AuthActionResult.Success)
        assertNull(repo.currentFirebaseUid())
        assertEquals("demo", repo.activeStorageScopeKey())
        assertFalse(uidScope == repo.activeStorageScopeKey())

        repo.logout()
        assertFalse(repo.isSignedIn())
        assertNull(repo.currentFirebaseUid())
        assertEquals("guest", repo.activeStorageScopeKey())
        assertTrue(scopeChanges >= 3)
    }

    @Test
    fun lockedBackendAccountRejectsLoginAndSignsOutFirebase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val gateway = FakeAuthGateway()
        val repo = AuthRepository(
            context = context,
            database = authDb,
            legacyImporter = LegacyPreferencesImporter(context, authDb, importLegacySharedPrefs = true),
            ioExecutor = executor,
            gateway = gateway,
            apiClient = apiClientWith { _, _, _, _ ->
                TravelMateApiClient.ApiResponse(403, """{"detail":"Tài khoản đã bị khóa."}""")
            },
            clock = { 1_000_000L },
            onScopeChanged = {}
        )

        val result = repo.loginWithResult("locked@test.vn", "TravelMate123", remember = true)
        assertTrue(result is AuthActionResult.Failure)
        assertFalse(repo.isSignedIn())
        assertNull(repo.currentFirebaseUid())
        assertNull(gateway.currentUser())
    }

    @Test
    fun rejectedLoginAfterActiveSessionClearsScopeAndSignsOut() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val gateway = FakeAuthGateway()
        var scopeChanges = 0
        var shouldLockNext = false
        val repo = AuthRepository(
            context = context,
            database = authDb,
            legacyImporter = LegacyPreferencesImporter(context, authDb, importLegacySharedPrefs = true),
            ioExecutor = executor,
            gateway = gateway,
            apiClient = apiClientWith { _, _, _, _ ->
                if (shouldLockNext) {
                    TravelMateApiClient.ApiResponse(403, """{"detail":"Tài khoản đã bị khóa."}""")
                } else {
                    TravelMateApiClient.ApiResponse(
                        200,
                        """{"uid":"uid-a@test.vn","email":"a@test.vn","name":"Alice","role":"User","avatarUrl":null,"isLocked":false}"""
                    )
                }
            },
            clock = { 1_000_000L },
            onScopeChanged = { scopeChanges++ }
        )

        assertTrue(repo.loginWithResult("a@test.vn", "TravelMate123", remember = true) is AuthActionResult.Success)
        assertEquals("uid-a@test.vn", repo.currentFirebaseUid())
        val changesAfterFirstLogin = scopeChanges

        shouldLockNext = true
        val rejected = repo.loginWithResult("locked@test.vn", "TravelMate123", remember = true)
        assertTrue(rejected is AuthActionResult.Failure)
        assertNull(repo.currentFirebaseUid())
        assertEquals("guest", repo.activeStorageScopeKey())
        assertTrue(scopeChanges > changesAfterFirstLogin)
    }

    @Test
    fun adminRoleIsEnforcedOnlyForConfirmedBackendAdminAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val gateway = FakeAuthGateway()
        var currentRole = "user"
        fun createRepo() = AuthRepository(
            context = context,
            database = authDb,
            legacyImporter = LegacyPreferencesImporter(context, authDb, importLegacySharedPrefs = true),
            ioExecutor = executor,
            gateway = gateway,
            apiClient = apiClientWith { _, _, _, _ ->
                TravelMateApiClient.ApiResponse(
                    200,
                    """{"uid":"uid-role@test.vn","email":"role@test.vn","name":"Role User","role":"$currentRole","avatarUrl":null,"isLocked":false}"""
                )
            },
            clock = { 1_000_000L },
            onScopeChanged = {}
        )

        val repo = createRepo()
        assertFalse(repo.isAdmin())

        repo.enterGuest()
        assertFalse(repo.isAdmin())

        assertTrue(repo.loginWithResult(AuthRepository.DEMO_EMAIL, AuthRepository.DEMO_PASSWORD, remember = false) is AuthActionResult.Success)
        assertFalse(repo.isAdmin())

        currentRole = "user"
        assertTrue(repo.loginWithResult("role@test.vn", "TravelMate123", remember = true) is AuthActionResult.Success)
        assertEquals("user", repo.currentRole())
        assertFalse(repo.isAdmin())

        // Backend profile refresh promotes to admin -> isAdmin updates and persists across restart.
        assertTrue(repo.applyBackendUserProfile("uid-role@test.vn", "Role User", null, null, role = "admin"))
        assertTrue(repo.isAdmin())

        val restartedRepo = createRepo()
        assertTrue(restartedRepo.isAdmin())

        // Revoking role back to user removes admin access.
        assertTrue(restartedRepo.applyBackendUserProfile("uid-role@test.vn", "Role User", null, null, role = "user"))
        assertFalse(restartedRepo.isAdmin())

        restartedRepo.logout()
        assertFalse(restartedRepo.isAdmin())
        assertNull(restartedRepo.currentRole())
    }
}
