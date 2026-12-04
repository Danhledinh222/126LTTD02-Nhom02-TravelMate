package com.example.travelmate.data.remote

import com.example.travelmate.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class PlannerGatewayTest {
    private data class RecordedCall(
        val method: String,
        val url: String,
        val idToken: String,
        val body: String?,
        val maxResponseChars: Int?
    )

    private class RecordingTransport(
        private val handler: (RecordedCall) -> TravelMateApiClient.ApiResponse
    ) : TravelMateApiClient.HttpTransport {
        val calls = mutableListOf<RecordedCall>()

        override fun execute(method: String, url: String, idToken: String, body: String?): TravelMateApiClient.ApiResponse {
            val call = RecordedCall(method, url, idToken, body, null)
            calls += call
            return handler(call)
        }

        override fun executeBounded(
            method: String,
            url: String,
            idToken: String,
            body: String?,
            maxResponseChars: Int
        ): TravelMateApiClient.ApiResponse {
            val call = RecordedCall(method, url, idToken, body, maxResponseChars)
            calls += call
            return handler(call).also {
                if (it.body.length > maxResponseChars) {
                    throw TravelMateApiClient.ResponseTooLargeException(it.statusCode)
                }
            }
        }

        override fun executeMultipart(
            method: String,
            url: String,
            idToken: String,
            file: TravelMateApiClient.MultipartFile,
            fields: Map<String, String>
        ): TravelMateApiClient.ApiResponse = throw UnsupportedOperationException()
    }

    @Test
    fun generate_postsAnonymousValidatedPayloadAndMapsVerifiedStops() = runBlocking {
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(200, validPayload().toString())
        }
        val gateway = gateway(transport)

        val draft = gateway.generate(
            regionId = "catalog:da_nang",
            days = 2,
            people = 3,
            budget = 4_500_000L,
            pace = "balanced",
            interests = listOf("beach", "nature", "beach")
        )

        assertEquals(PlannerOrigin.GEMINI, draft.origin)
        assertEquals(emptyList<Int>(), draft.openDays)
        val stops = draft.stops
        assertEquals(2, stops.size)
        assertEquals("catalog:my_khe", stops[0].placeId)
        assertEquals("Bãi biển Mỹ Khê", stops[0].title)
        assertEquals("Bãi biển nổi tiếng ở Đà Nẵng", stops[0].description)
        assertEquals("Biển", stops[0].category)
        assertEquals(0, stops[0].day)
        assertEquals("09:00", stops[0].time)
        assertEquals(16.0592, stops[0].latitude!!, 0.0001)
        assertEquals(108.2484, stops[0].longitude!!, 0.0001)
        assertEquals(R.drawable.bg_place_placeholder, stops[0].image)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/mykhe.jpg", stops[0].imageUrl)

        assertEquals("catalog:ngu_hanh_son", stops[1].placeId)
        assertEquals("Ngũ Hành Sơn", stops[1].title)
        assertEquals("Thiên nhiên", stops[1].category)
        assertEquals(1, stops[1].day)
        assertEquals("14:30", stops[1].time)
        assertNull(stops[1].imageUrl)

        val call = transport.calls.single()
        assertEquals("POST", call.method)
        assertEquals("https://api.travelmate.test/api/planner/generate", call.url)
        assertEquals("", call.idToken)
        assertEquals(1_000_000, call.maxResponseChars)
        val sent = JSONObject(call.body!!)
        // An exact allowlist excludes UID, email, tokens, device identifiers and device coordinates.
        assertEquals(setOf("regionId", "days", "people", "budget", "pace", "interests"), sent.keys().asSequence().toSet())
        assertEquals("da_nang", sent.getString("regionId"))
        assertEquals(2, sent.getInt("days"))
        assertEquals(3, sent.getInt("people"))
        assertEquals(4_500_000L, sent.getLong("budget"))
        assertEquals("balanced", sent.getString("pace"))
        val sentInterests = sent.getJSONArray("interests")
        assertEquals(listOf("beach", "nature"), (0 until sentInterests.length()).map { sentInterests.getString(it) })
    }

    @Test
    fun generate_mapsBothSourcesAndExactOpenDaysForThirtyDayScarceInventory() = runBlocking {
        for ((source, origin) in listOf("gemini" to PlannerOrigin.GEMINI, "catalog" to PlannerOrigin.CATALOG)) {
            val full = generate(validPayload(source))
            assertEquals(origin, full.origin)
            assertEquals(emptyList<Int>(), full.openDays)

            val sparsePayload = validPayload(source).apply {
                getJSONArray("stops").getJSONObject(1).put("day", 29)
                put("openDays", JSONArray((1 until 29).toList()))
            }
            val sparse = generate(sparsePayload, days = 30)
            assertEquals(origin, sparse.origin)
            assertEquals(listOf(0, 29), sparse.stops.map { it.day })
            assertEquals(listOf("catalog:my_khe", "catalog:ngu_hanh_son"), sparse.stops.map { it.placeId })
            assertEquals((1 until 29).toList(), sparse.openDays)
        }
    }

    @Test
    fun generate_acceptsCatalogInventoryAcrossAllThirtyDays() = runBlocking {
        val payload = validPayload("catalog")
        val prototype = payload.getJSONArray("stops").getJSONObject(0)
        payload.put("stops", JSONArray().apply {
            repeat(30) { day ->
                put(JSONObject(prototype.toString()).apply {
                    put("day", day)
                    getJSONObject("place").put("id", "verified_place_$day")
                })
            }
        })

        val draft = generate(payload, days = 30)
        assertEquals(PlannerOrigin.CATALOG, draft.origin)
        assertEquals((0 until 30).toList(), draft.stops.map { it.day })
        assertEquals(30, draft.stops.map { it.placeId }.distinct().size)
        assertEquals(emptyList<Int>(), draft.openDays)
    }

    @Test
    fun generate_rejectsInvalidClientInputsBeforeCallingNetwork() = runBlocking {
        val transport = RecordingTransport { error("Network must not be called") }
        val gateway = gateway(transport)

        suspend fun expectInvalid(block: suspend () -> Unit) {
            try {
                block()
                fail("Expected IOException")
            } catch (_: IOException) {
            }
        }

        expectInvalid { gateway.generate("", 2, 1, 100_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("catalog:", 2, 1, 100_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("a".repeat(101), 2, 1, 100_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 0, 1, 100_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 31, 1, 100_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 2, 0, 100_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 2, 21, 100_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 2, 1, 0L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 2, 1, 1_000_000_000_000L, "balanced", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 2, 1, 100_000L, "turbo", emptyList()) }
        expectInvalid { gateway.generate("da_nang", 2, 1, 100_000L, "balanced", listOf("unknown")) }
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun generate_rejectsInvalidSourceAndMissingIncorrectUnorderedOrDuplicateOpenDays() = runBlocking {
        val valid = validPayload().apply {
            getJSONArray("stops").getJSONObject(1).put("day", 3)
            put("openDays", JSONArray(listOf(1, 2)))
        }
        // Prove the unmodified fixture passes, so metadata failures cannot mask the targeted defect.
        val baseline = generate(valid, days = 4)
        assertEquals(PlannerOrigin.GEMINI, baseline.origin)
        assertEquals(listOf(1, 2), baseline.openDays)
        assertEquals(PlannerOrigin.CATALOG, generate(JSONObject(valid.toString()).put("source", "catalog"), days = 4).origin)

        val mutations: List<Pair<String, (JSONObject) -> Unit>> = listOf(
            "missing source" to { it.remove("source"); Unit },
            "unknown source" to { it.put("source", "unverified"); Unit },
            "wrong source case" to { it.put("source", "GEMINI"); Unit },
            "null source" to { it.put("source", JSONObject.NULL); Unit },
            "non-string source" to { it.put("source", 1); Unit },
            "missing openDays" to { it.remove("openDays"); Unit },
            "null openDays" to { it.put("openDays", JSONObject.NULL); Unit },
            "non-array openDays" to { it.put("openDays", "1,2"); Unit },
            "omitted open day" to { it.put("openDays", JSONArray(listOf(1))); Unit },
            "unreported open days" to { it.put("openDays", JSONArray()); Unit },
            "out-of-order openDays" to { it.put("openDays", JSONArray(listOf(2, 1))); Unit },
            "duplicate openDays" to { it.put("openDays", JSONArray(listOf(1, 1))); Unit },
            "occupied day reported open" to { it.put("openDays", JSONArray(listOf(0, 2))); Unit },
            "out-of-range open day" to { it.put("openDays", JSONArray(listOf(1, 4))); Unit },
            "non-integer open day" to { it.put("openDays", JSONArray(listOf("1", 2))); Unit }
        )
        for (source in listOf("gemini", "catalog")) {
            for ((label, mutate) in mutations) {
                val payload = JSONObject(valid.toString()).put("source", source).apply(mutate)
                assertRejected("$source: $label", payload, days = 4)
            }
        }
    }

    @Test
    fun generate_rejectsMalformedDuplicateNonMonotonicOrOtherRegionResponses() = runBlocking {
        val valid = validPayload()
        assertEquals(2, generate(valid).stops.size)

        val mutations: List<Pair<String, (JSONObject) -> Unit>> = listOf(
            "empty stops" to {
                it.put("stops", JSONArray())
                it.put("openDays", JSONArray(listOf(0, 1)))
                Unit
            },
            "non-object stop" to { it.getJSONArray("stops").put("not a stop"); Unit },
            "out-of-range day" to {
                it.getJSONArray("stops").getJSONObject(1).put("day", 2)
                it.put("openDays", JSONArray(listOf(1)))
                Unit
            },
            "non-integer day" to { it.getJSONArray("stops").getJSONObject(1).put("day", "1"); Unit },
            "invalid time" to { it.getJSONArray("stops").getJSONObject(0).put("time", "25:00"); Unit },
            "other region" to {
                it.getJSONArray("stops").getJSONObject(1).getJSONObject("place").put("regionId", "ha_noi")
                Unit
            },
            "zero coordinates" to {
                it.getJSONArray("stops").getJSONObject(1).getJSONObject("place").apply {
                    put("latitude", 0.0)
                    put("longitude", 0.0)
                }
                Unit
            },
            "non-monotonic slots" to {
                it.getJSONArray("stops").getJSONObject(1).apply {
                    put("day", 0)
                    put("time", "08:00")
                }
                it.put("openDays", JSONArray(listOf(1)))
                Unit
            },
            "duplicate place" to {
                it.getJSONArray("stops").getJSONObject(1).getJSONObject("place").put("id", "my_khe")
                Unit
            }
        )
        for (source in listOf("gemini", "catalog")) {
            assertEquals(2, generate(validPayload(source)).stops.size)
            for ((label, mutate) in mutations) {
                val payload = JSONObject(valid.toString()).put("source", source).apply(mutate)
                // Every malformed stop fixture still has valid origin and matching open-day metadata.
                assertEquals(source, payload.getString("source"))
                assertTrue(payload.has("openDays"))
                assertRejected("$source: $label", payload)
            }
        }
    }

    @Test
    fun generate_enforcesResponseSizeLimitWithoutExposingBody() = runBlocking {
        val marker = "PRIVATE_PROVIDER_DETAIL"
        val body = validPayload().put("providerDetail", marker + "x".repeat(1_000_000)).toString()
        val transport = RecordingTransport { TravelMateApiClient.ApiResponse(200, body) }
        try {
            gateway(transport).generate("da_nang", 2, 2, 1_000_000L, "balanced", emptyList())
            fail("Expected IOException for oversized response")
        } catch (error: IOException) {
            assertEquals("Phản hồi lịch trình từ máy chủ vượt quá giới hạn.", error.message)
            assertFalse(error.message.orEmpty().contains(marker))
        }
        assertEquals(1_000_000, transport.calls.single().maxResponseChars)
    }

    @Test
    fun generate_mapsServerErrorsWithoutEchoingRawBodyAndPropagatesCancellation() = runBlocking {
        for (status in listOf(400, 422, 429, 502, 503, 504)) {
            val secretToken = "INTERNAL_RAW_DETAIL_$status"
            val transport = RecordingTransport {
                TravelMateApiClient.ApiResponse(status, JSONObject().put("detail", secretToken).toString())
            }
            try {
                gateway(transport).generate("da_nang", 2, 2, 1_000_000L, "active", emptyList())
                fail("Expected IOException for $status")
            } catch (error: IOException) {
                assertTrue(error.message.orEmpty().isNotBlank())
                assertFalse(error.message.orEmpty().contains(secretToken))
            }
        }

        val cancellingTransport = RecordingTransport { throw CancellationException("cancelled") }
        try {
            gateway(cancellingTransport).generate("da_nang", 2, 2, 1_000_000L, "active", emptyList())
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
        }
        assertEquals(1, cancellingTransport.calls.size)
    }

    private fun gateway(transport: RecordingTransport) =
        PlannerGateway(TravelMateApiClient("https://api.travelmate.test", transport))

    private suspend fun generate(payload: JSONObject, days: Int = 2): PlannerDraft =
        gateway(RecordingTransport { TravelMateApiClient.ApiResponse(200, payload.toString()) })
            .generate("da_nang", days, 2, 1_000_000L, "relaxed", listOf("beach"))

    private suspend fun assertRejected(label: String, payload: JSONObject, days: Int = 2) {
        try {
            generate(payload, days)
            fail("Expected IOException for $label")
        } catch (error: IOException) {
            assertEquals(label, "Lịch trình trả về từ máy chủ không hợp lệ. Vui lòng thử lại.", error.message)
        }
    }

    private fun validPayload(source: String = "gemini") = JSONObject(
        """
            {
              "source": "$source",
              "openDays": [],
              "stops": [
                {
                  "day": 0,
                  "time": "09:00",
                  "place": {
                    "id": "my_khe",
                    "name": "Bãi biển Mỹ Khê",
                    "description": "Bãi biển nổi tiếng ở Đà Nẵng",
                    "category": "beach",
                    "regionId": "da_nang",
                    "regionName": "Đà Nẵng",
                    "countryCode": "VN",
                    "latitude": 16.0592,
                    "longitude": 108.2484,
                    "sourceUrl": "https://vi.wikipedia.org/wiki/B%C3%A3i_bi%E1%BB%83n_M%E1%BB%B9_Kh%C3%AA",
                    "verifiedOn": "2026-11-29",
                    "imageUrl": "https://upload.wikimedia.org/wikipedia/commons/mykhe.jpg"
                  }
                },
                {
                  "day": 1,
                  "time": "14:30",
                  "place": {
                    "id": "ngu_hanh_son",
                    "name": "Ngũ Hành Sơn",
                    "description": "Quần thể núi đá vôi",
                    "category": "nature",
                    "regionId": "da_nang",
                    "regionName": "Đà Nẵng",
                    "countryCode": "VN",
                    "latitude": 16.0028,
                    "longitude": 108.2633,
                    "sourceUrl": "https://vi.wikipedia.org/wiki/Ng%C5%A9_H%C3%A0nh_S%C6%A1n",
                    "verifiedOn": "2026-11-29"
                  }
                }
              ]
            }
        """.trimIndent()
    )
}
