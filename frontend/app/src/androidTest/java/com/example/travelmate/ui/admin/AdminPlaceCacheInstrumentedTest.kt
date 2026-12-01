package com.example.travelmate.ui.admin

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.repository.CatalogRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class AdminPlaceCacheInstrumentedTest {
    @Test
    fun invalidationEvictsPublicPlaceDetailsAndForcesRegionsToRefetch() = runBlocking {
        val regionLoads = AtomicInteger()
        val transport = object : TravelMateApiClient.HttpTransport {
            override fun execute(method: String, url: String, idToken: String, body: String?): TravelMateApiClient.ApiResponse {
                val json = when (url) {
                    "https://example.org/api/places/regions" ->
                        """[{"id":"region","name":"Region ${regionLoads.incrementAndGet()}","countryCode":"VN"}]"""
                    "https://example.org/api/places/test-place" ->
                        """{"id":"test-place","name":"Place","latitude":21.02,"longitude":105.85}"""
                    else -> error("Unexpected request")
                }
                return TravelMateApiClient.ApiResponse(200, json)
            }
            override fun executeMultipart(method: String, url: String, idToken: String,
                file: TravelMateApiClient.MultipartFile, fields: Map<String, String>): Nothing = error("Unused")
        }
        val repository = CatalogRepository(InstrumentationRegistry.getInstrumentation().targetContext,
            TravelMateApiClient("https://example.org", transport))
        assertEquals("Region 1", repository.regions().single().name)
        assertEquals("Region 1", repository.regions().single().name)
        repository.place("test-place")
        assertNotNull(repository.cachedPlace("test-place"))

        repository.invalidateCache()

        assertNull(repository.cachedPlace("test-place"))
        assertEquals("Region 2", repository.regions().single().name)
        assertEquals(2, regionLoads.get())
    }
}
