package com.example.travelmate.trip.data.store
import com.example.travelmate.trip.data.local.TripCatalog
import com.example.travelmate.trip.data.local.TripSamples
import com.example.travelmate.trip.validation.TripLifecycle
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.util.TripDates
import com.example.travelmate.trip.model.TripStop
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Lưu lịch trình do người dùng tạo trong phần tùy chọn riêng của thiết bị này. */
class TripStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun all(): List<ManualTrip> {
        return try {
            val json = prefs.getString(KEY_TRIPS, null) ?: return emptyList()
            val array = JSONArray(json)
            buildList {
                for (index in 0 until array.length()) {
                    array.optJSONObject(index)?.let { decode(it.toString())?.let(::add) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun find(id: String): ManualTrip? {
        if (id.isBlank()) return null
        return all().firstOrNull { it.id == id }
    }

    @Synchronized
    fun save(trip: ManualTrip): Boolean {
        if (validationError(trip) != null) return false
        val items = all().toMutableList()
        val index = items.indexOfFirst { it.id == trip.id }
        if (index >= 0) {
            items[index] = trip
        } else {
            items.add(0, trip)
        }
        return try {
            val array = JSONArray()
            items.forEach { array.put(JSONObject(encode(it))) }
            val editor = prefs.edit().putString(KEY_TRIPS, array.toString())
            val deleted = prefs.getStringSet(KEY_DELETED, null)
            if (deleted != null && trip.id in deleted) {
                editor.putStringSet(KEY_DELETED, deleted.toMutableSet().apply { remove(trip.id) })
            }
            editor.commit()
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun deletedIds(): Set<String> {
        return prefs.getStringSet(KEY_DELETED, emptySet())?.toSet() ?: emptySet()
    }

    @Synchronized
    fun delete(id: String): Boolean {
        if (id.isBlank()) return false
        val items = all()
        val existsInStore = items.any { it.id == id }
        val isSample = TripSamples.find(id) != null
        if (!existsInStore && !isSample) return false
        return try {
            val array = JSONArray()
            items.filterNot { it.id == id }.forEach { array.put(JSONObject(encode(it))) }
            val deleted = (prefs.getStringSet(KEY_DELETED, emptySet())?.toMutableSet() ?: mutableSetOf()).apply {
                add(id)
            }
            prefs.edit()
                .putString(KEY_TRIPS, array.toString())
                .putStringSet(KEY_DELETED, deleted)
                .commit()
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun endEarly(id: String): Boolean {
        val trip = find(id) ?: return false
        val today = TripDates.iso(java.util.Calendar.getInstance())
        if (TripLifecycle.completionError(trip, today) != null) return false
        return save(trip.copy(endedOn = today))
    }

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
                })
            } })
        }.toString()

        fun decode(json: String): ManualTrip? {
            return try {
                val obj = JSONObject(json)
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
                if (name.isBlank() || destinationId.isBlank()) return null

                val stops = buildList {
                    for (index in 0 until stopsJson.length()) {
                        val stop = stopsJson.optJSONObject(index) ?: continue
                        val rawTime = stop.optString("time", "09:00")
                        // Chuẩn hóa: giới hạn ngày trong khoảng hợp lệ; dùng giờ mặc định "09:00" nếu không hợp lệ.
                        val safeTime = if (TripDates.validTime(rawTime)) rawTime else "09:00"
                        val rawDay = stop.opt("day")?.toString()?.toLongOrNull() ?: 0L
                        val safeDay = rawDay.coerceIn(0L, (tripDays - 1).toLong()).toInt()
                        val stopTitle = stop.getString("title")
                        val persistedPlaceId = stop.optString("placeId").takeIf { it.isNotBlank() && it != "null" }
                        add(TripStop(
                            id = stop.optString("id").takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                            title = stopTitle,
                            category = stop.optString("category", "Hoạt động"),
                            image = stop.optInt("image", 0),
                            cost = stop.opt("cost")?.toString()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                            day = safeDay,
                            time = safeTime,
                            description = stop.optString("description", ""),
                            placeId = persistedPlaceId ?: TripCatalog.placeId(stopTitle)
                        ))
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
                    endedOn = obj.optString("endedOn").takeIf { TripDates.parse(it) != null }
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
            if (trip.stops.isEmpty()) return "Vui lòng thêm ít nhất một điểm dừng."
            val tripDays = TripDates.days(trip.startDate, trip.endDate)
            for (stop in trip.stops) {
                if (stop.day !in 0 until tripDays)
                    return "Điểm dừng \"${stop.title}\" có ngày không hợp lệ (ngày ${stop.day + 1} / tổng $tripDays ngày)."
                if (!TripDates.validTime(stop.time))
                    return "Điểm dừng \"${stop.title}\" có giờ không hợp lệ: \"${stop.time}\"."
            }
            return null
        }
    }
}
