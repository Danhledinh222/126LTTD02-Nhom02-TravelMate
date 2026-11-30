package com.example.travelmate.data.remote.weather

import com.example.travelmate.data.local.seed.WeatherLocations
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.WeatherLocation
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress

class BackendWeatherTransportTest {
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
    fun fetchCurrentAndForecast_sendsCoordinatesWithoutTokenOrLocalMetadata() {
        val transport = RecordingTransport { call ->
            if (call.url.endsWith("/api/weather/current")) {
                TravelMateApiClient.ApiResponse(
                    200,
                    """{"cod":200,"dt":1764410400,"timezone":25200,"main":{"temp":27.5,"feels_like":29.0,"humidity":78},"wind":{"speed":3.0},"weather":[{"id":801,"description":"mây thưa","icon":"02d"}]}"""
                )
            } else {
                TravelMateApiClient.ApiResponse(
                    200,
                    """{"cod":"200","city":{"timezone":25200},"list":[{"dt":1764421200,"main":{"temp":26.0},"pop":0.4,"wind":{"speed":2.0},"weather":[{"id":500,"description":"mưa nhẹ","icon":"10d"}]}]}"""
                )
            }
        }
        val apiClient = TravelMateApiClient("https://api.travelmate.example", transport)
        val weatherTransport = BackendWeatherTransport(apiClient)
        val location = WeatherLocation(
            latitude = 16.0544,
            longitude = 108.2022,
            label = "Đà Nẵng",
            isArea = true,
            scopeNote = "Ghi chú nội bộ"
        )

        val currentRaw = weatherTransport.fetch("weather", location)
        val forecastRaw = weatherTransport.fetch("forecast", location)

        assertNotNull(WeatherParser.current(currentRaw))
        assertNotNull(WeatherParser.forecast(forecastRaw))

        assertEquals(2, transport.calls.size)
        val first = transport.calls[0]
        assertEquals("POST", first.method)
        assertEquals("https://api.travelmate.example/api/weather/current", first.url)
        assertEquals("", first.idToken)

        val firstJson = JSONObject(first.body!!)
        assertEquals(16.0544, firstJson.getDouble("latitude"), 0.0001)
        assertEquals(108.2022, firstJson.getDouble("longitude"), 0.0001)
        assertFalse(firstJson.has("placeId"))
        assertFalse(firstJson.has("label"))
        assertFalse(firstJson.has("isArea"))
        assertFalse(firstJson.has("scopeNote"))

        val second = transport.calls[1]
        assertEquals("POST", second.method)
        assertEquals("https://api.travelmate.example/api/weather/forecast", second.url)
        assertEquals("", second.idToken)
    }

    @Test
    fun fetchWithPlaceId_sendsOnlyPlaceIdWithoutCoordinates() {
        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(
                200,
                """{"cod":200,"dt":1764410400,"timezone":25200,"main":{"temp":28.0},"wind":{"speed":2.5},"weather":[{"id":800,"description":"trời quang","icon":"01d"}]}"""
            )
        }
        val apiClient = TravelMateApiClient("https://api.travelmate.example", transport)
        val weatherTransport = BackendWeatherTransport(apiClient)

        weatherTransport.fetch(
            "weather",
            WeatherLocation(
                latitude = 16.0592,
                longitude = 108.2484,
                label = "Mỹ Khê",
                placeId = "  dn_my_khe  "
            )
        )

        val sentJson = JSONObject(transport.calls.single().body!!)
        assertEquals("dn_my_khe", sentJson.getString("placeId"))
        assertFalse(sentJson.has("latitude"))
        assertFalse(sentJson.has("longitude"))
    }

    @Test
    fun forCatalogPlace_preservesPlaceIdSoWeatherProxyUsesCatalogIdLookup() {
        val place = CatalogPlace(
            id = "hn_hoan_kiem",
            name = "Hồ Hoàn Kiếm",
            description = "Trung tâm Hà Nội",
            category = "culture",
            regionId = "ha_noi",
            regionName = "Hà Nội",
            countryCode = "VN",
            latitude = 21.0288,
            longitude = 105.8525,
            sourceUrl = "https://example.org",
            verifiedOn = "2026-11-29"
        )
        val location = WeatherLocations.forCatalogPlace(place)!!
        assertEquals("hn_hoan_kiem", location.placeId)

        val transport = RecordingTransport {
            TravelMateApiClient.ApiResponse(
                200,
                """{"cod":200,"dt":1764410400,"timezone":25200,"main":{"temp":22.0},"wind":{"speed":2.0},"weather":[{"id":800,"description":"quang","icon":"01d"}]}"""
            )
        }
        BackendWeatherTransport(TravelMateApiClient("https://api.travelmate.example", transport))
            .fetch("weather", location)

        val sentJson = JSONObject(transport.calls.single().body!!)
        assertEquals("hn_hoan_kiem", sentJson.getString("placeId"))
        assertFalse(sentJson.has("latitude"))
        assertFalse(sentJson.has("longitude"))
    }

    @Test
    fun fetchErrorsAndOversizedPayloads_throwSanitizedWeatherFetchException() {
        val oversizedBody = "a".repeat(BackendWeatherTransport.MAX_WEATHER_RESPONSE_CHARS + 1)
        val hugeClient = TravelMateApiClient(
            "https://api.travelmate.example",
            RecordingTransport { TravelMateApiClient.ApiResponse(200, oversizedBody) }
        )
        val hugeTransport = BackendWeatherTransport(hugeClient)
        val loc = WeatherLocation(16.0544, 108.2022, "Đà Nẵng")
        val hugeEx = assertThrows(WeatherFetchException::class.java) {
            hugeTransport.fetch("weather", loc)
        }
        assertFalse(hugeEx.message.orEmpty().contains("api.travelmate.example"))

        val ioClient = TravelMateApiClient(
            "https://api.travelmate.example",
            RecordingTransport { throw IOException("https://secret-internal-host/appid=123") }
        )
        val ioEx = assertThrows(WeatherFetchException::class.java) {
            BackendWeatherTransport(ioClient).fetch("weather", loc)
        }
        assertFalse(ioEx.message.orEmpty().contains("secret-internal-host"))
        assertFalse(ioEx.message.orEmpty().contains("appid"))

        for (status in listOf(400, 404, 429, 502, 503, 504)) {
            val errClient = TravelMateApiClient(
                "https://api.travelmate.example",
                RecordingTransport { TravelMateApiClient.ApiResponse(status, """{"detail":"internal"}""") }
            )
            val ex = assertThrows(WeatherFetchException::class.java) {
                BackendWeatherTransport(errClient).fetch("weather", loc)
            }
            assertFalse(ex.message.isNullOrBlank())
            assertFalse(ex.message.orEmpty().contains("internal"))
        }
    }

    @Test
    fun realHttpTransport_postsWithoutAuthorizationHeaderAndEnforcesBound() {
        var authHeader: String? = "present"
        var receivedMethod: String? = null
        var receivedBody: String? = null
        var sendOversized = false

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/weather/current") { exchange ->
            authHeader = exchange.requestHeaders.getFirst("Authorization")
            receivedMethod = exchange.requestMethod
            receivedBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val payload = if (sendOversized) {
                "x".repeat(BackendWeatherTransport.MAX_WEATHER_RESPONSE_CHARS + 32)
            } else {
                """{"cod":200,"dt":1764410400,"timezone":25200,"main":{"temp":29.0},"wind":{"speed":1.5},"weather":[{"id":800,"description":"quang","icon":"01d"}]}"""
            }
            val bytes = payload.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = TravelMateApiClient("http://127.0.0.1:${server.address.port}")
            val transport = BackendWeatherTransport(client)
            val loc = WeatherLocation(21.0285, 105.8542, "Hà Nội")

            val raw = transport.fetch("weather", loc)
            assertEquals("POST", receivedMethod)
            assertNull(authHeader)
            val sent = JSONObject(receivedBody!!)
            assertEquals(21.0285, sent.getDouble("latitude"), 0.0001)
            assertEquals(105.8542, sent.getDouble("longitude"), 0.0001)
            assertEquals(29.0, WeatherParser.current(raw)!!.temp!!, 0.01)

            sendOversized = true
            assertThrows(WeatherFetchException::class.java) {
                transport.fetch("weather", loc)
            }
        } finally {
            server.stop(0)
        }
    }
}
