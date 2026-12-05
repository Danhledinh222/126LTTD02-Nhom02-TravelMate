package com.example.travelmate.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FirebaseSessionTest {
    private class FakeAuthGateway : AuthGateway {
        var configured = true
        var user: FirebaseUserInfo? = null
        var tokenToReturn: String? = "token-123"
        var onGetToken: (() -> Unit)? = null
        var lastForceRefresh: Boolean? = null
        val tokenRequests = mutableListOf<Pair<String, Boolean>>()

        override fun isConfigured(): Boolean = configured
        override fun currentUser(): FirebaseUserInfo? = user
        override fun signInWithEmail(email: String, password: String): GatewayResult<FirebaseUserInfo> =
            GatewayResult.Failure("not-used")
        override fun createUserWithEmail(name: String, email: String, password: String): GatewayResult<FirebaseUserInfo> =
            GatewayResult.Failure("not-used")
        override fun signInWithGoogleIdToken(idToken: String): GatewayResult<FirebaseUserInfo> =
            GatewayResult.Failure("not-used")
        override fun sendPasswordResetEmail(email: String): GatewayResult<Unit> =
            GatewayResult.Success(Unit)
        override fun updateDisplayName(name: String): GatewayResult<Unit> =
            GatewayResult.Success(Unit)

        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): String? {
            tokenRequests += expectedUid to forceRefresh
            lastForceRefresh = forceRefresh
            onGetToken?.invoke()
            return if (user?.uid == expectedUid) tokenToReturn else null
        }

        override fun signOut() {
            user = null
        }
    }

    @Test
    fun signedOutAndDemoSessionsNeverExposeFirebaseUidOrRequestToken() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-1", "a@example.com", "User", null)
        }
        val session = FirebaseSession(gateway, isMainThread = { false })

        for (identity in listOf(FirebaseSession.Identity.SignedOut, FirebaseSession.Identity.Demo("Minh"))) {
            session.switchTo(identity)
            assertEquals(identity, session.activeIdentity())
            assertNull(session.currentUid())
            assertNull(session.getIdTokenBlocking("uid-1"))
            assertNull(session.getIdTokenBlocking("uid-1", forceRefresh = true))
        }
        assertTrue(gateway.tokenRequests.isEmpty())
    }

    @Test
    fun confirmedOnlineSessionReturnsUidAndTokenForMatchingUidOnly() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-1", "a@example.com", "User", null)
            tokenToReturn = "jwt-abc"
        }
        val session = FirebaseSession(gateway, isMainThread = { false })
        session.switchTo(FirebaseSession.Identity.Online("uid-1", "a@example.com", "User"))

        assertEquals("uid-1", session.currentUid())
        assertEquals("jwt-abc", session.getIdTokenBlocking("uid-1", forceRefresh = true))
        assertEquals(true, gateway.lastForceRefresh)
        assertNull(session.getIdTokenBlocking("uid-2"))
        assertEquals(listOf("uid-1" to true), gateway.tokenRequests)
    }

    @Test
    fun sdkUserMismatchInvalidatesCurrentUidAndToken() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-other", "b@example.com", "Other", null)
        }
        val session = FirebaseSession(gateway, isMainThread = { false })
        session.switchTo(FirebaseSession.Identity.Online("uid-1", "a@example.com", "User"))

        assertNull(session.currentUid())
        assertNull(session.getIdTokenBlocking("uid-1"))
        assertTrue(gateway.tokenRequests.isEmpty())
    }

    @Test
    fun blankAndMissingTokensAreRejectedWithoutChangingConfirmedUid() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-1", "a@example.com", "User", null)
        }
        val session = FirebaseSession(gateway, isMainThread = { false })
        session.switchTo(FirebaseSession.Identity.Online("uid-1", "a@example.com", "User"))

        for (token in listOf(null, "", " \t")) {
            gateway.tokenToReturn = token
            assertNull(session.getIdTokenBlocking("uid-1"))
            assertEquals("uid-1", session.currentUid())
        }
        assertEquals(List(3) { "uid-1" to false }, gateway.tokenRequests)
    }

    @Test
    fun replacementOnlineSessionForSameUidDuringTokenFetchDiscardsReturnedToken() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-1", "a@example.com", "User", null)
        }
        val session = FirebaseSession(gateway, isMainThread = { false })
        val original = FirebaseSession.Identity.Online("uid-1", "a@example.com", "User")
        session.switchTo(original)
        gateway.onGetToken = { session.switchTo(original.copy()) }

        assertNull(session.getIdTokenBlocking("uid-1"))
        assertEquals("uid-1", session.currentUid())
        assertEquals(listOf("uid-1" to false), gateway.tokenRequests)
    }

    @Test
    fun getIdTokenBlockingThrowsOnMainThread() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-1", "a@example.com", "User", null)
        }
        val session = FirebaseSession(gateway, isMainThread = { true })
        session.switchTo(FirebaseSession.Identity.Online("uid-1", "a@example.com", "User"))

        assertThrows(IllegalStateException::class.java) {
            session.getIdTokenBlocking("uid-1")
        }
    }

    @Test
    fun anonymousSdkUserInvalidatesCurrentUidAndToken() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-1", "", null, null, isAnonymous = true)
            tokenToReturn = "jwt-anon"
        }
        val session = FirebaseSession(gateway, isMainThread = { false })
        session.switchTo(FirebaseSession.Identity.Online("uid-1", "a@example.com", "User"))

        assertNull(session.currentUid())
        assertNull(session.getIdTokenBlocking("uid-1"))
        assertTrue(gateway.tokenRequests.isEmpty())
    }

    @Test
    fun signOutDuringTokenFetchDiscardsReturnedToken() {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo("uid-1", "a@example.com", "User", null)
            tokenToReturn = "jwt-stale"
        }
        val session = FirebaseSession(gateway, isMainThread = { false })
        session.switchTo(FirebaseSession.Identity.Online("uid-1", "a@example.com", "User"))
        gateway.onGetToken = {
            session.switchTo(FirebaseSession.Identity.SignedOut)
        }

        assertNull(session.getIdTokenBlocking("uid-1"))
    }
}
