package com.example.travelmate.data.remote

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetSocketAddress

class TravelMateApiClientTest {
    private class RecordingTransport(
        private val handler: (String, String, String, String?) -> TravelMateApiClient.ApiResponse
    ) : TravelMateApiClient.HttpTransport {
        var lastMethod: String? = null
        var lastUrl: String? = null
        var lastToken: String? = null
        var lastBody: String? = null
        var lastMultipartFields: Map<String, String>? = null
        var lastMultipartBytes: ByteArray? = null

        override fun execute(
            method: String,
            url: String,
            idToken: String,
            body: String?
        ): TravelMateApiClient.ApiResponse {
            lastMethod = method
            lastUrl = url
            lastToken = idToken
            lastBody = body
            return handler(method, url, idToken, body)
        }

        override fun executeMultipart(
            method: String,
            url: String,
            idToken: String,
            file: TravelMateApiClient.MultipartFile,
            fields: Map<String, String>
        ): TravelMateApiClient.ApiResponse {
            lastMethod = method
            lastUrl = url
            lastToken = idToken
            lastMultipartFields = fields
            lastMultipartBytes = file.openStream().use { it.readBytes() }
            return handler(method, url, idToken, null)
        }
    }

    @Test
    fun requestResolvesRelativePathAndForwardsMethodTokenBody() {
        val transport = RecordingTransport { _, _, _, _ ->
            TravelMateApiClient.ApiResponse(200, """{"ok":true}""")
        }
        val client = TravelMateApiClient("https://api.travelmate.example", transport)

        val response = client.request(
            method = "post",
            path = "api/trips",
            idToken = "token-xyz",
            body = JSONObject().put("name", "Da Nang")
        )

        assertEquals(200, response.statusCode)
        assertEquals("POST", transport.lastMethod)
        assertEquals("https://api.travelmate.example/api/trips", transport.lastUrl)
        assertEquals("token-xyz", transport.lastToken)
        assertEquals("""{"name":"Da Nang"}""", transport.lastBody)
    }

    @Test
    fun requestRejectsAbsoluteUrlsAndInsecureRemoteHosts() {
        val transport = RecordingTransport { _, _, _, _ -> TravelMateApiClient.ApiResponse(200, "{}") }
        val httpsClient = TravelMateApiClient("https://api.travelmate.example", transport)

        assertThrows(IllegalArgumentException::class.java) {
            httpsClient.request("GET", "https://evil.example/steal", "secret-token")
        }
        assertThrows(IllegalArgumentException::class.java) {
            httpsClient.request("GET", "//evil.example/steal", "secret-token")
        }

        val insecureClient = TravelMateApiClient("http://api.travelmate.example", transport)
        assertThrows(IllegalStateException::class.java) {
            insecureClient.request("GET", "/api/auth/me", "secret-token")
        }
    }

    @Test
    fun requestMultipartStreamsFileAndClosesInput() {
        var closed = false
        val payload = "hello-image".toByteArray(Charsets.UTF_8)
        val trackedStream = object : ByteArrayInputStream(payload) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        val transport = RecordingTransport { _, _, _, _ ->
            TravelMateApiClient.ApiResponse(201, """{"uploaded":true}""")
        }
        val client = TravelMateApiClient("https://api.travelmate.example", transport)

        val response = client.requestMultipart(
            method = "POST",
            path = "/api/trips/1/photos",
            idToken = "token-abc",
            file = TravelMateApiClient.MultipartFile(
                fieldName = "file",
                fileName = "photo.jpg",
                contentType = "image/jpeg",
                openStream = { trackedStream }
            ),
            fields = mapOf("caption" to "Bien My Khe")
        )

        assertEquals(201, response.statusCode)
        assertTrue(closed)
        assertEquals("hello-image", transport.lastMultipartBytes?.toString(Charsets.UTF_8))
        assertEquals(mapOf("caption" to "Bien My Khe"), transport.lastMultipartFields)
    }

    @Test
    fun updateCurrentUserSendsPutMePayloadWithLocationAndAvatar() {
        val transport = RecordingTransport { _, _, _, _ ->
            TravelMateApiClient.ApiResponse(
                200,
                """{"uid":"uid-1","email":"a@b.com","name":"Lan Anh","location":"Hội An, Việt Nam","role":"user","avatarUrl":"https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/uid-1/a.jpg","isLocked":false}"""
            )
        }
        val client = TravelMateApiClient("https://api.travelmate.example", transport)

        val result = client.updateCurrentUser(
            idToken = "tok-1",
            name = "  Lan Anh  ",
            location = "  Hội An, Việt Nam  ",
            avatarUrl = "https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/uid-1/a.jpg"
        )
        assertTrue(result is TravelMateApiClient.AuthSyncResult.Success)
        val user = (result as TravelMateApiClient.AuthSyncResult.Success).user
        assertEquals("Lan Anh", user.name)
        assertEquals("Hội An, Việt Nam", user.location)
        assertEquals("PUT", transport.lastMethod)
        assertEquals("https://api.travelmate.example/api/auth/me", transport.lastUrl)
        val sentJson = JSONObject(transport.lastBody!!)
        assertEquals("Lan Anh", sentJson.getString("name"))
        assertEquals("Hội An, Việt Nam", sentJson.getString("location"))
        assertEquals(
            "https://res.cloudinary.com/demo/image/upload/v1/travelmate/avatars/uid-1/a.jpg",
            sentJson.getString("avatarUrl")
        )

        val retainAvatar = client.updateCurrentUser(
            idToken = "tok-1",
            name = "Lan Anh",
            location = "Hội An",
            avatarUrl = null,
            replaceAvatar = false
        )
        assertTrue(retainAvatar is TravelMateApiClient.AuthSyncResult.Success)
        val retainedJson = JSONObject(transport.lastBody!!)
        assertTrue(!retainedJson.has("avatarUrl"))

        val badAvatar = client.updateCurrentUser("tok-1", "Lan", "Đà Nẵng", "http://insecure.example/a.jpg")
        assertTrue(badAvatar is TravelMateApiClient.AuthSyncResult.Error)
        val blankName = client.updateCurrentUser("tok-1", "   ", "Đà Nẵng", null)
        assertTrue(blankName is TravelMateApiClient.AuthSyncResult.Error)
    }

    @Test
    fun loginWithFirebaseTokenParsesSuccessLockedUnauthorizedAndNetworkErrors() {
        val okTransport = RecordingTransport { _, _, _, _ ->
            TravelMateApiClient.ApiResponse(
                200,
                """{"uid":"uid-1","email":"a@b.com","name":"An","role":"User","avatarUrl":null,"isLocked":false}"""
            )
        }
        val okClient = TravelMateApiClient("https://api.travelmate.example", okTransport)
        val ok = okClient.loginWithFirebaseToken("tok", name = "An", avatarUrl = "https://cdn.example/a.jpg")
        assertTrue(ok is TravelMateApiClient.AuthSyncResult.Success)
        assertEquals("uid-1", (ok as TravelMateApiClient.AuthSyncResult.Success).user.uid)

        val lockedClient = TravelMateApiClient(
            "https://api.travelmate.example",
            RecordingTransport { _, _, _, _ ->
                TravelMateApiClient.ApiResponse(403, """{"title":"Account locked","detail":"Tài khoản đã bị khóa."}""")
            }
        )
        val locked = lockedClient.loginWithFirebaseToken("tok")
        assertTrue(locked is TravelMateApiClient.AuthSyncResult.Locked)
        assertEquals("Tài khoản đã bị khóa.", (locked as TravelMateApiClient.AuthSyncResult.Locked).message)

        val unauthClient = TravelMateApiClient(
            "https://api.travelmate.example",
            RecordingTransport { _, _, _, _ -> TravelMateApiClient.ApiResponse(401, "{}") }
        )
        assertTrue(unauthClient.loginWithFirebaseToken("tok") is TravelMateApiClient.AuthSyncResult.Unauthorized)

        val failingClient = TravelMateApiClient(
            "https://api.travelmate.example",
            RecordingTransport { _, _, _, _ -> throw IOException("timeout") }
        )
        assertTrue(failingClient.loginWithFirebaseToken("tok") is TravelMateApiClient.AuthSyncResult.Error)
    }

    @Test
    fun realHttpTransportSendsBearerJsonAndMultipartOverLoopback() {
        var authHeader: String? = null
        var receivedJsonBody: String? = null
        var receivedMultipartHeader: String? = null
        var receivedMultipartBody: String? = null

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/auth/login") { exchange ->
            authHeader = exchange.requestHeaders.getFirst("Authorization")
            receivedJsonBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val bytes = """{"uid":"u-loop","email":"loop@test.vn","name":"Loop","role":"User","avatarUrl":null,"isLocked":false}"""
                .toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/api/upload") { exchange ->
            receivedMultipartHeader = exchange.requestHeaders.getFirst("Content-Type")
            receivedMultipartBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val bytes = """{"ok":true}""".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(201, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = TravelMateApiClient("http://127.0.0.1:${server.address.port}")
            val loginResult = client.loginWithFirebaseToken("fb-tok-99", name = "Loop")
            assertTrue(loginResult is TravelMateApiClient.AuthSyncResult.Success)
            assertEquals("Bearer fb-tok-99", authHeader)
            assertTrue(receivedJsonBody.orEmpty().contains("\"name\":\"Loop\""))

            val uploadResult = client.requestMultipart(
                method = "POST",
                path = "/api/upload",
                idToken = "fb-tok-99",
                file = TravelMateApiClient.MultipartFile(
                    fieldName = "photo",
                    fileName = "trip.jpg",
                    contentType = "image/jpeg",
                    openStream = { ByteArrayInputStream("img-bytes".toByteArray(Charsets.UTF_8)) }
                ),
                fields = mapOf("tripId" to "t-42")
            )
            assertEquals(201, uploadResult.statusCode)
            assertTrue(receivedMultipartHeader.orEmpty().startsWith("multipart/form-data; boundary="))
            val bodyText = receivedMultipartBody.orEmpty()
            assertTrue(bodyText.contains("name=\"tripId\""))
            assertTrue(bodyText.contains("t-42"))
            assertTrue(bodyText.contains("name=\"photo\"; filename=\"trip.jpg\""))
            assertTrue(bodyText.contains("img-bytes"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun parseUserResponseNormalizesNullOrMissingRoleToUserAndPreservesAdmin() {
        val nullRoleClient = TravelMateApiClient(
            "https://api.travelmate.example",
            RecordingTransport { _, _, _, _ ->
                TravelMateApiClient.ApiResponse(
                    200,
                    """{"uid":"u-1","email":"a@b.com","name":"An","role":null,"avatarUrl":null,"isLocked":false}"""
                )
            }
        )
        val userWithNullRole = (nullRoleClient.fetchCurrentUser("tok") as TravelMateApiClient.AuthSyncResult.Success).user
        assertEquals("user", userWithNullRole.role)

        val adminClient = TravelMateApiClient(
            "https://api.travelmate.example",
            RecordingTransport { _, _, _, _ ->
                TravelMateApiClient.ApiResponse(
                    200,
                    """{"uid":"u-admin","email":"admin@b.com","name":"Admin","role":"admin","avatarUrl":null,"isLocked":false}"""
                )
            }
        )
        val adminUser = (adminClient.fetchCurrentUser("tok") as TravelMateApiClient.AuthSyncResult.Success).user
        assertEquals("admin", adminUser.role)
    }

    @Test
    fun paddedRoleCannotGrantAdminAndPaddedUidCannotResolveAnotherAccount() {
        fun profile(uid: String, role: String) = TravelMateApiClient(
            "https://api.travelmate.example", RecordingTransport { _, _, _, _ ->
                TravelMateApiClient.ApiResponse(200,
                    JSONObject().put("uid", uid).put("role", role).put("email", "x@y.example").put("name", "Test").toString())
            }
        ).fetchCurrentUser("token")
        assertEquals("user", (profile("exact", " admin ") as TravelMateApiClient.AuthSyncResult.Success).user.role)
        assertFalse(profile("exact ", "admin") is TravelMateApiClient.AuthSyncResult.Success)
    }
}
