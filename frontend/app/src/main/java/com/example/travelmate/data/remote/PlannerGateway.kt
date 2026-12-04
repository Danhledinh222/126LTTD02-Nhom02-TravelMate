package com.example.travelmate.data.remote

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.CatalogPlace
import com.example.travelmate.domain.model.StopCoordinates
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.ui.destination.catalogTripIdError
import com.example.travelmate.ui.destination.toTripStop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.coroutineContext

enum class PlannerOrigin(val code: String) { GEMINI("gemini"), CATALOG("catalog") }

data class PlannerDraft(val origin: PlannerOrigin, val stops: List<TripStop>, val openDays: List<Int>)

/**
 * Cổng gọi backend /api/planner/generate để tạo lịch trình từ danh mục đã xác minh.
 * Không gửi GPS thiết bị, UID, email hay token người dùng.
 */
class PlannerGateway internal constructor(
    private val apiClient: TravelMateApiClient
) {
    private val placeParser = CatalogRemoteGateway(apiClient)

    @Throws(IOException::class)
    suspend fun generate(
        regionId: String,
        days: Int,
        people: Int,
        budget: Long,
        pace: String,
        interests: List<String>
    ): PlannerDraft {
        val cleanRegionId = regionId.trim().removePrefix(CatalogPlace.SAVED_STATE_PREFIX)
        if (cleanRegionId.isEmpty() || cleanRegionId.length > MAX_REGION_ID_LENGTH) {
            throw IOException("Vui lòng chọn điểm đến hợp lệ trước khi tạo lịch trình.")
        }
        if (days !in 1..MAX_DAYS) {
            throw IOException("Số ngày chuyến đi phải từ 1 đến $MAX_DAYS ngày.")
        }
        if (people !in 1..MAX_PEOPLE) {
            throw IOException("Số người tham gia phải từ 1 đến $MAX_PEOPLE người.")
        }
        if (budget !in 1L..MAX_BUDGET) {
            throw IOException("Ngân sách dự kiến phải lớn hơn 0 và không vượt quá giới hạn.")
        }
        val cleanPace = pace.trim()
        if (cleanPace !in ALLOWED_PACES) {
            throw IOException("Nhịp độ chuyến đi không hợp lệ.")
        }
        val cleanInterests = interests.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanInterests.any { it !in ALLOWED_INTERESTS }) {
            throw IOException("Sở thích chuyến đi không hợp lệ.")
        }

        val payload = JSONObject().apply {
            put("regionId", cleanRegionId)
            put("days", days)
            put("people", people)
            put("budget", budget)
            put("pace", cleanPace)
            put("interests", JSONArray(cleanInterests))
        }

        coroutineContext.ensureActive()
        val response = withContext(Dispatchers.IO) {
            try {
                apiClient.request(
                    method = "POST",
                    path = PATH_PLANNER_GENERATE,
                    idToken = "",
                    body = payload,
                    maxResponseChars = MAX_PLANNER_RESPONSE_CHARS
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: TravelMateApiClient.ResponseTooLargeException) {
                throw IOException("Phản hồi lịch trình từ máy chủ vượt quá giới hạn.")
            } catch (e: IOException) {
                throw IOException("Không thể kết nối máy chủ TravelMate. Vui lòng kiểm tra mạng và thử lại.", e)
            } catch (e: IllegalStateException) {
                throw IOException(e.message ?: "Chưa cấu hình địa chỉ máy chủ TravelMate.", e)
            } catch (e: IllegalArgumentException) {
                throw IOException("Yêu cầu lập lịch trình không hợp lệ.", e)
            }
        }
        coroutineContext.ensureActive()

        if (response.statusCode !in 200..299) {
            throw IOException(mapErrorMessage(response.statusCode))
        }

        return parseStops(response.body, days, cleanRegionId)
            ?: throw IOException("Lịch trình trả về từ máy chủ không hợp lệ. Vui lòng thử lại.")
    }

    private fun parseStops(rawBody: String, days: Int, expectedRegionId: String): PlannerDraft? = runCatching {
        val root = JSONObject(rawBody)
        val origin = PlannerOrigin.entries.find { it.code == root.opt("source") } ?: return null
        val array = root.optJSONArray("stops") ?: return null
        val limit = if (origin == PlannerOrigin.CATALOG) maxOf(24, days) else 24
        if (array.length() !in 1..minOf(limit, days * 4)) return null
        val seenPlaceIds = HashSet<String>(array.length())
        val stopsPerDay = IntArray(days)
        var previousSlot = -1
        val stops = buildList<TripStop> {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: return null
                val day = item.opt("day") as? Int ?: return null
                if (day !in 0 until days || ++stopsPerDay[day] > 4) return null
                val time = item.opt("time") as? String ?: return null
                if (!TripDates.validTime(time)) return null
                val slot = day * 1440 + timeMinutes(time)
                if (slot <= previousSlot) return null
                previousSlot = slot

                val placeObj = item.optJSONObject("place") ?: return null
                val place = placeParser.parsePlace(placeObj) ?: return null
                if (place.regionId != expectedRegionId || place.category !in ALLOWED_INTERESTS ||
                    !TripRemoteGateway.isValidPublicHttpsUrl(place.sourceUrl) || TripDates.parse(place.verifiedOn) == null
                ) return null
                if (StopCoordinates.from(place.latitude, place.longitude) == null) return null
                if (!seenPlaceIds.add(place.id)) return null

                val stop = place.toTripStop().copy(day = day, time = time)
                if (stop.catalogTripIdError() != null) return null
                add(stop)
            }
        }
        val openDays = stopsPerDay.indices.filter { stopsPerDay[it] == 0 }
        val reported = root.optJSONArray("openDays") ?: return null
        if (reported.length() != openDays.size || openDays.indices.any { reported.opt(it) != openDays[it] }) return null
        PlannerDraft(origin, stops, openDays)
    }.getOrNull()

    private fun timeMinutes(time: String): Int {
        val parts = time.split(':')
        return parts[0].toInt() * 60 + parts[1].toInt()
    }

    private fun mapErrorMessage(statusCode: Int): String = when (statusCode) {
        400 -> "Thông tin lập lịch trình chưa hợp lệ. Vui lòng kiểm tra lại."
        422 -> "Khu vực này hiện không có địa điểm đã xác minh để xếp lịch. Hãy chọn khu vực khác hoặc tự lên lịch trình."
        429 -> "Bạn đang tạo lịch trình quá nhanh. Vui lòng thử lại sau ít phút."
        503 -> "Dịch vụ lập lịch trình AI hiện chưa sẵn sàng. Bạn có thể thử lại hoặc tạo thủ công."
        504 -> "Trình lập lịch trình AI phản hồi quá chậm. Vui lòng thử lại."
        else -> "Không thể tạo lịch trình AI từ máy chủ lúc này. Vui lòng thử lại hoặc tạo thủ công."
    }

    companion object {
        const val PATH_PLANNER_GENERATE = "/api/planner/generate"
        private const val MAX_PLANNER_RESPONSE_CHARS = 1_000_000
        private const val MAX_REGION_ID_LENGTH = 100
        private const val MAX_DAYS = 30
        private const val MAX_PEOPLE = 20
        private const val MAX_BUDGET = 999_999_999_999L
        private val ALLOWED_PACES = setOf("relaxed", "balanced", "active")
        private val ALLOWED_INTERESTS = setOf("beach", "nature", "food", "culture")

        fun from(context: Context): PlannerGateway =
            PlannerGateway(TravelMateApiClient.from(context))
    }
}
