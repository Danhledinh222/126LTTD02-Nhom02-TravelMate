package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.domain.model.JournalEntry
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** API tương thích cho kho nhật ký Room và trình đọc dữ liệu cũ để nhập một lần. */
class JournalStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs by lazy { appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    // Đường đọc dữ liệu cũ không cần khởi tạo repository.
    private val repository by lazy { JournalRepository.from(appContext) }

    fun all(): List<JournalEntry> = repository.all()

    /** Ngày trải nghiệm dạng ISO được sắp theo thời gian; bản nháp chưa có ngày đứng sau bài đã có ngày. */
    fun forTrip(tripId: String): List<JournalEntry> = repository.forTrip(tripId)

    fun find(tripId: String, id: String): JournalEntry? = repository.find(tripId, id)

    fun hasEntries(tripId: String): Boolean = repository.hasEntries(tripId)

    fun save(entry: JournalEntry): Boolean = repository.save(entry)

    /** Chỉ xóa bản ghi nhật ký, không xóa ảnh gốc/ảnh đã nhập hay dữ liệu vòng đời chuyến đi. */
    fun delete(tripId: String, id: String): Boolean = repository.delete(tripId, id)

    internal data class Snapshot(val entries: List<JournalEntry>, val writable: Boolean)

    /** Trình phân tích chỉ-đọc cho dữ liệu SharedPreferences cũ, dùng bởi LegacyPreferencesImporter. */
    internal fun legacySnapshot(): Snapshot = synchronized(lock) { read() }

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
        private val lock = Any()

        internal fun legacySnapshot(context: Context): Snapshot = JournalStore(context).legacySnapshot()
    }
}
