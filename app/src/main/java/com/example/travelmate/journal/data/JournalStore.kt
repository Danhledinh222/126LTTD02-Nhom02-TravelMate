package com.example.travelmate.journal.data

import com.example.travelmate.journal.ui.*
import com.example.travelmate.journal.model.*
import com.example.travelmate.journal.util.*

import android.content.Context
import com.example.travelmate.trip.model.ManualTrip
import com.example.travelmate.trip.util.TripDates
import com.example.travelmate.trip.data.local.TripSamples
import com.example.travelmate.trip.data.store.TripStore
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Chỉ lưu nhật ký trên thiết bị. Việc đọc không tạo sẵn bài viết hay thay đổi trạng thái chuyến đi/lượt ghé thăm. */
class JournalStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val trips = TripStore(context.applicationContext)

    fun all(): List<JournalEntry> = synchronized(lock) { read().entries }

    /** Ngày trải nghiệm dạng ISO được sắp theo thời gian; bản nháp chưa có ngày đứng sau bài đã có ngày. */
    fun forTrip(tripId: String): List<JournalEntry> = all().filter { it.tripId == tripId }
        .sortedWith(compareBy<JournalEntry> { it.experienceDate.ifBlank { "9999-99-99" } }.thenBy { it.createdAt })

    fun find(tripId: String, id: String): JournalEntry? =
        all().firstOrNull { it.tripId == tripId && it.id == id }

    fun hasEntries(tripId: String): Boolean = all().any { it.tripId == tripId }

    /**
     * Xác nhận đồng bộ. Việc chỉnh sửa và đăng bản nháp thay thế đúng bản ghi cùng định danh và
     * giữ thời điểm tạo ban đầu, ngay cả khi bên gọi vô tình truyền mốc thời gian mới.
     * Không thay dữ liệu không đọc được bằng danh sách trống hoặc chỉ khôi phục được một phần.
     */
    fun save(entry: JournalEntry): Boolean = synchronized(lock) {
        try {
            if (entry.id.isBlank() || entry.tripId.isBlank()) return@synchronized false
            val trip = trips.find(entry.tripId) ?: TripSamples.find(entry.tripId) ?: return@synchronized false
            val normalized = entry.copy(
                experienceDate = entry.experienceDate.trim(),
                emotion = entry.emotion.trim(),
                title = entry.title.trim(),
                body = entry.body.trim(),
                photos = entry.photos.filter { it.isNotBlank() }.toList()
            )
            val snapshot = read()
            if (!snapshot.writable) return@synchronized false
            val items = snapshot.entries.toMutableList()
            val index = items.indexOfFirst { it.tripId == entry.tripId && it.id == entry.id }
            val previous = items.getOrNull(index)
            if (!valid(normalized, trip, previous)) return@synchronized false
            val createdAt = previous?.createdAt ?: normalized.createdAt
            if (createdAt < 0 || normalized.updatedAt < 0) return@synchronized false
            val saved = normalized.copy(
                createdAt = createdAt,
                updatedAt = maxOf(System.currentTimeMillis(), createdAt, normalized.updatedAt, previous?.updatedAt ?: 0L)
            )
            if (index >= 0) items[index] = saved else items.add(saved)
            write(items)
        } catch (_: Exception) {
            false
        }
    }

    /** Chỉ xóa bản ghi nhật ký, không xóa ảnh gốc/ảnh đã nhập hay dữ liệu vòng đời chuyến đi. */
    fun delete(tripId: String, id: String): Boolean = synchronized(lock) {
        if (tripId.isBlank() || id.isBlank()) return@synchronized false
        val snapshot = read()
        if (!snapshot.writable || snapshot.entries.none { it.tripId == tripId && it.id == id }) return@synchronized false
        write(snapshot.entries.filterNot { it.tripId == tripId && it.id == id })
    }

    private fun valid(entry: JournalEntry, trip: ManualTrip, previous: JournalEntry?): Boolean {
        val actualEnd = trip.endedOn ?: trip.endDate
        if (TripDates.parse(trip.startDate) == null || TripDates.parse(actualEnd) == null || actualEnd < trip.startDate) return false
        if (entry.experienceDate.isNotEmpty() && (TripDates.parse(entry.experienceDate) == null ||
                    entry.experienceDate < trip.startDate || entry.experienceDate > actualEnd)) return false
        if (entry.stopId != null) {
            if (entry.stopId.isBlank()) return false
            // Liên kết mới (hoặc chuyển sang điểm dừng khác) phải trỏ tới điểm dừng có thật trong chuyến đi này.
            if (previous?.stopId != entry.stopId && trip.stops.none { it.id == entry.stopId }) return false
        }
        if (!entry.isDraft) return entry.title.isNotEmpty() && entry.body.isNotEmpty() && entry.experienceDate.isNotEmpty()
        // Chỉ có ngày thì chưa thành nhật ký. Cảm xúc và ảnh vẫn được tính là nội dung bản nháp chưa hoàn chỉnh.
        return entry.title.isNotEmpty() || entry.body.isNotEmpty() || entry.emotion.isNotEmpty() || entry.photos.isNotEmpty()
    }

    private data class Snapshot(val entries: List<JournalEntry>, val writable: Boolean)

    private fun read(): Snapshot {
        return try {
            if (!prefs.contains(KEY_ENTRIES)) return Snapshot(emptyList(), true)
            val raw = prefs.getString(KEY_ENTRIES, null) ?: return Snapshot(emptyList(), false)
            val tokener = JSONTokener(raw)
            val array = tokener.nextValue() as? JSONArray ?: return Snapshot(emptyList(), false)
            if (tokener.nextClean() != '\u0000') return Snapshot(emptyList(), false)
            var writable = true
            val identities = mutableSetOf<Pair<String, String>>()
            val items = buildList {
                for (index in 0 until array.length()) {
                    val obj = array.opt(index) as? JSONObject
                    val entry = obj?.let { runCatching { decode(it) }.getOrNull() }
                    if (entry == null || !identities.add(entry.tripId to entry.id)) {
                        writable = false
                    } else {
                        add(entry)
                    }
                }
            }
            Snapshot(items, writable)
        } catch (_: Exception) {
            Snapshot(emptyList(), false)
        }
    }

    private fun write(items: List<JournalEntry>): Boolean = try {
        val array = JSONArray()
        items.forEach { array.put(encode(it)) }
        prefs.edit().putString(KEY_ENTRIES, array.toString()).commit()
    } catch (_: Exception) {
        false
    }

    private fun encode(entry: JournalEntry): JSONObject = JSONObject().apply {
        put("id", entry.id)
        put("tripId", entry.tripId)
        put("experienceDate", entry.experienceDate)
        put("emotion", entry.emotion)
        put("title", entry.title)
        put("body", entry.body)
        put("photos", JSONArray().apply { entry.photos.forEach(::put) })
        put("isDraft", entry.isDraft)
        put("createdAt", entry.createdAt)
        put("updatedAt", entry.updatedAt)
        entry.stopId?.let { put("stopId", it) }
    }

    /** Kiểm tra kiểu nghiêm ngặt để việc ép kiểu JSON không âm thầm thay đổi định danh, nội dung hay mốc thời gian. */
    private fun decode(obj: JSONObject): JournalEntry {
        fun text(key: String): String = obj.get(key) as? String ?: error("Invalid $key")
        fun timestamp(key: String): Long {
            val value = obj.get(key)
            require(value is Long || value is Int) { "Invalid $key" }
            return (value as Number).toLong().also { require(it >= 0) }
        }
        val id = text("id").also { require(it.isNotBlank()) }
        val tripId = text("tripId").also { require(it.isNotBlank()) }
        val photosJson = obj.getJSONArray("photos")
        val photos = (0 until photosJson.length()).map { index ->
            (photosJson.get(index) as? String ?: error("Invalid photo")).also { require(it.isNotBlank()) }
        }
        val date = text("experienceDate").also { require(it.isEmpty() || TripDates.parse(it) != null) }
        // Thiếu/null là dạng dữ liệu cũ chưa liên kết; không ép kiểu số, boolean hoặc ID rỗng.
        val stopId = if (!obj.has("stopId") || obj.isNull("stopId")) null
            else text("stopId").also { require(it.isNotBlank()) }
        return JournalEntry(
            id = id, tripId = tripId, experienceDate = date,
            emotion = text("emotion"), title = text("title"), body = text("body"), photos = photos,
            isDraft = obj.get("isDraft") as? Boolean ?: error("Invalid draft flag"),
            createdAt = timestamp("createdAt"), updatedAt = timestamp("updatedAt"), stopId = stopId
        )
    }

    companion object {
        private const val PREFS_NAME = "travelmate_trip_journals"
        private const val KEY_ENTRIES = "entries_v1"
        // Dùng chung giữa các instance: hai màn hình không thể tranh chấp khi đọc-sửa-lưu làm mất bài nhật ký của chuyến đi.
        private val lock = Any()
    }
}
