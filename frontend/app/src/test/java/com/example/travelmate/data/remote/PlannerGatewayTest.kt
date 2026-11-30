package com.example.travelmate.data.remote

import com.example.travelmate.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
            return handler(call)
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
            TravelMateApiClient.ApiResponse(
                statusCode = 200,
                body = """
                    {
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
        val gateway = PlannerGateway(TravelMateApiClient("https://api.travelmate.test", transport))

        val stops = gateway.generate(
            regionId = "catalog:da_nang",
            days = 2,
            people = 3,
            budget = 4_500_000L,
            pace = "balanced",
            interests = listOf("beach", "nature", "beach")
        )

        assertEquals(2, stops.size)
        assertEquals("catalog:my_khe", stops[0].placeId)
        assertEquals("Bãi biển Mỹ Khê", stops[0].title)
        assertEquals("Biển", stops[0].category)
        assertEquals(0, stops[0].day)
        assertEquals("09:00", stops[0].time)
        assertEquals(16.0592, stops[0].latitude!!, 0.0001)
        assertEquals(108.2484, stops[0].longitude!!, 0.0001)
        assertEquals(R.drawable.bg_place_placeholder, stops[0].image)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/mykhe.jpg", stops[0].imageUrl)

        assertEquals("catalog:ngu_hanh_son", stops[1].placeId)
        assertEquals(1, stops[1].day)
        assertEquals("14:30", stops[1].time)

        val call = transport.calls.single()
        assertEquals("POST", call.method)
        assertEquals("https://api.travelmate.test/api/planner/generate", call.url)
        assertEquals("", call.idToken)
        assertEquals(1_000_000, call.maxResponseChars)
        val sent = JSONObject(call.body!!)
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
    fun generate_rejectsInvalidClientInputsBeforeCallingNetwork() = runBlocking {
        val transport = RecordingTransport { error("Network must not be called") }
        val gateway = PlannerGateway(TravelMateApiClient("https://api.travelmate.test", transport))

        suspend fun expectInvalid(block: suspend () -> Unit) {
            try {
                block()
                fail("Expected IOException")
            } catch (_: IOException) {
            }
        }

        expectInvalid { gateway.generate("", 2, 1, 100_000L, "balanced", emptyList()) }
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
    fun generate_rejectsMalformedDuplicateNonMonotonicOrOtherRegionResponses() = runBlocking {
        val payloads = listOf(
            """{"stops":[]}""",
            """{"stops":[{"day":2,"time":"09:00","place":{"id":"a","name":"A","description":"D","category":"beach","regionId":"da_nang","regionName":"Đà Nẵng","countryCode":"VN","latitude":16.0,"longitude":108.0,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}}]}""",
            """{"stops":[{"day":0,"time":"25:00","place":{"id":"a","name":"A","description":"D","category":"beach","regionId":"da_nang","regionName":"Đà Nẵng","countryCode":"VN","latitude":16.0,"longitude":108.0,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}}]}""",
            """{"stops":[{"day":0,"time":"09:00","place":{"id":"a","name":"A","description":"D","category":"beach","regionId":"ha_noi","regionName":"Hà Nội","countryCode":"VN","latitude":21.0,"longitude":105.0,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}}]}""",
            """{"stops":[{"day":0,"time":"09:00","place":{"id":"a","name":"A","description":"D","category":"beach","regionId":"da_nang","regionName":"Đà Nẵng","countryCode":"VN","latitude":0.0,"longitude":0.0,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}}]}""",
            """{"stops":[
                {"day":0,"time":"14:00","place":{"id":"a","name":"A","description":"D","category":"beach","regionId":"da_nang","regionName":"Đà Nẵng","countryCode":"VN","latitude":16.0,"longitude":108.0,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}},
                {"day":0,"time":"09:00","place":{"id":"b","name":"B","description":"D","category":"beach","regionId":"da_nang","regionName":"Đà Nẵng","countryCode":"VN","latitude":16.1,"longitude":108.1,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}}
            ]}""",
            """{"stops":[
                {"day":0,"time":"09:00","place":{"id":"a","name":"A","description":"D","category":"beach","regionId":"da_nang","regionName":"Đà Nẵng","countryCode":"VN","latitude":16.0,"longitude":108.0,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}},
                {"day":0,"time":"14:00","place":{"id":"a","name":"A","description":"D","category":"beach","regionId":"da_nang","regionName":"Đà Nẵng","countryCode":"VN","latitude":16.0,"longitude":108.0,"sourceUrl":"https://ex.org","verifiedOn":"2026-11-29"}}
            ]}"""
        )
        for (payload in payloads) {
            val transport = RecordingTransport { TravelMateApiClient.ApiResponse(200, payload) }
            val gateway = PlannerGateway(TravelMateApiClient("https://api.travelmate.test", transport))
            try {
                gateway.generate("da_nang", 2, 2, 1_000_000L, "relaxed", listOf("beach"))
                fail("Expected IOException for $payload")
            } catch (_: IOException) {
            }
        }
    }

    @Test
    fun generate_mapsServerErrorsWithoutEchoingRawBodyAndPropagatesCancellation() = runBlocking {
        for (status in listOf(400, 422, 429, 502, 503, 504)) {
            val secretToken = "INTERNAL_RAW_DETAIL_$status"
            val transport = RecordingTransport { TravelMateApiClient.ApiResponse(status, secretToken) }
            val gateway = PlannerGateway(TravelMateApiClient("https://api.travelmate.test", transport))
            try {
                gateway.generate("da_nang", 2, 2, 1_000_000L, "active", emptyList())
                fail("Expected IOException for $status")
            } catch (e: IOException) {
                assertTrue(!e.message.orEmpty().contains(secretToken))
            }
        }

        val cancellingTransport = RecordingTransport { throw CancellationException("cancelled") }
        val cancellingGateway = PlannerGateway(TravelMateApiClient("https://api.travelmate.test", cancellingTransport))
        try {
            cancellingGateway.generate("da_nang", 2, 2, 1_000_000L, "active", emptyList())
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
        }
    }
}
