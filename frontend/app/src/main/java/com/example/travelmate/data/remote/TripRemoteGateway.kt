package com.example.travelmate.data.remote

import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.data.mapper.putStopCoordinates
import com.example.travelmate.data.mapper.readStopCoordinates
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.Locale
import java.util.UUID

/**
 * Cổng kết nối REST & multipart cho Trips và Media ảnh chuyến đi/điểm dừng.
 * Luôn xác thực bằng Firebase ID token thông qua [FirebaseSession] và [TravelMateApiClient].
 */
class TripRemoteGateway internal constructor(
    private val apiClient: TravelMateApiClient,
    private val firebaseSession: FirebaseSession,
    private val resolveDrawableRes: (String) -> Int = { 0 },
    private val resolveDrawableName: (Int) -> String? = { null }
) {
    sealed interface RemoteResult<out T> {
        data class Success<T>(val value: T) : RemoteResult<T>
        data class Error(
            val message: String,
            val statusCode: Int? = null,
            val isUnauthorized: Boolean = false,
            val isNotFound: Boolean = false
        ) : RemoteResult<Nothing>
    }

    data class ServerTripBundle(
        val trip: ManualTrip,
        val expenses: List<ExpenseItem>,
        val updatedAt: String? = null
    )

    data class TripSummaryDto(
        val id: String,
        val name: String,
        val destinationId: String,
        val destinationName: String,
        val startDate: String,
        val endDate: String,
        val endedOn: String?,
        val coverImageUrl: String?,
        val budget: Long,
        val people: Int,
        val updatedAt: String?
    )

    data class MediaUploadResult(
        val url: String,
        val publicId: String,
        val width: Int,
        val height: Int,
        val format: String,
        val bytes: Long
    )

    fun fetchAllTrips(expectedUid: String): RemoteResult<List<ServerTripBundle>> {
        val summaryResult = executeAuthenticated(expectedUid) { token ->
            val response = apiClient.request("GET", PATH_TRIPS, token)
            if (response.statusCode in 200..299) {
                val summaries = parseSummaries(response.body)
                    ?: return@executeAuthenticated RemoteResult.Error(
                        "Dữ liệu danh sách chuyến đi từ máy chủ không hợp lệ.",
                        response.statusCode
                    )
                RemoteResult.Success(summaries)
            } else {
                mapErrorResponse(response)
            }
        }
        val summaries = when (summaryResult) {
            is RemoteResult.Success -> summaryResult.value
            is RemoteResult.Error -> return summaryResult
        }
        if (summaries.isEmpty()) {
            return if (firebaseSession.currentUid() == expectedUid) {
                RemoteResult.Success(emptyList())
            } else {
                sessionChangedError()
            }
        }
        val hydrated = ArrayList<ServerTripBundle>(summaries.size)
        for (summary in summaries) {
            if (firebaseSession.currentUid() != expectedUid) {
                return sessionChangedError()
            }
            when (val detail = fetchTripDetail(expectedUid, summary.id)) {
                is RemoteResult.Success -> hydrated.add(detail.value)
                is RemoteResult.Error -> {
                    if (detail.isNotFound) continue
                    return detail
                }
            }
        }
        return if (firebaseSession.currentUid() == expectedUid) {
            RemoteResult.Success(hydrated)
        } else {
            sessionChangedError()
        }
    }

    fun fetchTripDetail(expectedUid: String, tripId: String): RemoteResult<ServerTripBundle> {
        val trimmedId = tripId.trim()
        if (!UUID_REGEX.matches(trimmedId)) {
            return RemoteResult.Error("Mã chuyến đi không hợp lệ trên máy chủ.", statusCode = 404, isNotFound = true)
        }
        return executeAuthenticated(expectedUid) { token ->
            val response = apiClient.request("GET", "$PATH_TRIPS/$trimmedId", token)
            if (response.statusCode in 200..299) {
                val bundle = parseTripResponse(response.body)
                    ?: return@executeAuthenticated RemoteResult.Error(
                        "Dữ liệu chi tiết chuyến đi từ máy chủ không hợp lệ.",
                        response.statusCode
                    )
                RemoteResult.Success(bundle)
            } else {
                mapErrorResponse(response)
            }
        }
    }

    fun createTrip(
        expectedUid: String,
        trip: ManualTrip,
        expenses: List<ExpenseItem> = emptyList()
    ): RemoteResult<ServerTripBundle> {
        val payload = encodeUpsertRequest(trip, expenses)
        return executeAuthenticated(expectedUid) { token ->
            val response = apiClient.request("POST", PATH_TRIPS, token, payload)
            if (response.statusCode in 200..299) {
                val bundle = parseTripResponse(response.body)
                    ?: return@executeAuthenticated RemoteResult.Error(
                        "Phản hồi tạo chuyến đi từ máy chủ không hợp lệ.",
                        response.statusCode
                    )
                RemoteResult.Success(bundle)
            } else {
                mapErrorResponse(response)
            }
        }
    }

    fun updateTrip(
        expectedUid: String,
        tripId: String,
        trip: ManualTrip,
        expenses: List<ExpenseItem>
    ): RemoteResult<ServerTripBundle> {
        val trimmedId = tripId.trim()
        if (!UUID_REGEX.matches(trimmedId)) {
            return RemoteResult.Error("Mã chuyến đi không hợp lệ để cập nhật trên máy chủ.", statusCode = 400)
        }
        val payload = encodeUpsertRequest(trip, expenses)
        return executeAuthenticated(expectedUid) { token ->
            val response = apiClient.request("PUT", "$PATH_TRIPS/$trimmedId", token, payload)
            if (response.statusCode in 200..299) {
                val bundle = parseTripResponse(response.body)
                    ?: return@executeAuthenticated RemoteResult.Error(
                        "Phản hồi cập nhật chuyến đi từ máy chủ không hợp lệ.",
                        response.statusCode
                    )
                RemoteResult.Success(bundle)
            } else {
                mapErrorResponse(response)
            }
        }
    }

    fun deleteTrip(expectedUid: String, tripId: String): RemoteResult<Unit> {
        val trimmedId = tripId.trim()
        if (!UUID_REGEX.matches(trimmedId)) {
            return RemoteResult.Error("Mã chuyến đi không hợp lệ.", statusCode = 404, isNotFound = true)
        }
        return executeAuthenticated(expectedUid) { token ->
            val response = apiClient.request("DELETE", "$PATH_TRIPS/$trimmedId", token)
            if (response.statusCode in 200..299) {
                RemoteResult.Success(Unit)
            } else {
                mapErrorResponse(response)
            }
        }
    }

    fun uploadImage(
        expectedUid: String,
        folder: String,
        file: TravelMateApiClient.MultipartFile
    ): RemoteResult<MediaUploadResult> {
        val normalizedFolder = folder.trim().lowercase(Locale.ROOT)
        if (normalizedFolder != FOLDER_TRIPS && normalizedFolder != FOLDER_STOPS) {
            return RemoteResult.Error("Thư mục tải ảnh không hợp lệ.")
        }
        return executeAuthenticated(expectedUid) { token ->
            val response = apiClient.requestMultipart(
                method = "POST",
                path = "$PATH_MEDIA_IMAGES?folder=$normalizedFolder",
                idToken = token,
                file = file
            )
            if (response.statusCode in 200..299) {
                val parsed = parseMediaUploadResponse(response.body)
                    ?: return@executeAuthenticated RemoteResult.Error(
                        "Phản hồi tải ảnh từ máy chủ không hợp lệ.",
                        response.statusCode
                    )
                if (!isValidPublicHttpsUrl(parsed.url)) {
                    return@executeAuthenticated RemoteResult.Error(
                        "URL ảnh trả về từ máy chủ không hợp lệ.",
                        response.statusCode
                    )
                }
                RemoteResult.Success(parsed)
            } else {
                mapErrorResponse(response)
            }
        }
    }

    private inline fun <T> executeAuthenticated(
        expectedUid: String,
        crossinline block: (String) -> RemoteResult<T>
    ): RemoteResult<T> {
        if (expectedUid.isBlank() || firebaseSession.currentUid() != expectedUid) {
            return sessionChangedError()
        }
        val initialToken = firebaseSession.getIdTokenBlocking(expectedUid, forceRefresh = false)
            ?: return RemoteResult.Error(
                "Phiên xác thực Firebase không hợp lệ hoặc đã đăng xuất.",
                statusCode = 401,
                isUnauthorized = true
            )
        val firstAttempt = runNetworkCall { block(initialToken) }
        if (firebaseSession.currentUid() != expectedUid) {
            return sessionChangedError()
        }
        if (firstAttempt is RemoteResult.Error && firstAttempt.statusCode == 401) {
            val refreshedToken = firebaseSession.getIdTokenBlocking(expectedUid, forceRefresh = true)
                ?: return firstAttempt
            val retryAttempt = runNetworkCall { block(refreshedToken) }
            if (firebaseSession.currentUid() != expectedUid) {
                return sessionChangedError()
            }
            return retryAttempt
        }
        return firstAttempt
    }

    private inline fun <T> runNetworkCall(crossinline call: () -> RemoteResult<T>): RemoteResult<T> = try {
        call()
    } catch (_: IOException) {
        RemoteResult.Error("Không thể kết nối máy chủ TravelMate. Vui lòng kiểm tra mạng.")
    } catch (e: IllegalStateException) {
        RemoteResult.Error(e.message ?: "Chưa cấu hình địa chỉ máy chủ TravelMate.")
    } catch (e: IllegalArgumentException) {
        RemoteResult.Error(e.message ?: "Yêu cầu tới máy chủ không hợp lệ.")
    } catch (_: Exception) {
        RemoteResult.Error("Đã xảy ra lỗi khi đồng bộ chuyến đi với máy chủ.")
    }

    internal fun encodeUpsertRequest(trip: ManualTrip, expenses: List<ExpenseItem>): JSONObject {
        val stopUuidByLocalId = LinkedHashMap<String, String>()
        val usedStopUuids = HashSet<String>()
        val encodedStops = JSONArray()

        trip.stops.forEachIndexed { index, stop ->
            val rawId = stop.id.trim()
            val stopUuid = if (UUID_REGEX.matches(rawId) && usedStopUuids.add(rawId)) {
                rawId
            } else {
                UUID.randomUUID().toString().also { usedStopUuids.add(it) }
            }
            if (rawId.isNotEmpty()) {
                stopUuidByLocalId[rawId] = stopUuid
            }
            val resolvedImageName = stop.imageName?.trim()?.takeIf { it.isNotEmpty() }
                ?: resolveDrawableName(stop.image)?.takeIf { it.isNotBlank() }
            encodedStops.put(JSONObject().apply {
                put("id", stopUuid)
                put("position", index)
                put("title", stop.title.trim())
                put("category", stop.category.trim().ifEmpty { "Hoạt động" })
                put("imageName", resolvedImageName ?: JSONObject.NULL)
                put("imageUrl", stop.imageUrl?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                put("cost", stop.cost)
                put("day", stop.day)
                put("time", stop.time.trim().ifEmpty { "09:00" })
                put("description", stop.description.trim())
                put("placeId", stop.placeId?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                putStopCoordinates(stop.snapshotCoordinates)
            })
        }

        val usedExpenseUuids = HashSet<String>()
        val encodedExpenses = JSONArray()
        expenses.forEachIndexed { index, item ->
            val rawExpenseId = item.id.trim()
            val expenseUuid = if (UUID_REGEX.matches(rawExpenseId) && usedExpenseUuids.add(rawExpenseId)) {
                rawExpenseId
            } else {
                JSONObject.NULL
            }
            val mappedStopUuid = item.stopId?.trim()?.takeIf { it.isNotEmpty() }?.let { rawStopId ->
                stopUuidByLocalId[rawStopId] ?: rawStopId.takeIf { it in usedStopUuids }
            }
            encodedExpenses.put(JSONObject().apply {
                put("id", expenseUuid)
                put("position", index)
                put("title", item.title.trim().ifEmpty { "Khoản chi" })
                put("amount", item.amount)
                put("date", item.date.trim())
                put("stopId", mappedStopUuid ?: JSONObject.NULL)
                put("note", item.note.trim())
            })
        }

        val encodedInterests = JSONArray()
        trip.interests.map { it.trim() }.filter { it.isNotEmpty() }.forEach { encodedInterests.put(it) }

        return JSONObject().apply {
            put("name", trip.name.trim())
            put("destinationId", trip.destinationId.trim())
            put("destinationName", trip.destinationName.trim().ifEmpty { trip.destinationId.trim() })
            put("startDate", trip.startDate.trim())
            put("endDate", trip.endDate.trim())
            put("endedOn", trip.endedOn?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            put("coverImageUrl", trip.coverImageUrl?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            put("budget", trip.budget)
            put("people", trip.people)
            put("travelType", trip.travelType.trim().ifEmpty { "Tự túc" })
            put("interests", encodedInterests)
            put("pace", trip.pace.trim().ifEmpty { "Cân bằng" })
            put("stops", encodedStops)
            put("expenses", encodedExpenses)
        }
    }

    internal fun parseSummaries(rawBody: String): List<TripSummaryDto>? = runCatching {
        val array = JSONArray(rawBody)
        buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = optNullableString(obj, "id") ?: return@runCatching null
                val name = optNullableString(obj, "name") ?: ""
                val destinationId = optNullableString(obj, "destinationId") ?: ""
                val destinationName = optNullableString(obj, "destinationName") ?: ""
                val startDate = optNullableString(obj, "startDate") ?: return@runCatching null
                val endDate = optNullableString(obj, "endDate") ?: return@runCatching null
                add(
                    TripSummaryDto(
                        id = id,
                        name = name,
                        destinationId = destinationId,
                        destinationName = destinationName,
                        startDate = startDate,
                        endDate = endDate,
                        endedOn = optNullableString(obj, "endedOn"),
                        coverImageUrl = optNullableString(obj, "coverImageUrl"),
                        budget = obj.optLong("budget", 0L),
                        people = obj.optInt("people", 1),
                        updatedAt = optNullableString(obj, "updatedAt")
                    )
                )
            }
        }
    }.getOrNull()

    internal fun parseTripResponse(rawBody: String): ServerTripBundle? = runCatching {
        val obj = JSONObject(rawBody)
        val id = optNullableString(obj, "id") ?: return null
        val name = optNullableString(obj, "name") ?: return null
        val destinationId = optNullableString(obj, "destinationId") ?: return null
        val destinationName = optNullableString(obj, "destinationName") ?: destinationId
        val startDate = optNullableString(obj, "startDate") ?: return null
        val endDate = optNullableString(obj, "endDate") ?: return null
        val endedOn = optNullableString(obj, "endedOn")
        val coverImageUrl = optNullableString(obj, "coverImageUrl")
        val budget = obj.optLong("budget", 0L)
        val people = obj.optInt("people", 1)
        val travelType = optNullableString(obj, "travelType") ?: ""
        val pace = optNullableString(obj, "pace") ?: ""
        val updatedAt = optNullableString(obj, "updatedAt")

        val interestsArray = obj.optJSONArray("interests") ?: JSONArray()
        val interests = buildList {
            for (i in 0 until interestsArray.length()) {
                val value = if (interestsArray.isNull(i)) null else interestsArray.optString(i).trim()
                if (!value.isNullOrEmpty()) add(value)
            }
        }

        val stopsArray = obj.optJSONArray("stops") ?: JSONArray()
        val indexedStops = buildList {
            for (i in 0 until stopsArray.length()) {
                val stopObj = stopsArray.optJSONObject(i) ?: continue
                val stopId = optNullableString(stopObj, "id") ?: return null
                val position = stopObj.optInt("position", i)
                val title = optNullableString(stopObj, "title") ?: return null
                val category = optNullableString(stopObj, "category") ?: "Hoạt động"
                val imageName = optNullableString(stopObj, "imageName")
                val imageUrl = optNullableString(stopObj, "imageUrl")
                val cost = stopObj.optLong("cost", 0L)
                val day = stopObj.optInt("day", 0)
                val time = optNullableString(stopObj, "time") ?: "09:00"
                val description = optNullableString(stopObj, "description") ?: ""
                val placeId = optNullableString(stopObj, "placeId")
                val drawableRes = imageName?.let { resolveDrawableRes(it) } ?: 0
                val point = stopObj.readStopCoordinates()
                add(
                    position to TripStop(
                        id = stopId,
                        title = title,
                        category = category,
                        image = drawableRes,
                        cost = cost,
                        day = day,
                        time = time,
                        description = description,
                        placeId = placeId,
                        imageName = imageName,
                        imageUrl = imageUrl,
                        latitude = point?.latitude,
                        longitude = point?.longitude
                    )
                )
            }
        }.sortedWith(compareBy<Pair<Int, TripStop>> { it.second.day }.thenBy { it.first })
            .map { it.second }

        val expensesArray = obj.optJSONArray("expenses") ?: JSONArray()
        val expenses = buildList {
            for (i in 0 until expensesArray.length()) {
                val expObj = expensesArray.optJSONObject(i) ?: continue
                val expId = optNullableString(expObj, "id") ?: return null
                val position = expObj.optInt("position", i)
                val title = optNullableString(expObj, "title") ?: ""
                val amount = expObj.optLong("amount", 0L)
                val date = optNullableString(expObj, "date") ?: ""
                val stopId = optNullableString(expObj, "stopId")
                val note = optNullableString(expObj, "note") ?: ""
                add(
                    position to ExpenseItem(
                        title = title,
                        amount = amount,
                        date = date,
                        id = expId,
                        stopId = stopId,
                        note = note
                    )
                )
            }
        }.sortedBy { it.first }.map { it.second }

        val trip = ManualTrip(
            id = id,
            name = name,
            destinationId = destinationId,
            destinationName = destinationName,
            startDate = startDate,
            endDate = endDate,
            budget = budget,
            people = people,
            travelType = travelType,
            interests = interests,
            pace = pace,
            stops = indexedStops,
            endedOn = endedOn,
            coverImageUrl = coverImageUrl
        )
        ServerTripBundle(trip = trip, expenses = expenses, updatedAt = updatedAt)
    }.getOrNull()

    internal fun parseMediaUploadResponse(rawBody: String): MediaUploadResult? = runCatching {
        val obj = JSONObject(rawBody)
        val url = optNullableString(obj, "url") ?: return null
        val publicId = optNullableString(obj, "publicId") ?: ""
        val width = obj.optInt("width", 0)
        val height = obj.optInt("height", 0)
        val format = optNullableString(obj, "format") ?: ""
        val bytes = obj.optLong("bytes", 0L)
        MediaUploadResult(
            url = url,
            publicId = publicId,
            width = width,
            height = height,
            format = format,
            bytes = bytes
        )
    }.getOrNull()

    private fun mapErrorResponse(response: TravelMateApiClient.ApiResponse): RemoteResult.Error {
        val status = response.statusCode
        val message = extractProblemMessage(response.body) ?: when (status) {
            401 -> "Phiên xác thực Firebase không hợp lệ hoặc đã hết hạn."
            403 -> "Bạn không có quyền truy cập chuyến đi này."
            404 -> "Không tìm thấy chuyến đi."
            else -> "Không thể xử lý yêu cầu chuyến đi (mã lỗi $status)."
        }
        return RemoteResult.Error(
            message = message,
            statusCode = status,
            isUnauthorized = status == 401 || status == 403,
            isNotFound = status == 404
        )
    }

    private fun extractProblemMessage(rawBody: String): String? = runCatching {
        if (rawBody.isBlank()) return null
        val json = JSONObject(rawBody)
        val detail = optNullableString(json, "detail")
        val error = optNullableString(json, "error")
        val title = optNullableString(json, "title")
        val message = optNullableString(json, "message")
        detail ?: error ?: title ?: message
    }.getOrNull()

    private fun optNullableString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key, "").trim().takeIf { it.isNotEmpty() }
    }

    private fun sessionChangedError(): RemoteResult.Error = RemoteResult.Error(
        message = "Phiên đăng nhập đã thay đổi. Vui lòng thử lại.",
        statusCode = 401,
        isUnauthorized = true
    )

    companion object {
        const val PATH_TRIPS = "/api/trips"
        const val PATH_MEDIA_IMAGES = "/api/media/images"
        const val FOLDER_TRIPS = "trips"
        const val FOLDER_STOPS = "stops"
        const val MAX_URL_LENGTH = 500

        private val UUID_REGEX =
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        fun isValidUuid(value: String?): Boolean =
            value != null && UUID_REGEX.matches(value.trim())

        fun isValidPublicHttpsUrl(value: String?): Boolean {
            val trimmed = value?.trim() ?: return false
            if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return false
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
            if (!"https".equals(uri.scheme, ignoreCase = true)) return false
            if (!uri.rawUserInfo.isNullOrEmpty()) return false
            val host = uri.host?.trim()?.lowercase(Locale.ROOT) ?: return false
            if (host.isEmpty()) return false
            if (host == "localhost" ||
                host.endsWith(".localhost") ||
                host.endsWith(".local") ||
                host.endsWith(".internal") ||
                host.endsWith(".localdomain") ||
                host.endsWith(".home") ||
                host.endsWith(".lan") ||
                host.endsWith(".arpa")
            ) {
                return false
            }
            val bareHost = host.trimStart('[').trimEnd(']')
            val looksNumericOrIpv6 = ':' in bareHost || bareHost.all { it.isDigit() || it == '.' }
            if (looksNumericOrIpv6) {
                val ip = runCatching { InetAddress.getByName(bareHost) }.getOrNull() ?: return false
                return isPublicAddress(ip)
            }
            return !host.startsWith('.') && !host.endsWith('.') && '.' in host
        }

        private fun isPublicAddress(address: InetAddress): Boolean {
            if (address.isAnyLocalAddress ||
                address.isLoopbackAddress ||
                address.isLinkLocalAddress ||
                address.isSiteLocalAddress ||
                address.isMulticastAddress
            ) {
                return false
            }
            return when (address) {
                is Inet4Address -> {
                    val b = address.address.map { it.toInt() and 0xFF }
                    when {
                        b[0] == 0 -> false
                        b[0] == 10 -> false
                        b[0] == 127 -> false
                        b[0] == 100 && b[1] in 64..127 -> false
                        b[0] == 169 && b[1] == 254 -> false
                        b[0] == 172 && b[1] in 16..31 -> false
                        b[0] == 192 && b[1] == 168 -> false
                        b[0] == 192 && b[1] == 0 && b[2] == 0 -> false
                        b[0] == 192 && b[1] == 0 && b[2] == 2 -> false
                        b[0] == 198 && (b[1] == 18 || b[1] == 19) -> false
                        b[0] == 198 && b[1] == 51 && b[2] == 100 -> false
                        b[0] == 203 && b[1] == 0 && b[2] == 113 -> false
                        b[0] >= 224 -> false
                        else -> true
                    }
                }
                is Inet6Address -> {
                    val b = address.address.map { it.toInt() and 0xFF }
                    val uniqueLocal = (b[0] and 0xFE) == 0xFC
                    val documentation = b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0D && b[3] == 0xB8
                    !uniqueLocal && !documentation
                }
                else -> false
            }
        }
    }
}
