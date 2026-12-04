package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.JournalEntryEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.domain.model.JournalEntry
import com.example.travelmate.domain.model.ManualTrip
import org.json.JSONArray
import java.util.concurrent.Callable

/** Kho nhật ký cục bộ; SharedPreferences cũ chỉ được đọc khi nhập nhóm lịch sử vào Room. */
class JournalRepository(
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val tripRepository: TripRepository
) {
    private val journalDao = database.journalDao()

    fun all(): List<JournalEntry> = read(emptyList()) { journalDao.getAll().map(::toDomain) }

    fun forTrip(tripId: String): List<JournalEntry> = read(emptyList()) { journalDao.getForTrip(tripId).map(::toDomain) }

    fun find(tripId: String, id: String): JournalEntry? = read(null) { journalDao.find(tripId, id)?.let(::toDomain) }

    fun hasEntries(tripId: String): Boolean = read(false) { journalDao.hasEntries(tripId) }

    /** Chỉnh sửa và đăng bản nháp giữ nguyên định danh và thời điểm tạo ban đầu. */
    fun save(entry: JournalEntry, requireVisitedStop: Boolean = false): Boolean {
        if (entry.id.isBlank() || entry.tripId.isBlank()) return false
        return tripRepository.runOnIo {
            try {
                if (!tripRepository.isScopeCurrent()) return@runOnIo false
                ensureImported()
                // Kiểm tra chuyến trước giao dịch vì resolveTrip có thể cần nhập nhóm TRIPS.
                val trip = tripRepository.resolveTrip(entry.tripId) ?: return@runOnIo false
                val normalized = entry.copy(
                    experienceDate = entry.experienceDate.trim(),
                    emotion = entry.emotion.trim(),
                    title = entry.title.trim(),
                    body = entry.body.trim(),
                    photos = entry.photos.filter { it.isNotBlank() }
                )
                database.runInTransaction(Callable {
                    if (!tripRepository.isScopeCurrent() || legacyImporter.isJournalImportBlocked()) return@Callable false
                    // A visit may have been removed while the map's editor was open. Never recreate it.
                    if (requireVisitedStop && (normalized.stopId == null ||
                            normalized.stopId !in database.tripVisitDao().getVisitedStopIds(normalized.tripId))) {
                        return@Callable false
                    }
                    val previous = journalDao.find(normalized.tripId, normalized.id)
                    if (!valid(normalized, trip, previous?.stopId)) return@Callable false
                    val createdAt = previous?.createdAt ?: normalized.createdAt
                    if (createdAt < 0 || normalized.updatedAt < 0) return@Callable false
                    val saved = normalized.copy(
                        createdAt = createdAt,
                        updatedAt = maxOf(
                            System.currentTimeMillis(), createdAt, normalized.updatedAt, previous?.updatedAt ?: 0L
                        )
                    )
                    journalDao.upsert(RoomMappers.toEntity(saved))
                    true
                })
            } catch (_: Exception) {
                false
            }
        }
    }

    /** Xóa được bài mồ côi; không đụng tới ảnh, chuyến đi hay các bản ghi lịch sử khác. */
    fun delete(tripId: String, id: String): Boolean {
        if (tripId.isBlank() || id.isBlank()) return false
        return tripRepository.runOnIo {
            try {
                if (!tripRepository.isScopeCurrent()) return@runOnIo false
                ensureImported()
                database.runInTransaction(Callable {
                    tripRepository.isScopeCurrent() && !legacyImporter.isJournalImportBlocked() && journalDao.delete(tripId, id) > 0
                })
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun <T> read(empty: T, query: () -> T): T = tripRepository.runOnIo {
        if (!tripRepository.isScopeCurrent()) return@runOnIo empty
        ensureImported()
        val result = query()
        if (tripRepository.isScopeCurrent()) result else empty
    }

    private fun ensureImported() {
        legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.TRIP_HISTORY)
    }

    private fun valid(entry: JournalEntry, trip: ManualTrip, previousStopId: String?): Boolean {
        val actualEnd = trip.endedOn ?: trip.endDate
        if (TripDates.parse(trip.startDate) == null || TripDates.parse(actualEnd) == null || actualEnd < trip.startDate) return false
        if (entry.experienceDate.isNotEmpty() && (TripDates.parse(entry.experienceDate) == null ||
                    entry.experienceDate < trip.startDate || entry.experienceDate > actualEnd)) return false
        if (entry.stopId != null) {
            if (entry.stopId.isBlank()) return false
            // Liên kết mới (hoặc chuyển sang điểm dừng khác) phải trỏ tới điểm dừng có thật trong chuyến đi này.
            if (previousStopId != entry.stopId && trip.stops.none { it.id == entry.stopId }) return false
        }
        if (!entry.isDraft) return entry.title.isNotEmpty() && entry.body.isNotEmpty() && entry.experienceDate.isNotEmpty()
        // Chỉ có ngày thì chưa thành nhật ký. Cảm xúc và ảnh vẫn được tính là nội dung bản nháp chưa hoàn chỉnh.
        return entry.title.isNotEmpty() || entry.body.isNotEmpty() || entry.emotion.isNotEmpty() || entry.photos.isNotEmpty()
    }

    private fun toDomain(entry: JournalEntryEntity): JournalEntry = JournalEntry(
        id = entry.id,
        tripId = entry.tripId,
        experienceDate = entry.experienceDate,
        emotion = entry.emotion,
        title = entry.title,
        body = entry.body,
        photos = decodePhotos(entry.photosJson),
        isDraft = entry.isDraft,
        createdAt = entry.createdAt,
        updatedAt = entry.updatedAt,
        stopId = entry.stopId
    )

    // Chuỗi "null" là tham chiếu ảnh hợp lệ trong kho cũ, khác với giá trị null trong JSON.
    private fun decodePhotos(json: String): List<String> = try {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { (array.opt(it) as? String)?.takeIf(String::isNotBlank) }
    } catch (_: Exception) {
        emptyList()
    }

    companion object {
        fun from(context: Context): JournalRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.journalRepository
            val database = TravelMateDatabase.getInstance(appContext)
            return JournalRepository(
                database = database,
                legacyImporter = LegacyPreferencesImporter(appContext, database),
                tripRepository = TripRepository.from(appContext)
            )
        }
    }
}
