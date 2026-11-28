package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.TripVisitEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.local.preferences.MAX_AMOUNT
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.local.seed.TripSamples
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TravelPlace
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.validation.TripLifecycle
import java.util.Calendar
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Nguồn dữ liệu chính của chuyến đi và điểm dừng qua Room, tự động nhập dữ liệu cũ một lần khi khởi chạy. */
class TripRepository(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val ioExecutor: ExecutorService
) {
    constructor(context: Context) : this(
        context.applicationContext,
        resolveDatabase(context.applicationContext),
        resolveImporter(context.applicationContext),
        resolveExecutor(context.applicationContext)
    )

    private val appContext = context.applicationContext
    private val tripDao = database.tripDao()

    data class Dashboard(
        val trips: List<ManualTrip>,
        val upcoming: List<ManualTrip>,
        val past: List<ManualTrip>,
        val planning: List<ManualTrip>,
        val saved: List<TravelPlace>
    )

    enum class AddStopStatus { ADDED, DUPLICATE, MISSING, PAST, INVALID }

    fun allTrips(): List<ManualTrip> = runOnIo {
        ensureImported()
        tripDao.getAllWithStops().map { RoomMappers.toDomain(appContext, it) }
    }

    fun findTrip(id: String): ManualTrip? {
        if (id.isBlank()) return null
        return runOnIo {
            ensureImported()
            tripDao.findWithStops(id)?.let { RoomMappers.toDomain(appContext, it) }
        }
    }

    /** Tìm chuyến đi theo ID: ưu tiên bản lưu trong Room và bỏ qua mẫu đã xóa trong tombstone. */
    fun resolveTrip(id: String): ManualTrip? {
        if (id.isBlank()) return null
        return runOnIo {
            ensureImported()
            tripDao.findWithStops(id)?.let { return@runOnIo RoomMappers.toDomain(appContext, it) }
            if (tripDao.isDeleted(id)) return@runOnIo null
            TripSamples.find(id)
        }
    }

    fun deletedTripIds(): Set<String> = runOnIo {
        ensureImported()
        tripDao.getDeletedTripIds().toSet()
    }

    fun storedTripIds(): Set<String> = runOnIo {
        ensureImported()
        tripDao.getAllIds().toSet()
    }

    fun saveTrip(trip: ManualTrip): Boolean {
        if (TripStore.validationError(trip) != null) return false
        return runOnIo {
            runCatching {
                ensureImported()
                database.runInTransaction {
                    val sortOrder = tripDao.findSortOrder(trip.id) ?: ((tripDao.minSortOrder() ?: 0L) - 1L)
                    val (tripEntity, stopEntities) = RoomMappers.toEntity(appContext, trip, sortOrder)
                    tripDao.saveTripWithStops(tripEntity, stopEntities.distinctBy { it.id })
                }
                true
            }.getOrDefault(false)
        }
    }

    fun deleteTrip(id: String): Boolean {
        if (id.isBlank()) return false
        return runOnIo {
            runCatching {
                ensureImported()
                var deleted = false
                database.runInTransaction {
                    val existsInStore = tripDao.findWithStops(id) != null
                    val isSample = TripSamples.find(id) != null
                    if (existsInStore || isSample) {
                        tripDao.markDeleted(id, System.currentTimeMillis())
                        deleted = true
                    }
                }
                deleted
            }.getOrDefault(false)
        }
    }

    fun endEarly(id: String): Boolean = runOnIo {
        runCatching {
            val trip = findTrip(id) ?: return@runCatching false
            val today = TripDates.iso(Calendar.getInstance())
            if (TripLifecycle.completionError(trip, today) != null) return@runCatching false
            saveTrip(trip.copy(endedOn = today))
        }.getOrDefault(false)
    }

    fun addStop(tripId: String, stop: TripStop, alreadyInTrip: (ManualTrip) -> Boolean): AddStopStatus = runOnIo {
        runCatching {
            ensureImported()
            var status = AddStopStatus.INVALID
            database.runInTransaction {
                val trip = tripDao.findWithStops(tripId)?.let { RoomMappers.toDomain(appContext, it) }
                if (trip == null) {
                    status = AddStopStatus.MISSING
                    return@runInTransaction
                }
                if (TripLifecycle.isPast(trip, TripDates.iso(Calendar.getInstance()))) {
                    status = AddStopStatus.PAST
                    return@runInTransaction
                }
                if (alreadyInTrip(trip)) {
                    status = AddStopStatus.DUPLICATE
                    return@runInTransaction
                }
                if (stop.day !in 0 until TripDates.days(trip.startDate, trip.endDate)) {
                    status = AddStopStatus.INVALID
                    return@runInTransaction
                }
                val updated = trip.copy(stops = trip.stops + stop)
                if (TripStore.validationError(updated) != null) {
                    status = AddStopStatus.INVALID
                    return@runInTransaction
                }
                val sortOrder = tripDao.findSortOrder(updated.id) ?: ((tripDao.minSortOrder() ?: 0L) - 1L)
                val (tripEntity, stopEntities) = RoomMappers.toEntity(appContext, updated, sortOrder)
                tripDao.saveTripWithStops(tripEntity, stopEntities.distinctBy { it.id })
                status = AddStopStatus.ADDED
            }
            status
        }.getOrDefault(AddStopStatus.INVALID)
    }

    fun allIncludingDefaults(): List<ManualTrip> = runOnIo {
        ensureImported()
        val saved = tripDao.getAllWithStops().map { RoomMappers.toDomain(appContext, it) }
        val savedIds = saved.map { it.id }.toSet()
        val deletedIds = tripDao.getDeletedTripIds().toSet()
        val defaults = listOf(TripSamples.planningTrip) + TripSamples.pastSamples
        saved + defaults.filter { it.id !in savedIds && it.id !in deletedIds }
    }

    fun upcoming(today: String = TripHistoryData.today()): List<ManualTrip> =
        allIncludingDefaults().filterNot { TripLifecycle.isPast(it, today) }

    fun past(today: String = TripHistoryData.today()): List<ManualTrip> =
        allIncludingDefaults().filter { TripLifecycle.isPast(it, today) }

    fun inPlanning(today: String = TripHistoryData.today()): List<ManualTrip> =
        upcoming(today).filter(TripData::isPlanning)

    fun dashboard(today: String): Dashboard {
        val trips = allIncludingDefaults()
        val upcoming = trips.filterNot { TripLifecycle.isPast(it, today) }
        return Dashboard(
            trips = trips,
            upcoming = upcoming,
            past = trips.filter { TripLifecycle.isPast(it, today) },
            planning = upcoming.filter(TripData::isPlanning),
            saved = DestinationRepository.from(appContext).saved()
        )
    }

    private val expenseDao by lazy { database.tripExpenseDao() }
    private val visitDao by lazy { database.tripVisitDao() }

    fun expenses(tripId: String): List<ExpenseItem> = withHistory {
        expenseDao.getForTrip(tripId).map(RoomMappers::toDomain)
    }

    fun expenseForStop(tripId: String, stopId: String): ExpenseItem? =
        if (stopId.isBlank()) null else withHistory {
            expenseDao.findForStop(tripId, stopId)?.let(RoomMappers::toDomain)
        }

    fun saveExpense(tripId: String, item: ExpenseItem) {
        require(item.amount in 0L..MAX_AMOUNT) { "Số tiền phải nằm trong khoảng từ 0 đến $MAX_AMOUNT." }
        require(item.stopId == null || item.stopId.isNotBlank()) { "ID điểm dừng không được để trống." }
        withHistory {
            database.runInTransaction {
                val previous = if (!item.stopId.isNullOrBlank()) {
                    expenseDao.findForStop(tripId, item.stopId) ?: expenseDao.findById(tripId, item.id)
                } else {
                    expenseDao.findById(tripId, item.id)
                }
                val saved = if (previous == null) item else item.copy(
                    id = previous.id, date = item.date.ifBlank { previous.date }
                )
                val position = previous?.position ?: (expenseDao.maxPosition(tripId) + 1)
                expenseDao.upsert(RoomMappers.toEntity(tripId, saved, position))
            }
        }
    }

    fun saveExpenseForStop(tripId: String, stopId: String, title: String, amount: Long, date: String, note: String) {
        require(stopId.isNotBlank()) { "ID điểm dừng không được để trống." }
        require(amount in 0L..MAX_AMOUNT) { "Số tiền phải nằm trong khoảng từ 0 đến $MAX_AMOUNT." }
        withHistory {
            database.runInTransaction { upsertStopExpense(tripId, stopId, title, amount, date, note) }
        }
    }

    private fun upsertStopExpense(tripId: String, stopId: String, title: String, amount: Long, date: String, note: String) {
        val previous = expenseDao.findForStop(tripId, stopId)
        val saved = if (previous == null) ExpenseItem(title, amount, date, stopId = stopId, note = note)
            else RoomMappers.toDomain(previous).copy(
                title = title.ifBlank { previous.title }, amount = amount,
                date = date.ifBlank { previous.date }, note = note
            )
        val position = previous?.position ?: (expenseDao.maxPosition(tripId) + 1)
        expenseDao.upsert(RoomMappers.toEntity(tripId, saved, position))
    }

    fun removeExpense(tripId: String, id: String) {
        if (id.isNotBlank()) withHistory { expenseDao.deleteById(tripId, id) }
    }

    fun removeExpensesForStop(tripId: String, stopId: String) {
        if (stopId.isNotBlank()) withHistory { expenseDao.deleteForStop(tripId, stopId) }
    }

    fun visitedIds(tripId: String): Set<String> = withHistory { visitDao.getVisitedStopIds(tripId).toSet() }

    fun visitDates(tripId: String): Map<String, String?> = withHistory {
        visitDao.getForTrip(tripId).associate { it.stopId to it.visitedDate }
    }

    fun visitedDate(tripId: String, stopId: String): String? = withHistory {
        visitDao.getVisitedDate(tripId, stopId)?.takeIf { TripDates.parse(it) != null }
    }

    fun visitCount(tripId: String): Int = withHistory { visitDao.countForTrip(tripId) }

    fun markVisited(tripId: String, stopId: String, visited: Boolean, date: String?) {
        if (visited && date != null) require(TripDates.parse(date) != null) { "Ngày ghé thăm không hợp lệ: $date" }
        withHistory {
            if (!visited) visitDao.delete(tripId, stopId)
            else database.runInTransaction {
                val recorded = date
                    ?: visitDao.getVisitedDate(tripId, stopId)?.takeIf { TripDates.parse(it) != null }
                    ?: TripHistoryData.today()
                visitDao.upsert(TripVisitEntity(tripId, stopId, recorded))
            }
        }
    }

    /** Xác nhận tham quan và tùy chọn ghi khoản chi trong một giao dịch. */
    fun recordVisit(tripId: String, stopId: String, visitDate: String, expense: ExpenseItem? = null) {
        require(TripDates.parse(visitDate) != null) { "Ngày ghé thăm không hợp lệ: $visitDate" }
        require(stopId.isNotBlank()) { "ID điểm dừng không được để trống." }
        require(expense == null || expense.amount in 0L..MAX_AMOUNT) { "Số tiền không hợp lệ." }
        withHistory {
            database.runInTransaction {
                if (expense != null) {
                    upsertStopExpense(tripId, stopId, expense.title, expense.amount, expense.date, expense.note)
                }
                visitDao.upsert(TripVisitEntity(tripId, stopId, visitDate))
            }
        }
    }

    private fun <T> withHistory(block: () -> T): T = runOnIo {
        legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.TRIP_HISTORY)
        block()
    }

    private fun ensureImported() {
        legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.TRIPS)
    }

    internal fun <T> runOnIo(block: () -> T): T {
        if (inIoThread.get() == true) return block()
        return ioExecutor.submit(Callable {
            inIoThread.set(true)
            try {
                block()
            } finally {
                inIoThread.set(false)
            }
        }).get()
    }

    companion object {
        private val inIoThread = ThreadLocal<Boolean>()
        private val fallbackExecutor: ExecutorService by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "travelmate-io-fallback").apply { isDaemon = true }
            }
        }

        fun from(context: Context): TripRepository {
            val app = context.applicationContext as? TravelMateApplication
            return app?.container?.tripRepository ?: TripRepository(context.applicationContext)
        }

        private fun resolveDatabase(appContext: Context): TravelMateDatabase =
            (appContext as? TravelMateApplication)?.container?.database
                ?: TravelMateDatabase.getInstance(appContext)

        private fun resolveImporter(appContext: Context): LegacyPreferencesImporter =
            (appContext as? TravelMateApplication)?.container?.legacyImporter
                ?: LegacyPreferencesImporter(appContext, TravelMateDatabase.getInstance(appContext))

        private fun resolveExecutor(appContext: Context): ExecutorService =
            (appContext as? TravelMateApplication)?.container?.ioExecutor ?: fallbackExecutor
    }
}
