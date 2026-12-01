package com.example.travelmate.data.remote

import com.example.travelmate.data.remote.TripRemoteGateway.RemoteResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogRemoteGatewayTest {
    private data class RecordedCall(
        val method: String,
        val url: String,
        val idToken: String,
        val body: String?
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
        ): TravelMateApiClient.ApiResponse = throw UnsupportedOperationException()
    }

    @Test
    fun fetchPlaces_parsesCatalogPageAndFiltersInvalidUrls() {
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(
                statusCode = 200,
                body = """
                    {
                      "items": [
                        {
                          "id": "ho_hoan_kiem",
                          "name": "Hồ Hoàn Kiếm",
                          "description": "Biểu tượng lịch sử giữa lòng Hà Nội",
                          "category": "culture",
                          "regionId": "ha_noi",
                          "regionName": "Hà Nội",
                          "countryCode": "VN",
                          "latitude": 21.0287,
                          "longitude": 105.8524,
                          "sourceUrl": "https://vi.wikipedia.org/wiki/H%E1%BB%93_Ho%C3%A0n_Ki%E1%BA%BFm",
                          "verifiedOn": "2026-11-29",
                          "imageUrl": "https://upload.wikimedia.org/wikipedia/commons/example.jpg",
                          "imageSourceUrl": "https://commons.wikimedia.org/wiki/File:Example.jpg",
                          "imageCredit": "Tác giả A",
                          "imageLicense": "CC BY-SA 4.0"
                        },
                        {
                          "id": "invalid_image_place",
                          "name": "Bến Ninh Kiều",
                          "description": "Công viên ven sông Hậu",
                          "category": "nature",
                          "regionId": "can_tho",
                          "regionName": "Cần Thơ",
                          "countryCode": "VN",
                          "latitude": 10.0339,
                          "longitude": 105.7876,
                          "sourceUrl": "https://vi.wikipedia.org/wiki/B%E1%BA%BFn_Ninh_Ki%E1%BB%81u",
                          "verifiedOn": "2026-11-29",
                          "imageUrl": "http://127.0.0.1/local.jpg"
                        }
                      ],
                      "page": 1,
                      "pageSize": 20,
                      "hasMore": false
                    }
                """.trimIndent()
            )
        }
        val apiClient = TravelMateApiClient("https://api.travelmate.test", transport)
        val gateway = CatalogRemoteGateway(apiClient)

        val result = gateway.fetchPlaces(regionId = "ha_noi", query = "hoan kiem", category = "culture", page = 1, pageSize = 10)
        assertTrue(result is RemoteResult.Success)
        val page = (result as RemoteResult.Success).value
        assertEquals(2, page.items.size)
        assertEquals("ho_hoan_kiem", page.items[0].id)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/example.jpg", page.items[0].imageUrl)
        assertEquals("Tác giả A", page.items[0].imageCredit)
        assertNull(page.items[1].imageUrl)
        assertTrue(transport.calls.single().url.contains("/api/places?regionId=ha_noi&q=hoan+kiem&category=culture&page=1&pageSize=10"))
    }

    @Test
    fun fetchPlace_rejectsAResponseForAnotherIdRatherThanSubstitutingIt() {
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(200, """{"id":"another_id","name":"Returned place","latitude":10,"longitude":106}""")
        }
        val result = CatalogRemoteGateway(TravelMateApiClient("https://api.travelmate.test", transport)).fetchPlace("my_khe")
        assertTrue(result is RemoteResult.Error)
        assertTrue(transport.calls.single().url.endsWith("/api/places/my_khe"))
    }

    @Test
    fun fetchNearby_postsCoordinatesWithoutAuthTokenAndParsesDistance() {
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(
                statusCode = 200,
                body = """
                    {
                      "items": [
                        {
                          "id": "cho_noi_cai_rang",
                          "name": "Chợ nổi Cái Răng",
                          "description": "Chợ nổi truyền thống trên sông Cần Thơ",
                          "category": "culture",
                          "regionId": "can_tho",
                          "regionName": "Cần Thơ",
                          "countryCode": "VN",
                          "latitude": 10.0029,
                          "longitude": 105.7445,
                          "sourceUrl": "https://vi.wikipedia.org/wiki/Ch%E1%BB%A3_n%E1%BB%95i_C%C3%A1i_R%C4%83ng",
                          "verifiedOn": "2026-11-29",
                          "distanceKm": 4.25
                        }
                      ],
                      "page": 1,
                      "pageSize": 10,
                      "hasMore": false
                    }
                """.trimIndent()
            )
        }
        val apiClient = TravelMateApiClient("https://api.travelmate.test", transport)
        val gateway = CatalogRemoteGateway(apiClient)

        val result = gateway.fetchNearby(10.034, 105.788, radiusKm = 50.0, category = "culture", page = 1, pageSize = 10)
        assertTrue(result is RemoteResult.Success)
        val page = (result as RemoteResult.Success).value
        assertEquals(1, page.items.size)
        assertEquals(4.25, page.items[0].distanceKm!!, 0.001)

        val call = transport.calls.single()
        assertEquals("POST", call.method)
        assertEquals("", call.idToken)
        val sentJson = JSONObject(call.body!!)
        assertEquals(10.034, sentJson.getDouble("latitude"), 0.0001)
        assertEquals(105.788, sentJson.getDouble("longitude"), 0.0001)
        assertEquals(50.0, sentJson.getDouble("radiusKm"), 0.0001)
        assertEquals("culture", sentJson.getString("category"))
    }

    @Test
    fun fetchRegions_parsesArrayAndRejectsInvalidCoords() {
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(
                statusCode = 200,
                body = """
                    [
                      {"id": "ha_noi", "name": "Hà Nội", "countryCode": "VN"},
                      {"id": "da_nang", "name": "Đà Nẵng", "countryCode": "VN"},
                      {"id": "can_tho", "name": "Cần Thơ", "countryCode": "VN"}
                    ]
                """.trimIndent()
            )
        }
        val apiClient = TravelMateApiClient("https://api.travelmate.test", transport)
        val gateway = CatalogRemoteGateway(apiClient)

        val result = gateway.fetchRegions()
        assertTrue(result is RemoteResult.Success)
        val regions = (result as RemoteResult.Success).value
        assertEquals(3, regions.size)
        assertEquals("Hà Nội", regions[0].name)

        val badCoords = gateway.fetchNearby(95.0, 105.0)
        assertTrue(badCoords is RemoteResult.Error)
    }
}
