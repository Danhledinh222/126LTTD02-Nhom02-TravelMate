package com.example.travelmate.data.remote

import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class TripRemoteGatewayTest {
    private class FakeAuthGateway : AuthGateway {
        var configured = true
        var user: FirebaseUserInfo? = null
        var tokenToReturn: String? = "token-initial"
        var refreshedTokenToReturn: String? = "token-refreshed"
        var forceRefreshCalls = 0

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
        val multipartFieldName: String? = null,
        val multipartFileName: String? = null,
        val multipartBytes: ByteArray? = null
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
            val bytes = file.openStream().use { it.readBytes() }
            val call = RecordedCall(
                method = method,
                url = url,
                token = idToken,
                body = null,
                multipartFieldName = file.fieldName,
                multipartFileName = file.fileName,
                multipartBytes = bytes
            )
            calls.add(call)
            return handler(call)
        }
    }

    private fun createOnlineSession(uid: String = "uid-1"): Pair<FirebaseSession, FakeAuthGateway> {
        val authGateway = FakeAuthGateway().apply {
            user = FirebaseUserInfo(uid, "user@example.com", "User", null)
        }
        val session = FirebaseSession(authGateway, isMainThread = { false })
        session.switchTo(FirebaseSession.Identity.Online(uid, "user@example.com", "User"))
        return session to authGateway
    }

    private fun sampleTripJson(
        tripId: String = "11111111-1111-4111-8111-111111111111",
        stopId1: String = "22222222-2222-4222-8222-222222222222",
        stopId2: String = "33333333-3333-4333-8333-333333333333",
        expId: String = "44444444-4444-4444-8444-444444444444"
    ): String = JSONObject().apply {
        put("id", tripId)
        put("name", "Đà Nẵng 3N2Đ")
        put("destinationId", "da_nang")
        put("destinationName", "Đà Nẵng")
        put("startDate", "2026-12-01")
        put("endDate", "2026-12-03")
        put("endedOn", JSONObject.NULL)
        put("coverImageUrl", "https://cdn.example.com/trips/cover.webp")
        put("budget", 5000000L)
        put("people", 2)
        put("travelType", "Cặp đôi")
        put("interests", JSONArray().put("Biển").put("Ẩm thực"))
        put("pace", "Cân bằng")
        put("updatedAt", "2026-11-28T08:00:00Z")
        put("stops", JSONArray().apply {
            put(JSONObject().apply {
                put("id", stopId2)
                put("position", 1)
                put("title", "Cầu Rồng")
                put("category", "Tham quan")
                put("imageName", "img_cau_rong")
                put("imageUrl", "https://cdn.example.com/stops/bridge.jpg")
                put("cost", 0L)
                put("day", 1)
                put("time", "19:30")
                put("description", "Phun lửa")
                put("placeId", "cau_rong")
            })
            put(JSONObject().apply {
                put("id", stopId1)
                put("position", 0)
                put("title", "Biển Mỹ Khê")
                put("category", "Biển")
                put("imageName", "img_my_khe")
                put("imageUrl", JSONObject.NULL)
                put("cost", 100000L)
                put("day", 0)
                put("time", "08:30")
                put("description", "Tắm biển")
                put("placeId", "my_khe")
            })
        })
        put("expenses", JSONArray().apply {
            put(JSONObject().apply {
                put("id", expId)
                put("position", 0)
                put("title", "Thuê ghế bãi biển")
                put("amount", 100000L)
                put("date", "01/12/2026")
                put("stopId", stopId1)
                put("note", "2 ghế")
            })
        })
    }.toString()

    @Test
    fun parseTripResponseOrdersStopsPreservesImageUrlsAndIgnoresLegacyDrawableNames() {
        val (session, _) = createOnlineSession()
        val gateway = TripRemoteGateway(
            apiClient = TravelMateApiClient("https://api.travelmate.example", RecordingTransport {
                TravelMateApiClient.ApiResponse(200, "{}")
            }),
            firebaseSession = session
        )

        val bundle = gateway.parseTripResponse(sampleTripJson())
        assertNotNull(bundle)
        bundle!!

        assertEquals("11111111-1111-4111-8111-111111111111", bundle.trip.id)
        assertEquals("https://cdn.example.com/trips/cover.webp", bundle.trip.coverImageUrl)
        assertEquals(listOf("Biển", "Ẩm thực"), bundle.trip.interests)
        assertEquals(2, bundle.trip.stops.size)
        // Sorted by day then position: day 0 first
        assertEquals("Biển Mỹ Khê", bundle.trip.stops[0].title)
        assertTrue(bundle.trip.stops.all { it.image == 0 })
        assertTrue(bundle.trip.stops.all { it.imageName == null })
        assertNull(bundle.trip.stops[0].imageUrl)
        assertEquals("Cầu Rồng", bundle.trip.stops[1].title)
        assertEquals("https://cdn.example.com/stops/bridge.jpg", bundle.trip.stops[1].imageUrl)
        assertEquals("2026-11-28T08:00:00Z", bundle.updatedAt)

        assertEquals(1, bundle.expenses.size)
        assertEquals("44444444-4444-4444-8444-444444444444", bundle.expenses[0].id)
        assertEquals("22222222-2222-4222-8222-222222222222", bundle.expenses[0].stopId)
    }

    @Test
    fun parseTripResponseSortsByDayThenStopPositionAndExpensePosition() {
        val gateway = TripRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", RecordingTransport { error("Unexpected network call") }),
            createOnlineSession().first
        )
        val json = JSONObject(sampleTripJson())
        val stops = json.getJSONArray("stops")
        val bridge = stops.getJSONObject(0).put("day", 0).put("position", 2)
        val beach = stops.getJSONObject(1).put("day", 0).put("position", 1)
        val nextDay = JSONObject(beach.toString()).put("id", "55555555-5555-4555-8555-555555555555")
            .put("title", "Ngày tiếp theo").put("day", 1).put("position", 0)
        json.put("stops", JSONArray().put(nextDay).put(bridge).put(beach))
        val firstExpense = json.getJSONArray("expenses").getJSONObject(0).put("position", 1)
        val earlierExpense = JSONObject(firstExpense.toString()).put("id", "66666666-6666-4666-8666-666666666666")
            .put("title", "Khoản chi trước").put("position", 0)
        json.put("expenses", JSONArray().put(firstExpense).put(earlierExpense))

        val bundle = requireNotNull(gateway.parseTripResponse(json.toString()))
        assertEquals(listOf("Biển Mỹ Khê", "Cầu Rồng", "Ngày tiếp theo"), bundle.trip.stops.map { it.title })
        assertEquals(listOf("Khoản chi trước", "Thuê ghế bãi biển"), bundle.expenses.map { it.title })
        assertEquals(listOf(beach.getString("id"), beach.getString("id")), bundle.expenses.map { it.stopId })
    }

    @Test
    fun encodeUpsertRequestMapsLocalStopIdsToUuidsAndLinksExpenses() {
        val (session, _) = createOnlineSession()
        val gateway = TripRemoteGateway(
            apiClient = TravelMateApiClient("https://api.travelmate.example", RecordingTransport {
                TravelMateApiClient.ApiResponse(200, "{}")
            }),
            firebaseSession = session
        )

        val existingUuid = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        val trip = ManualTrip(
            id = "trip-local",
            name = "Hội An",
            destinationId = "hoi_an",
            destinationName = "Hội An",
            startDate = "2026-12-05",
            endDate = "2026-12-06",
            budget = 3000000L,
            people = 2,
            travelType = "Bạn bè",
            interests = listOf("Văn hóa"),
            pace = "Cân bằng",
            stops = listOf(
                TripStop(id = existingUuid, title = "Chùa Cầu", category = "Văn hóa", image = 55, cost = 0L, day = 0, time = "09:00",
                    imageName = "img_ba_na", imageUrl = "https://cdn.example.com/stops/chua_cau.jpg"),
                TripStop(id = "place_new_1", title = "Phố cổ", category = "Văn hóa", image = 0, cost = 120000L, day = 0, time = "16:00")
            ),
            coverImageUrl = "https://cdn.example.com/trips/hoian.png"
        )
        val expenses = listOf(
            ExpenseItem(title = "Vé tham quan", amount = 120000L, date = "2026-12-05", id = "local_exp_1", stopId = "place_new_1"),
            ExpenseItem(title = "Chi phí cũ", amount = 50000L, date = "2026-12-05", id = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", stopId = existingUuid),
            ExpenseItem(title = "Chi phí đã xóa điểm dừng", amount = 20000L, date = "2026-12-05", id = "local_exp_2", stopId = "deleted_stop")
        )

        val json = gateway.encodeUpsertRequest(trip, expenses)
        val stops = json.getJSONArray("stops")
        val firstStop = stops.getJSONObject(0)
        val secondStop = stops.getJSONObject(1)

        assertEquals(existingUuid, firstStop.getString("id"))
        // Android resource IDs and legacy drawable names are never part of the REST payload.
        for (index in 0 until stops.length()) {
            assertFalse(stops.getJSONObject(index).has("imageName"))
            assertFalse(stops.getJSONObject(index).has("image"))
            assertEquals(index, stops.getJSONObject(index).getInt("position"))
        }
        assertEquals("https://cdn.example.com/stops/chua_cau.jpg", firstStop.getString("imageUrl"))
        assertTrue(secondStop.isNull("imageUrl"))

        val generatedStopUuid = secondStop.getString("id")
        assertTrue(TripRemoteGateway.isValidUuid(generatedStopUuid))
        assertEquals("https://cdn.example.com/trips/hoian.png", json.getString("coverImageUrl"))

        val encodedExpenses = json.getJSONArray("expenses")
        assertEquals(expenses.map { it.title }, (0 until encodedExpenses.length()).map {
            assertEquals(it, encodedExpenses.getJSONObject(it).getInt("position"))
            encodedExpenses.getJSONObject(it).getString("title")
        })
        // Non-UUID local expense ID becomes JSONObject.NULL; stopId remaps to generatedStopUuid
        assertTrue(encodedExpenses.getJSONObject(0).isNull("id"))
        assertEquals(generatedStopUuid, encodedExpenses.getJSONObject(0).getString("stopId"))
        // Existing UUID expense ID and existing stop UUID are preserved
        assertEquals("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", encodedExpenses.getJSONObject(1).getString("id"))
        assertEquals(existingUuid, encodedExpenses.getJSONObject(1).getString("stopId"))
        // Missing stop reference is unlinked to NULL
        assertTrue(encodedExpenses.getJSONObject(2).isNull("stopId"))
    }

    @Test
    fun stopSnapshotsRoundTripWithoutCoercingPartialMalformedOrOriginCoordinates() {
        val gateway = TripRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", RecordingTransport { error("Unexpected network call") }),
            createOnlineSession().first
        )
        val json = JSONObject(sampleTripJson())
        val row = json.getJSONArray("stops").getJSONObject(0)
        val id = row.getString("id")
        for ((lat, lon) in listOf(0.0 to -108.5, -16.75 to 0.0, null to null, 0.0 to 0.0,
            null to 108.0, 16.0 to null, 91.0 to 108.0, -16.0 to 181.0, "oops" to 108.0)) {
            row.put("latitude", lat)
            row.put("longitude", lon)
            val trip = requireNotNull(gateway.parseTripResponse(json.toString())).trip
            val stop = trip.stops.single { it.id == id }
            val located = lat is Double && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0 &&
                (lat != 0.0 || lon != 0.0)
            val expected = if (located) lat to lon else null to null
            assertEquals(expected, stop.latitude to stop.longitude)
            val upsert = gateway.encodeUpsertRequest(trip, emptyList()).getJSONArray("stops")
            val sent = (0 until upsert.length()).map(upsert::getJSONObject).single { it.getString("id") == id }
            assertTrue(sent.has("latitude") && sent.has("longitude"))
            if (located) {
                assertEquals(expected, sent.getDouble("latitude") to sent.getDouble("longitude"))
            } else {
                assertTrue(sent.isNull("latitude") && sent.isNull("longitude"))
            }
        }
        // A malformed in-memory stop must be safe to send even if it didn't originate in the parser.
        val trip = requireNotNull(gateway.parseTripResponse(sampleTripJson())).trip
        for ((lat, lon) in listOf(Double.NaN to 1.0, 1.0 to Double.NEGATIVE_INFINITY, 0.0 to 0.0)) {
            val malformed = trip.copy(stops = listOf(trip.stops.first().copy(latitude = lat, longitude = lon)))
            val sent = gateway.encodeUpsertRequest(malformed, emptyList()).getJSONArray("stops").getJSONObject(0)
            assertTrue(sent.isNull("latitude") && sent.isNull("longitude"))
        }
    }

    @Test
    fun fetchAllTripsHydratesSummariesAndSkipsMissingDetails() {
        val (session, _) = createOnlineSession("uid-1")
        val id1 = "11111111-1111-4111-8111-111111111111"
        val id2 = "55555555-5555-4555-8555-555555555555"
        val summariesJson = JSONArray().apply {
            put(JSONObject().apply {
                put("id", id1)
                put("name", "Trip 1")
                put("destinationId", "da_nang")
                put("destinationName", "Đà Nẵng")
                put("startDate", "2026-12-01")
                put("endDate", "2026-12-03")
                put("budget", 5000000L)
                put("people", 2)
            })
            put(JSONObject().apply {
                put("id", id2)
                put("name", "Trip 2 deleted")
                put("destinationId", "hue")
                put("destinationName", "Huế")
                put("startDate", "2026-12-10")
                put("endDate", "2026-12-12")
                put("budget", 2000000L)
                put("people", 1)
            })
        }.toString()

        val transport = RecordingTransport { call ->
            when {
                call.url.endsWith("/api/trips") -> TravelMateApiClient.ApiResponse(200, summariesJson)
                call.url.endsWith("/api/trips/$id1") -> TravelMateApiClient.ApiResponse(200, sampleTripJson(id1))
                call.url.endsWith("/api/trips/$id2") -> TravelMateApiClient.ApiResponse(404, """{"detail":"Not found"}""")
                else -> TravelMateApiClient.ApiResponse(500, "{}")
            }
        }
        val gateway = TripRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", transport),
            session
        )

        val result = gateway.fetchAllTrips("uid-1")
        assertTrue(result is TripRemoteGateway.RemoteResult.Success)
        val bundles = (result as TripRemoteGateway.RemoteResult.Success).value
        assertEquals(1, bundles.size)
        assertEquals(id1, bundles[0].trip.id)
        assertEquals(2, bundles[0].trip.stops.size)
        assertEquals(3, transport.calls.size)
        assertTrue(transport.calls.all { it.token == "token-initial" })
    }

    @Test
    fun retriesOnceWithForcedTokenRefreshOn401AndAbortsOnUidMismatch() {
        val (session, authGateway) = createOnlineSession("uid-1")
        val tripId = "11111111-1111-4111-8111-111111111111"
        var attempt = 0
        val transport = RecordingTransport { call ->
            attempt++
            if (attempt == 1) {
                TravelMateApiClient.ApiResponse(401, """{"detail":"Expired"}""")
            } else {
                TravelMateApiClient.ApiResponse(200, sampleTripJson(tripId))
            }
        }
        val gateway = TripRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", transport),
            session
        )

        val ok = gateway.fetchTripDetail("uid-1", tripId)
        assertTrue(ok is TripRemoteGateway.RemoteResult.Success)
        assertEquals(1, authGateway.forceRefreshCalls)
        assertEquals(listOf("token-initial", "token-refreshed"), transport.calls.map { it.token })

        // Different UID is rejected without hitting transport
        val callsBefore = transport.calls.size
        val wrongUid = gateway.fetchTripDetail("uid-other", tripId)
        assertTrue(wrongUid is TripRemoteGateway.RemoteResult.Error)
        assertTrue((wrongUid as TripRemoteGateway.RemoteResult.Error).isUnauthorized)
        assertEquals(callsBefore, transport.calls.size)
    }

    @Test
    fun nonFirebaseSessionsAndInvalidTokensNeverReachTransport() {
        val (session, auth) = createOnlineSession()
        val transport = RecordingTransport { error("Unauthenticated request must not reach transport") }
        val gateway = TripRemoteGateway(TravelMateApiClient("https://api.travelmate.example", transport), session)
        val tripId = "11111111-1111-4111-8111-111111111111"

        for (identity in listOf(FirebaseSession.Identity.SignedOut, FirebaseSession.Identity.Demo("Minh"))) {
            session.switchTo(identity)
            val result = gateway.fetchTripDetail("uid-1", tripId)
            assertTrue(result is TripRemoteGateway.RemoteResult.Error && result.isUnauthorized)
        }
        session.switchTo(FirebaseSession.Identity.Online("uid-1", "user@example.com", "User"))
        for (token in listOf(null, "", " ")) {
            auth.tokenToReturn = token
            val result = gateway.fetchTripDetail("uid-1", tripId)
            assertTrue(result is TripRemoteGateway.RemoteResult.Error && result.isUnauthorized)
        }
        assertTrue(transport.calls.isEmpty())
        assertEquals(0, auth.forceRefreshCalls)
    }

    @Test
    fun unauthorizedGetRetriesAtMostOnceAndDoesNotReplayWithoutFreshToken() {
        val tripId = "11111111-1111-4111-8111-111111111111"
        for (refreshedToken in listOf(null, "", " ", "token-refreshed")) {
            val (session, auth) = createOnlineSession()
            auth.refreshedTokenToReturn = refreshedToken
            val transport = RecordingTransport { TravelMateApiClient.ApiResponse(401, "{}") }
            val gateway = TripRemoteGateway(TravelMateApiClient("https://api.travelmate.example", transport), session)

            val result = gateway.fetchTripDetail("uid-1", tripId)
            assertTrue(result is TripRemoteGateway.RemoteResult.Error && result.isUnauthorized)
            assertEquals(1, auth.forceRefreshCalls)
            assertEquals(if (refreshedToken.isNullOrBlank()) listOf("token-initial")
                else listOf("token-initial", "token-refreshed"), transport.calls.map { it.token })
        }
    }

    @Test
    fun uidChangeDuringHttpDiscardsResponseWithoutRetry() {
        for (status in listOf(200, 401)) {
            val (session, auth) = createOnlineSession()
            val transport = RecordingTransport {
                auth.user = auth.user!!.copy(uid = "uid-other")
                TravelMateApiClient.ApiResponse(status, sampleTripJson())
            }
            val gateway = TripRemoteGateway(TravelMateApiClient("https://api.travelmate.example", transport), session)

            val result = gateway.fetchTripDetail("uid-1", "11111111-1111-4111-8111-111111111111")
            assertTrue(result is TripRemoteGateway.RemoteResult.Error && result.isUnauthorized)
            assertEquals(1, transport.calls.size)
            assertEquals(0, auth.forceRefreshCalls)
        }
    }

    @Test
    fun uploadImageUsesMultipartEndpointAndValidatesPublicHttpsUrl() {
        val (session, _) = createOnlineSession("uid-1")
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(
                200,
                """{"url":"https://res.cloudinary.com/demo/image/upload/v1/trips/cover.webp","publicId":"trips/cover","width":1200,"height":800,"format":"webp","bytes":12345}"""
            )
        }
        val gateway = TripRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", transport),
            session
        )
        val file = TravelMateApiClient.MultipartFile(
            fieldName = "file",
            fileName = "cover.webp",
            contentType = "image/webp",
            openStream = { ByteArrayInputStream("img-bytes".toByteArray()) }
        )

        val result = gateway.uploadImage("uid-1", "trips", file)
        assertTrue(result is TripRemoteGateway.RemoteResult.Success)
        val uploaded = (result as TripRemoteGateway.RemoteResult.Success).value
        assertEquals("https://res.cloudinary.com/demo/image/upload/v1/trips/cover.webp", uploaded.url)
        assertEquals(1, transport.calls.size)
        assertEquals("POST", transport.calls[0].method)
        assertEquals("https://api.travelmate.example/api/media/images?folder=trips", transport.calls[0].url)
        assertEquals("file", transport.calls[0].multipartFieldName)
        assertEquals("cover.webp", transport.calls[0].multipartFileName)

        // Invalid folder is rejected before network call
        val badFolder = gateway.uploadImage("uid-1", "avatars", file)
        assertTrue(badFolder is TripRemoteGateway.RemoteResult.Error)
        assertEquals(1, transport.calls.size)

        // Non-HTTPS or localhost/private IP URLs returned by server are rejected
        val badUrlGateway = TripRemoteGateway(
            TravelMateApiClient("https://api.travelmate.example", RecordingTransport {
                TravelMateApiClient.ApiResponse(200, """{"url":"http://cdn.example.com/a.jpg"}""")
            }),
            session
        )
        assertTrue(badUrlGateway.uploadImage("uid-1", "stops", file) is TripRemoteGateway.RemoteResult.Error)
    }

    @Test
    fun publicHttpsUrlValidationRejectsUnsafeAndOversizedUrls() {
        assertTrue(TripRemoteGateway.isValidPublicHttpsUrl("https://res.cloudinary.com/demo/image/upload/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("http://res.cloudinary.com/demo/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("https://localhost/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("https://127.0.0.1/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("https://10.0.0.5/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("https://192.168.1.10/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("https://172.16.0.1/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("https://user:pass@cdn.example.com/pic.jpg"))
        assertFalse(TripRemoteGateway.isValidPublicHttpsUrl("https://cdn.example.com/" + "a".repeat(490)))
    }
}
