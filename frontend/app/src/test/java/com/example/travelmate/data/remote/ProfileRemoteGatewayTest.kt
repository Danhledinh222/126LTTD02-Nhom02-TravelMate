package com.example.travelmate.data.remote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ProfileRemoteGatewayTest {
    private class FakeAuthGateway : AuthGateway {
        var user: FirebaseUserInfo? = null
        var tokenToReturn: String? = "token-initial"
        var refreshedTokenToReturn: String? = "token-refreshed"
        var forceRefreshCalls = 0

        override fun isConfigured(): Boolean = true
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
            if (forceRefresh) forceRefreshCalls++
            if (user?.uid != expectedUid) return null
            return if (forceRefresh) refreshedTokenToReturn else tokenToReturn
        }

        override fun signOut() {
            user = null
        }
    }

    private data class RecordedCall(
        val method: String,
        val url: String,
        val token: String,
        val body: String?,
        val multipartFileName: String? = null
    )

    private class RecordingTransport(
        private val handler: (RecordedCall) -> TravelMateApiClient.ApiResponse
    ) : TravelMateApiClient.HttpTransport {
        val calls = mutableListOf<RecordedCall>()

        override fun execute(
            method: String,
            url: String,
            idToken: String,
            body: String?
        ): TravelMateApiClient.ApiResponse {
            val call = RecordedCall(method, url, idToken, body)
            calls.add(call)
            return handler(call)
        }

        override fun executeMultipart(
            method: String,
            url: String,
            idToken: String,
            file: TravelMateApiClient.MultipartFile,
            fields: Map<String, String>
        ): TravelMateApiClient.ApiResponse {
            file.openStream().use { it.readBytes() }
            val call = RecordedCall(method, url, idToken, null, multipartFileName = file.fileName)
            calls.add(call)
            return handler(call)
        }
    }

    private fun createOnlineSession(uid: String): Pair<FirebaseSession, FakeAuthGateway> {
        val gateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo(uid = uid, email = "user@example.com", displayName = "An", photoUrl = null)
        }
        val session = FirebaseSession(gateway, isMainThread = { false })
        session.switchTo(FirebaseSession.Identity.Online(uid, "user@example.com", "An"))
        return session to gateway
    }

    @Test
    fun uploadAvatarUsesAvatarsFolderAndValidatesReturnedHttpsUrl() {
        val (session, _) = createOnlineSession("uid-1")
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(
                200,
                """{"url":"https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/uid-1/pic.jpg","publicId":"travelmate/avatars/uid-1/pic","width":512,"height":512,"format":"jpg","bytes":20480}"""
            )
        }
        val gateway = ProfileRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", transport),
            session
        )
        val file = TravelMateApiClient.MultipartFile(
            fieldName = "file",
            fileName = "avatar.jpg",
            contentType = "image/jpeg",
            openStream = { ByteArrayInputStream("img-bytes".toByteArray()) }
        )

        val result = gateway.uploadAvatar("uid-1", file)
        assertTrue(result is TripRemoteGateway.RemoteResult.Success)
        assertEquals(
            "https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/uid-1/pic.jpg",
            (result as TripRemoteGateway.RemoteResult.Success).value.url
        )
        assertEquals("POST", transport.calls[0].method)
        assertEquals("https://api.travelmate.example/api/media/images?folder=avatars", transport.calls[0].url)

        val badGateway = ProfileRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", RecordingTransport {
                TravelMateApiClient.ApiResponse(200, """{"url":"https://localhost/avatar.jpg"}""")
            }),
            session
        )
        assertTrue(badGateway.uploadAvatar("uid-1", file) is TripRemoteGateway.RemoteResult.Error)
    }

    @Test
    fun updateProfileRetriesOn401AndGuardsAgainstUidChange() {
        val (session, authGateway) = createOnlineSession("uid-1")
        val transport = RecordingTransport { call ->
            if (call.token == "token-initial") {
                TravelMateApiClient.ApiResponse(401, "{}")
            } else {
                TravelMateApiClient.ApiResponse(
                    200,
                    """{"uid":"uid-1","email":"user@example.com","name":"Minh Tuấn","location":"Huế, Việt Nam","role":"user","avatarUrl":null,"isLocked":false}"""
                )
            }
        }
        val gateway = ProfileRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", transport),
            session
        )

        val result = gateway.updateProfile("uid-1", "Minh Tuấn", "Huế, Việt Nam", null)
        assertTrue(result is TripRemoteGateway.RemoteResult.Success)
        assertEquals(1, authGateway.forceRefreshCalls)
        assertEquals(2, transport.calls.size)
        val body = JSONObject(transport.calls[1].body!!)
        assertEquals("Minh Tuấn", body.getString("name"))
        assertEquals("Huế, Việt Nam", body.getString("location"))
        assertTrue(body.isNull("avatarUrl"))

        val retainResult = gateway.updateProfile("uid-1", "Minh Tuấn", "Huế, Việt Nam", null, replaceAvatar = false)
        assertTrue(retainResult is TripRemoteGateway.RemoteResult.Success)
        val retainedBody = JSONObject(transport.calls.last().body!!)
        assertTrue(!retainedBody.has("avatarUrl"))

        val wrongUid = gateway.updateProfile("uid-other", "Minh Tuấn", "Huế", null)
        assertTrue(wrongUid is TripRemoteGateway.RemoteResult.Error)
        assertTrue((wrongUid as TripRemoteGateway.RemoteResult.Error).isUnauthorized)
    }
}
