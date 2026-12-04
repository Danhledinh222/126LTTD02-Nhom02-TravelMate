package com.example.travelmate.data.remote

import com.example.travelmate.domain.model.CatalogPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

internal data class ExploreEditorialFeed(
    val collection: ExploreEditorialCollection? = null,
    val trending: List<CatalogPlace> = emptyList(),
    val experiences: List<ExploreEditorialExperience> = emptyList()
)

internal data class ExploreEditorialCollection(
    val title: String,
    val description: String,
    val imageUrl: String,
    val places: List<CatalogPlace>
)

internal data class ExploreEditorialExperience(val title: String, val place: CatalogPlace)

internal data class ExploreMoodItinerary(
    val title: String,
    val description: String,
    val experiences: List<ExploreEditorialExperience>
)

/** Public editorial feed; every action is backed by a verified catalog place. */
internal class ExploreEditorialRemoteGateway(private val apiClient: TravelMateApiClient) {
    private val catalog = CatalogRemoteGateway(apiClient)

    suspend fun fetch(regionId: String? = null, category: String? = null): ExploreEditorialFeed {
        val query = listOf("regionId" to regionId, "category" to category).mapNotNull { (key, value) ->
            value?.trim()?.takeIf(String::isNotEmpty)?.let { "$key=${URLEncoder.encode(it, Charsets.UTF_8.name())}" }
        }.joinToString("&")
        return request(if (query.isEmpty()) PATH else "$PATH?$query", ::parse)
    }

    suspend fun fetchMood(mood: String): ExploreMoodItinerary = request("$PATH/moods/${URLEncoder.encode(mood, "UTF-8")}") { root ->
        if (root.text("mood") != mood) throw IOException("Lịch trình không khớp với tâm trạng đã chọn.")
        ExploreMoodItinerary(
            root.text("title") ?: throw JSONException("Missing title"),
            root.text("description") ?: throw JSONException("Missing description"),
            parseExperiences(root)
        )
    }

    private suspend fun <T> request(path: String, parse: (JSONObject) -> T): T = withContext(Dispatchers.IO) {
        try {
            val response = apiClient.request("GET", path, idToken = "", maxResponseChars = 64 * 1024)
            if (response.statusCode !in 200..299) throw IOException("Không thể tải gợi ý khám phá.")
            parse(JSONObject(response.body))
        } catch (error: JSONException) {
            throw IOException("Dữ liệu gợi ý khám phá không hợp lệ.", error)
        } catch (error: IllegalStateException) {
            throw IOException("Không thể kết nối tới danh mục TravelMate.", error)
        } catch (error: IllegalArgumentException) {
            throw IOException("Yêu cầu gợi ý khám phá không hợp lệ.", error)
        }
    }

    private fun parse(root: JSONObject): ExploreEditorialFeed = ExploreEditorialFeed(
        collection = root.optJSONObject("collection")?.let(::parseCollection),
        trending = root.getJSONArray("trending").parseItems(::parsePlace).distinctBy(CatalogPlace::id),
        experiences = parseExperiences(root)
    )

    private fun parseExperiences(root: JSONObject) = root.getJSONArray("experiences").parseItems { entry ->
        val place = entry.optJSONObject("place")?.let(::parsePlace) ?: return@parseItems null
        val title = entry.text("title") ?: return@parseItems null
        ExploreEditorialExperience(title, place)
    }.distinctBy { it.place.id }

    private fun parseCollection(entry: JSONObject): ExploreEditorialCollection? {
        val title = entry.text("title") ?: return null
        val description = entry.text("description") ?: return null
        val places = entry.optJSONArray("places")?.parseItems(::parsePlace)?.distinctBy(CatalogPlace::id).orEmpty()
        val image = entry.text("imageUrl")?.takeIf { url -> places.any { it.imageUrl == url } } ?: return null
        return ExploreEditorialCollection(title, description, image, places)
    }

    private fun parsePlace(entry: JSONObject): CatalogPlace? = catalog.parsePlace(entry)?.takeIf {
        entry.text("id") == it.id && entry.text("name") == it.name && PLACE_ID.matches(it.id) &&
            it.verifiedOn.isNotBlank() && TripRemoteGateway.isValidPublicHttpsUrl(it.sourceUrl)
    }

    private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.trim()?.takeIf(String::isNotEmpty)

    private fun <T> JSONArray.parseItems(parseItem: (JSONObject) -> T?): List<T> = buildList {
        for (index in 0 until length()) optJSONObject(index)?.let(parseItem)?.let(::add)
    }

    private companion object {
        const val PATH = "/api/explore/editorial"
        val PLACE_ID = Regex("[A-Za-z0-9_-]{1,120}")
    }
}
