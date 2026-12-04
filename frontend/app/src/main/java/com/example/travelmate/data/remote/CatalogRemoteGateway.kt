package com.example.travelmate.data.remote

import com.example.travelmate.data.remote.TripRemoteGateway.RemoteResult
import com.example.travelmate.domain.model.CatalogPage
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.CatalogRegion
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Cổng kết nối REST tới danh mục địa điểm thật trên TravelMate API (/api/places).
 */
class CatalogRemoteGateway internal constructor(
    private val apiClient: TravelMateApiClient
) {
    fun fetchRegions(): RemoteResult<List<CatalogRegion>> = runNetworkCall {
        val response = apiClient.request(
            method = "GET",
            path = PATH_REGIONS,
            idToken = ""
        )
        if (response.statusCode !in 200..299) {
            return@runNetworkCall mapError(response)
        }
        val regions = parseRegions(response.body)
            ?: return@runNetworkCall RemoteResult.Error("Dữ liệu khu vực từ máy chủ không hợp lệ.", response.statusCode)
        RemoteResult.Success(regions)
    }

    fun fetchPlaces(
        regionId: String? = null,
        query: String? = null,
        category: String? = null,
        page: Int = 1,
        pageSize: Int = 20,
        minStars: Int? = null,
        sort: String? = null,
        homeFeaturedOnly: Boolean = false
    ): RemoteResult<CatalogPage> = runNetworkCall {
        val params = buildList {
            if (homeFeaturedOnly) add("homeFeaturedOnly=true")
            regionId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("regionId=${encode(it)}") }
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { add("q=${encode(it)}") }
            category?.trim()?.takeIf { it.isNotEmpty() }?.let { add("category=${encode(it)}") }
            minStars?.let { add("minStars=$it") }
            sort?.let { add("sort=${encode(it)}") }
            add("page=${page.coerceAtLeast(1)}")
            add("pageSize=${pageSize.coerceIn(1, 100)}")
        }.joinToString("&")
        val path = if (params.isEmpty()) PATH_PLACES else "$PATH_PLACES?$params"
        val response = apiClient.request(
            method = "GET",
            path = path,
            idToken = ""
        )
        if (response.statusCode !in 200..299) {
            return@runNetworkCall mapError(response)
        }
        val parsed = parsePage(response.body)
            ?: return@runNetworkCall RemoteResult.Error("Dữ liệu địa điểm từ máy chủ không hợp lệ.", response.statusCode)
        RemoteResult.Success(parsed)
    }

    fun fetchRelated(id: String): RemoteResult<CatalogPage> = runNetworkCall {
        val response = apiClient.request("GET", "$PATH_PLACES/${encode(id)}/related", "")
        if (response.statusCode !in 200..299) return@runNetworkCall mapError(response)
        val page = parsePage(response.body)
            ?: return@runNetworkCall RemoteResult.Error("Dữ liệu gợi ý từ máy chủ không hợp lệ.")
        RemoteResult.Success(page)
    }

    fun fetchPlace(id: String): RemoteResult<CatalogPlace> {
        val trimmedId = id.trim()
        if (trimmedId.isEmpty()) {
            return RemoteResult.Error("Thiếu mã địa điểm.", isNotFound = true)
        }
        return runNetworkCall {
            val response = apiClient.request(
                method = "GET",
                path = "$PATH_PLACES/${encode(trimmedId)}",
                idToken = ""
            )
            if (response.statusCode !in 200..299) {
                return@runNetworkCall mapError(response)
            }
            val parsed = parsePlace(JSONObject(response.body))?.takeIf { it.id == trimmedId }
                ?: return@runNetworkCall RemoteResult.Error("Thông tin địa điểm từ máy chủ không hợp lệ.", response.statusCode)
            RemoteResult.Success(parsed)
        }
    }

    fun fetchNearby(
        latitude: Double,
        longitude: Double,
        radiusKm: Double? = null,
        category: String? = null,
        page: Int = 1,
        pageSize: Int = 20
    ): RemoteResult<CatalogPage> {
        if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
            !longitude.isFinite() || longitude !in -180.0..180.0
        ) {
            return RemoteResult.Error("Tọa độ vị trí không hợp lệ.")
        }
        return runNetworkCall {
            val payload = JSONObject().apply {
                put("latitude", latitude)
                put("longitude", longitude)
                radiusKm?.takeIf { it.isFinite() && it > 0.0 }?.let { put("radiusKm", it) }
                category?.trim()?.takeIf { it.isNotEmpty() }?.let { put("category", it) }
                put("page", page.coerceAtLeast(1))
                put("pageSize", pageSize.coerceIn(1, 100))
            }
            val response = apiClient.request(
                method = "POST",
                path = PATH_NEARBY,
                idToken = "",
                body = payload
            )
            if (response.statusCode !in 200..299) {
                return@runNetworkCall mapError(response)
            }
            val parsed = parsePage(response.body)
                ?: return@runNetworkCall RemoteResult.Error("Dữ liệu gợi ý lân cận từ máy chủ không hợp lệ.", response.statusCode)
            RemoteResult.Success(parsed)
        }
    }

    private fun parseRegions(rawBody: String): List<CatalogRegion>? = runCatching {
        val trimmed = rawBody.trim()
        val array = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val root = JSONObject(trimmed)
            root.optJSONArray("items") ?: root.optJSONArray("regions") ?: return null
        }
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                val countryCode = obj.optString("countryCode", "").trim()
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    add(CatalogRegion(id = id, name = name, countryCode = countryCode))
                }
            }
        }
    }.getOrNull()

    private fun parsePage(rawBody: String): CatalogPage? = runCatching {
        val root = JSONObject(rawBody)
        val itemsArray = root.optJSONArray("items") ?: return null
        val items = buildList {
            for (i in 0 until itemsArray.length()) {
                val obj = itemsArray.optJSONObject(i) ?: continue
                parsePlace(obj)?.let(::add)
            }
        }
        val page = root.optInt("page", 1).coerceAtLeast(1)
        val pageSize = root.optInt("pageSize", items.size).coerceAtLeast(1)
        val hasMore = root.optBoolean("hasMore", false)
        CatalogPage(items = items, page = page, pageSize = pageSize, hasMore = hasMore)
    }.getOrNull()

    internal fun parsePlace(obj: JSONObject): CatalogPlace? = runCatching {
        val id = obj.optString("id", "").trim()
        val name = obj.optString("name", "").trim()
        val description = obj.optString("description", "").trim()
        val category = obj.optString("category", "").trim()
        val regionId = obj.optString("regionId", "").trim()
        val regionName = obj.optString("regionName", "").trim()
        val countryCode = obj.optString("countryCode", "").trim()
        if (id.isEmpty() || name.isEmpty() || !obj.has("latitude") || !obj.has("longitude")) {
            return null
        }
        val lat = obj.optDouble("latitude", Double.NaN)
        val lng = obj.optDouble("longitude", Double.NaN)
        if (!lat.isFinite() || lat !in -90.0..90.0 || !lng.isFinite() || lng !in -180.0..180.0) {
            return null
        }
        val sourceUrl = optSafeString(obj, "sourceUrl").orEmpty()
        val verifiedOn = optSafeString(obj, "verifiedOn").orEmpty()
        val imageUrl = optSafeString(obj, "imageUrl")
            ?.takeIf { TripRemoteGateway.isValidPublicHttpsUrl(it) }
        val imageSourceUrl = optSafeString(obj, "imageSourceUrl")
            ?.takeIf { TripRemoteGateway.isValidPublicHttpsUrl(it) }
        val imageCredit = optSafeString(obj, "imageCredit")
        val imageLicense = optSafeString(obj, "imageLicense")
        val distanceKm = if (obj.has("distanceKm") && !obj.isNull("distanceKm")) {
            obj.optDouble("distanceKm", Double.NaN).takeIf { it.isFinite() && it >= 0.0 }
        } else {
            null
        }
        CatalogPlace(
            id = id,
            name = name,
            description = description,
            category = category,
            categoryName = (obj.opt("categoryName") as? String)?.trim()?.takeIf { it.length in 1..80 && it.none(Char::isISOControl) },
            regionId = regionId,
            regionName = regionName,
            countryCode = countryCode,
            latitude = lat,
            longitude = lng,
            sourceUrl = sourceUrl,
            verifiedOn = verifiedOn,
            imageUrl = imageUrl,
            imageSourceUrl = imageSourceUrl,
            imageCredit = imageCredit,
            imageLicense = imageLicense,
            distanceKm = distanceKm,
            referenceBudget = obj.optJSONObject("referenceBudget")?.let(ReferenceBudgetJson::parse),
            suggestedVisitTime = PlaceVisitText.TIME.read(obj),
            suggestedDuration = PlaceVisitText.DURATION.read(obj)
        )
    }.getOrNull()

    private fun optSafeString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key, "").trim().takeIf { it.isNotEmpty() }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    private inline fun <T> runNetworkCall(crossinline block: () -> RemoteResult<T>): RemoteResult<T> = try {
        block()
    } catch (_: IOException) {
        RemoteResult.Error("Không thể kết nối máy chủ TravelMate. Vui lòng kiểm tra mạng.")
    } catch (e: IllegalStateException) {
        RemoteResult.Error(e.message ?: "Chưa cấu hình địa chỉ máy chủ TravelMate.")
    } catch (e: IllegalArgumentException) {
        RemoteResult.Error(e.message ?: "Yêu cầu danh mục tới máy chủ không hợp lệ.")
    } catch (_: Exception) {
        RemoteResult.Error("Đã xảy ra lỗi khi tải danh mục địa điểm từ máy chủ.")
    }

    private fun mapError(response: TravelMateApiClient.ApiResponse): RemoteResult.Error {
        val msg = extractProblemMessage(response.body)
        return RemoteResult.Error(
            message = msg ?: "Không thể tải dữ liệu từ máy chủ (mã lỗi ${response.statusCode}).",
            statusCode = response.statusCode,
            isUnauthorized = response.statusCode == 401 || response.statusCode == 403,
            isNotFound = response.statusCode == 404
        )
    }

    private fun extractProblemMessage(rawBody: String): String? = runCatching {
        if (rawBody.isBlank()) return null
        val json = JSONObject(rawBody)
        val detail = if (json.isNull("detail")) "" else json.optString("detail", "").trim()
        val title = if (json.isNull("title")) "" else json.optString("title", "").trim()
        val message = if (json.isNull("message")) "" else json.optString("message", "").trim()
        detail.ifEmpty { title }.ifEmpty { message }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    companion object {
        const val PATH_PLACES = "/api/places"
        const val PATH_REGIONS = "/api/places/regions"
        const val PATH_NEARBY = "/api/places/nearby"
    }
}
