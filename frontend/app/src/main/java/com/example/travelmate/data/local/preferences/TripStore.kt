package com.example.travelmate.data.local.preferences
import com.example.travelmate.data.mapper.putStopCoordinates
import com.example.travelmate.data.mapper.readStopCoordinates
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.domain.model.TripStop
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Lớp điều phối tương thích cho dữ liệu chuyến đi (ủy quyền sang Room qua TripRepository) và bộ mã hóa/xác thực bản nháp. */
class TripStore(context: Context) {
    private val repository = TripRepository.from(context)

    fun all(): List<ManualTrip> = repository.allTrips()

    fun find(id: String): ManualTrip? = repository.findTrip(id)

    fun save(trip: ManualTrip): Boolean = repository.saveTrip(trip)

    fun deletedIds(): Set<String> = repository.deletedTripIds()

    fun delete(id: String): Boolean = repository.deleteTrip(id)

    fun endEarly(id: String): Boolean = repository.endEarly(id)

    companion object {
        private const val PREFS_NAME = "travelmate_trips"
        private const val KEY_TRIPS = "trips"
        private const val KEY_DELETED = "deleted_trip_ids"

        fun encode(trip: ManualTrip): String = JSONObject().apply {
            put("id", trip.id)
            put("name", trip.name)
            put("destinationId", trip.destinationId)
            put("destinationName", trip.destinationName)
            put("startDate", trip.startDate)
            put("endDate", trip.endDate)
            trip.endedOn?.let { put("endedOn", it) }
            trip.coverImageUrl?.let { put("coverImageUrl", it) }
            put("budget", trip.budget)
            put("people", trip.people)
            put("travelType", trip.travelType)
            put("interests", JSONArray().apply { trip.interests.forEach(::put) })
            put("pace", trip.pace)
            put("stops", JSONArray().apply { trip.stops.forEach { stop ->
                put(JSONObject().apply {
                    put("id", stop.id)
                    put("title", stop.title)
                    put("category", stop.category)
                    put("image", stop.image)
                    put("cost", stop.cost)
                    put("day", stop.day)
                    put("time", stop.time)
                    put("description", stop.description)
                    stop.placeId?.let { put("placeId", it) }
                    stop.imageName?.let { put("imageName", it) }
                    stop.imageUrl?.let { put("imageUrl", it) }
                    putStopCoordinates(stop.snapshotCoordinates)
                })
            } })
        }.toString()

        fun decode(json: String): ManualTrip? = decodeDraft(json, allowUnselectedDestination = false)

        internal fun decodeEditorState(json: String): ManualTrip? = decodeDraft(json, allowUnselectedDestination = true)

        private fun decodeDraft(json: String, allowUnselectedDestination: Boolean): ManualTrip? {
            val obj = try {
                JSONObject(json)
            } catch (_: Exception) {
                return null
            }
            return decodeTrip(obj, skipInvalidStops = false, allowUnselectedDestination = allowUnselectedDestination)
        }

        internal fun decodeLegacyTrip(obj: JSONObject): ManualTrip? = decodeTrip(obj, skipInvalidStops = true)

        private fun decodeTrip(
            obj: JSONObject,
            skipInvalidStops: Boolean,
            allowUnselectedDestination: Boolean = false
        ): ManualTrip? {
            return try {
                val interestsJson = obj.optJSONArray("interests") ?: JSONArray()
                val stopsJson = obj.optJSONArray("stops") ?: JSONArray()
                val interests = buildList {
                    for (index in 0 until interestsJson.length()) {
                        interestsJson.optString(index).takeIf { it != "null" }?.let(::add)
                    }
                }
                // Kiểm tra các trường ngày bắt buộc trước khi tạo đối tượng.
                val startDate = obj.getString("startDate")
                val endDate = obj.getString("endDate")
                if (TripDates.parse(startDate) == null || TripDates.parse(endDate) == null) return null
                val tripDays = TripDates.days(startDate, endDate)
                if (tripDays <= 0) return null

                // Các hàm lấy số của JSONObject âm thầm cắt phần thập phân và làm tràn Int.
                // Chấp nhận chuỗi số từ dữ liệu cũ, nhưng không ép chuyển các giá trị đã lưu không hợp lệ.
                val budget = obj.get("budget").toString().toLongOrNull() ?: return null
                if (budget <= 0) return null
                val people = obj.get("people").toString().toIntOrNull() ?: return null
                if (people !in 1..20) return null
                val name = obj.getString("name")
                val destinationId = obj.getString("destinationId")
                if (name.isBlank() || (!allowUnselectedDestination && destinationId.isBlank())) return null

                val stops = buildList {
                    for (index in 0 until stopsJson.length()) {
                        val stop = stopsJson.optJSONObject(index) ?: continue
                        val decodedStop = runCatching {
                            val rawTime = stop.optString("time", "09:00")
                            // Chuẩn hóa: giới hạn ngày trong khoảng hợp lệ; dùng giờ mặc định "09:00" nếu không hợp lệ.
                            val safeTime = if (TripDates.validTime(rawTime)) rawTime else "09:00"
                            val rawDay = stop.opt("day")?.toString()?.toLongOrNull() ?: 0L
                            val safeDay = rawDay.coerceIn(0L, (tripDays - 1).toLong()).toInt()
                            val stopTitle = stop.getString("title")
                            if (skipInvalidStops && stopTitle.isBlank()) return@runCatching null
                            val persistedPlaceId = stop.optString("placeId").takeIf { it.isNotBlank() && it != "null" }
                            val persistedImageName = stop.optString("imageName").takeIf { it.isNotBlank() && it != "null" }
                            val persistedImageUrl = stop.optString("imageUrl").takeIf { it.isNotBlank() && it != "null" }
                            val point = stop.readStopCoordinates()
                            TripStop(
                                id = stop.optString("id").takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                                title = stopTitle,
                                category = stop.optString("category", "Hoạt động"),
                                image = stop.optInt("image", 0),
                                cost = stop.opt("cost")?.toString()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                                day = safeDay,
                                time = safeTime,
                                description = stop.optString("description", ""),
                                placeId = persistedPlaceId,
                                imageName = persistedImageName,
                                imageUrl = persistedImageUrl,
                                latitude = point?.latitude,
                                longitude = point?.longitude
                            )
                        }.getOrElse { error ->
                            if (skipInvalidStops) null else throw error
                        }
                        if (decodedStop != null) add(decodedStop)
                    }
                }
                ManualTrip(
                    id = obj.optString("id").takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                    name = name,
                    destinationId = destinationId,
                    destinationName = obj.optString("destinationName", ""),
                    startDate = startDate,
                    endDate = endDate,
                    budget = budget,
                    people = people,
                    travelType = obj.optString("travelType", ""),
                    interests = interests,
                    pace = obj.optString("pace", ""),
                    stops = stops,
                    endedOn = obj.optString("endedOn").takeIf { TripDates.parse(it) != null },
                    coverImageUrl = obj.optString("coverImageUrl").takeIf { it.isNotBlank() && it != "null" }
                )
            } catch (_: Exception) {
                null
            }
        }

        fun validationError(trip: ManualTrip): String? {
            if (trip.name.isBlank()) return "Vui lòng nhập tên chuyến đi."
            if (trip.destinationId.isBlank()) return "Vui lòng chọn điểm đến."
            val start = TripDates.parse(trip.startDate)
                ?: return "Ngày bắt đầu không hợp lệ."
            val end = TripDates.parse(trip.endDate)
                ?: return "Ngày kết thúc không hợp lệ."
            if (end.before(start)) return "Ngày kết thúc phải từ ngày bắt đầu trở đi."
            trip.endedOn?.let {
                if (TripDates.parse(it) == null || it < trip.startDate || it > trip.endDate)
                    return "Ngày kết thúc sớm không hợp lệ."
            }
            if (trip.budget <= 0) return "Ngân sách phải lớn hơn 0."
            if (trip.people !in 1..20) return "Số người phải từ 1 đến 20."
            trip.coverImageUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
                if (!url.startsWith("https://", ignoreCase = true) || url.length > 500)
                    return "Đường dẫn ảnh bìa phải là URL HTTPS hợp lệ (tối đa 500 ký tự)."
            }
            if (trip.stops.isEmpty()) return "Vui lòng thêm ít nhất một điểm dừng."
            val tripDays = TripDates.days(trip.startDate, trip.endDate)
            for (stop in trip.stops) {
                if (stop.day !in 0 until tripDays)
                    return "Điểm dừng \"${stop.title}\" có ngày không hợp lệ (ngày ${stop.day + 1} / tổng $tripDays ngày)."
                if (!TripDates.validTime(stop.time))
                    return "Điểm dừng \"${stop.title}\" có giờ không hợp lệ: \"${stop.time}\"."
                stop.imageUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
                    if (!url.startsWith("https://", ignoreCase = true) || url.length > 500)
                        return "Đường dẫn ảnh điểm dừng \"${stop.title}\" phải là URL HTTPS hợp lệ (tối đa 500 ký tự)."
                }
            }
            return null
        }
    }
}
