package com.example.travelmate.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.TripVisitEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.local.preferences.MAX_AMOUNT
import com.example.travelmate.data.local.preferences.TripStore
import com.example.travelmate.data.local.seed.TripSamples
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.data.remote.TripRemoteGateway.RemoteResult
import com.example.travelmate.data.remote.TripRemoteGateway.ServerTripBundle
import com.example.travelmate.domain.model.ExpenseItem
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TravelPlace
import com.example.travelmate.domain.model.TripStop
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.ui.trip.TripImages
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Nguồn dữ liệu chính của chuyến đi, điểm dừng và chi phí.
 * - Phiên Firebase: máy chủ ASP.NET Core là nguồn chân lý duy nhất; Room theo từng UID chỉ lưu bản sao đã đồng bộ.
 * - Phiên Khách / Demo: giữ nguyên toàn bộ thao tác Room cục bộ và dữ liệu mẫu như trước.
 */
class TripRepository internal constructor(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val ioExecutor: ExecutorService,
    private val scopeKey: String? = null,
    private val networkExecutor: ExecutorService = fallbackNetworkExecutor,
    private val remoteGateway: TripRemoteGateway? = null,
    private val firebaseSession: FirebaseSession? = null,
    private val deliverOnMain: (() -> Unit) -> Unit = { action -> mainHandler.post(action) }
) {
    constructor(
        context: Context,
        database: TravelMateDatabase,
        legacyImporter: LegacyPreferencesImporter,
        ioExecutor: ExecutorService,
        scopeKey: String? = null
    ) : this(
        context = context,
        database = database,
        legacyImporter = legacyImporter,
        ioExecutor = ioExecutor,
        scopeKey = scopeKey,
        networkExecutor = fallbackNetworkExecutor,
        remoteGateway = null,
        firebaseSession = null
    )

    constructor(context: Context) : this(
        context = context.applicationContext,
        database = resolveDatabase(context.applicationContext),
        legacyImporter = resolveImporter(context.applicationContext),
        ioExecutor = resolveExecutor(context.applicationContext)
    )

    private val appContext = context.applicationContext
    private val tripDao = database.tripDao()
    private val expenseDao by lazy { database.tripExpenseDao() }
    private val visitDao by lazy { database.tripVisitDao() }

    private val mediaPrefs: SharedPreferences by lazy {
        val suffix = scopeKey?.takeIf { it.isNotBlank() } ?: "default"
        appContext.getSharedPreferences("travelmate_trip_media_$suffix", Context.MODE_PRIVATE)
    }
    private val mediaLock = Any()
    private var mediaLoaded = false
    private val tripCoverUrls = HashMap<String, String>()
    private val stopImageUrls = HashMap<String, MutableMap<String, String>>()

    data class Dashboard(
        val trips: List<ManualTrip>,
        val upcoming: List<ManualTrip>,
        val past: List<ManualTrip>,
        val planning: List<ManualTrip>,
        val saved: List<TravelPlace>
    )

    data class TripDetailSnapshot(
        val trip: ManualTrip,
        val expenses: List<ExpenseItem>
    )

    sealed interface RemoteOpResult<out T> {
        data class Success<T>(val data: T) : RemoteOpResult<T>
        data class Error(
            val message: String,
            val isUnauthorized: Boolean = false,
            val isNotFound: Boolean = false
        ) : RemoteOpResult<Nothing>
    }

    data class AddStopResult(
        val status: AddStopStatus,
        val trip: ManualTrip? = null,
        val errorMessage: String? = null
    )

    enum class AddStopStatus { ADDED, DUPLICATE, MISSING, PAST, INVALID }

    internal val storageScopeKey: String? get() = scopeKey

    fun isFirebaseSessionActive(): Boolean = currentFirebaseUid() != null

    internal fun isScopeCurrent(): Boolean {
        val identity = activeSession()?.activeIdentity() ?: FirebaseSession.Identity.SignedOut
        return TripScope.matches(scopeKey, identity)
    }

    private fun isSessionValid(expectedUid: String?): Boolean =
        currentFirebaseUid() == expectedUid && isScopeCurrent()

    private fun activeSession(): FirebaseSession? =
        firebaseSession ?: (appContext as? TravelMateApplication)?.container?.firebaseSession

    private fun currentFirebaseUid(): String? = activeSession()?.currentUid()

    private fun activeGateway(): TripRemoteGateway? {
        if (remoteGateway != null) return remoteGateway
        val app = appContext as? TravelMateApplication ?: return null
        return TripRemoteGateway(
            apiClient = app.container.apiClient,
            firebaseSession = app.container.firebaseSession,
            resolveDrawableRes = { name ->
                appContext.resources.getIdentifier(name, "drawable", appContext.packageName)
            },
            resolveDrawableName = { resId ->
                if (resId == 0) null else runCatching { appContext.resources.getResourceEntryName(resId) }.getOrNull()
            }
        )
    }

    // ─── Đọc đồng bộ từ Room theo phạm vi hiện tại (không gọi mạng trên runOnIo) ─────────

    fun allTrips(): List<ManualTrip> {
        if (!isScopeCurrent()) return emptyList()
        return runOnIo {
            if (!isScopeCurrent()) return@runOnIo emptyList()
            ensureImported()
            tripDao.getAllWithStops().map { attachMediaUrls(RoomMappers.toDomain(appContext, it)) }
        }
    }

    fun findTrip(id: String): ManualTrip? {
        if (id.isBlank() || !isScopeCurrent()) return null
        return runOnIo {
            if (!isScopeCurrent()) return@runOnIo null
            ensureImported()
            tripDao.findWithStops(id)?.let { attachMediaUrls(RoomMappers.toDomain(appContext, it)) }
        }
    }

    /** Tìm chuyến đi theo ID: phiên Firebase chỉ đọc bản đã đồng bộ từ máy chủ; phiên khách/demo cho phép fallback mẫu. */
    fun resolveTrip(id: String): ManualTrip? {
        if (id.isBlank() || !isScopeCurrent()) return null
        return runOnIo {
            if (!isScopeCurrent()) return@runOnIo null
            ensureImported()
            tripDao.findWithStops(id)?.let { return@runOnIo attachMediaUrls(RoomMappers.toDomain(appContext, it)) }
            if (isFirebaseSessionActive()) return@runOnIo null
            if (tripDao.isDeleted(id)) return@runOnIo null
            TripSamples.find(id)
        }
    }

    fun deletedTripIds(): Set<String> {
        if (!isScopeCurrent()) return emptySet()
        return runOnIo {
            if (!isScopeCurrent() || isFirebaseSessionActive()) return@runOnIo emptySet()
            ensureImported()
            tripDao.getDeletedTripIds().toSet()
        }
    }

    fun storedTripIds(): Set<String> {
        if (!isScopeCurrent()) return emptySet()
        return runOnIo {
            if (!isScopeCurrent()) return@runOnIo emptySet()
            ensureImported()
            tripDao.getAllIds().toSet()
        }
    }

    fun allIncludingDefaults(): List<ManualTrip> {
        if (!isScopeCurrent()) return emptyList()
        return runOnIo {
            if (!isScopeCurrent()) return@runOnIo emptyList()
            ensureImported()
            val saved = tripDao.getAllWithStops().map { attachMediaUrls(RoomMappers.toDomain(appContext, it)) }
            if (isFirebaseSessionActive()) return@runOnIo saved
            val savedIds = saved.map { it.id }.toSet()
            val deletedIds = tripDao.getDeletedTripIds().toSet()
            val defaults = listOf(TripSamples.planningTrip) + TripSamples.pastSamples
            saved + defaults.filter { it.id !in savedIds && it.id !in deletedIds }
        }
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

    // ─── Ghi đồng bộ (chỉ áp dụng cho Khách / Demo; phiên Firebase dùng *Async) ────────────

    fun saveTrip(trip: ManualTrip): Boolean {
        if (!isScopeCurrent() || isFirebaseSessionActive()) return false
        if (TripStore.validationError(trip) != null) return false
        return runOnIo {
            runCatching {
                if (!isScopeCurrent() || isFirebaseSessionActive()) return@runCatching false
                ensureImported()
                database.runInTransaction {
                    val sortOrder = tripDao.findSortOrder(trip.id) ?: ((tripDao.minSortOrder() ?: 0L) - 1L)
                    val (tripEntity, stopEntities) = RoomMappers.toEntity(appContext, trip, sortOrder)
                    tripDao.saveTripWithStops(tripEntity, stopEntities.distinctBy { it.id })
                }
                updateMediaCacheForTrip(trip)
                true
            }.getOrDefault(false)
        }
    }

    fun deleteTrip(id: String): Boolean {
        if (!isScopeCurrent() || isFirebaseSessionActive()) return false
        if (id.isBlank()) return false
        return runOnIo {
            runCatching {
                if (!isScopeCurrent() || isFirebaseSessionActive()) return@runCatching false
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
                if (deleted) removeMediaCacheForTrip(id)
                deleted
            }.getOrDefault(false)
        }
    }

    fun endEarly(id: String): Boolean {
        if (!isScopeCurrent() || isFirebaseSessionActive()) return false
        return runOnIo {
            runCatching {
                if (!isScopeCurrent() || isFirebaseSessionActive()) return@runCatching false
                val trip = findTrip(id) ?: return@runCatching false
                val today = TripDates.iso(Calendar.getInstance())
                if (TripLifecycle.completionError(trip, today) != null) return@runCatching false
                saveTrip(trip.copy(endedOn = today))
            }.getOrDefault(false)
        }
    }

    fun addStop(tripId: String, stop: TripStop, alreadyInTrip: (ManualTrip) -> Boolean): AddStopStatus {
        if (!isScopeCurrent() || isFirebaseSessionActive()) return AddStopStatus.INVALID
        return runOnIo {
            runCatching {
                if (!isScopeCurrent() || isFirebaseSessionActive()) return@runCatching AddStopStatus.INVALID
                ensureImported()
                var status = AddStopStatus.INVALID
                database.runInTransaction {
                    val trip = tripDao.findWithStops(tripId)?.let { attachMediaUrls(RoomMappers.toDomain(appContext, it)) }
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
                    updateMediaCacheForTrip(updated)
                    status = AddStopStatus.ADDED
                }
                status
            }.getOrDefault(AddStopStatus.INVALID)
        }
    }

    fun expenses(tripId: String): List<ExpenseItem> {
        if (!isScopeCurrent()) return emptyList()
        return withHistory {
            if (!isScopeCurrent()) emptyList() else expenseDao.getForTrip(tripId).map(RoomMappers::toDomain)
        }
    }

    fun expenseForStop(tripId: String, stopId: String): ExpenseItem? =
        if (stopId.isBlank() || !isScopeCurrent()) null else withHistory {
            if (!isScopeCurrent()) null else expenseDao.findForStop(tripId, stopId)?.let(RoomMappers::toDomain)
        }

    fun saveExpense(tripId: String, item: ExpenseItem) {
        if (!isScopeCurrent() || isFirebaseSessionActive()) return
        require(item.amount in 0L..MAX_AMOUNT) { "Số tiền phải nằm trong khoảng từ 0 đến $MAX_AMOUNT." }
        require(item.stopId == null || item.stopId.isNotBlank()) { "ID điểm dừng không được để trống." }
        withHistory {
            if (!isScopeCurrent() || isFirebaseSessionActive()) return@withHistory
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
        if (!isScopeCurrent() || isFirebaseSessionActive()) return
        require(stopId.isNotBlank()) { "ID điểm dừng không được để trống." }
        require(amount in 0L..MAX_AMOUNT) { "Số tiền phải nằm trong khoảng từ 0 đến $MAX_AMOUNT." }
        withHistory {
            if (!isScopeCurrent() || isFirebaseSessionActive()) return@withHistory
            database.runInTransaction { upsertStopExpenseLocal(tripId, stopId, title, amount, date, note) }
        }
    }

    private fun upsertStopExpenseLocal(tripId: String, stopId: String, title: String, amount: Long, date: String, note: String) {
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
        if (!isScopeCurrent() || isFirebaseSessionActive()) return
        if (id.isNotBlank()) withHistory {
            if (isScopeCurrent() && !isFirebaseSessionActive()) expenseDao.deleteById(tripId, id)
        }
    }

    fun removeExpensesForStop(tripId: String, stopId: String) {
        if (!isScopeCurrent() || isFirebaseSessionActive()) return
        if (stopId.isNotBlank()) withHistory {
            if (isScopeCurrent() && !isFirebaseSessionActive()) expenseDao.deleteForStop(tripId, stopId)
        }
    }

    fun visitedIds(tripId: String): Set<String> {
        if (!isScopeCurrent()) return emptySet()
        return withHistory { if (!isScopeCurrent()) emptySet() else visitDao.getVisitedStopIds(tripId).toSet() }
    }

    fun visitDates(tripId: String): Map<String, String?> {
        if (!isScopeCurrent()) return emptyMap()
        return withHistory {
            if (!isScopeCurrent()) emptyMap() else visitDao.getForTrip(tripId).associate { it.stopId to it.visitedDate }
        }
    }

    fun visitedDate(tripId: String, stopId: String): String? {
        if (!isScopeCurrent()) return null
        return withHistory {
            if (!isScopeCurrent()) null else visitDao.getVisitedDate(tripId, stopId)?.takeIf { TripDates.parse(it) != null }
        }
    }

    fun visitCount(tripId: String): Int {
        if (!isScopeCurrent()) return 0
        return withHistory { if (!isScopeCurrent()) 0 else visitDao.countForTrip(tripId) }
    }

    fun markVisited(tripId: String, stopId: String, visited: Boolean, date: String?) {
        if (!isScopeCurrent()) return
        if (visited && date != null) require(TripDates.parse(date) != null) { "Ngày ghé thăm không hợp lệ: $date" }
        withHistory {
            if (!isScopeCurrent()) return@withHistory
            if (!visited) visitDao.delete(tripId, stopId)
            else database.runInTransaction {
                val recorded = date
                    ?: visitDao.getVisitedDate(tripId, stopId)?.takeIf { TripDates.parse(it) != null }
                    ?: TripHistoryData.today()
                visitDao.upsert(TripVisitEntity(tripId, stopId, recorded))
            }
        }
    }

    /** Xác nhận tham quan cục bộ (Khách / Demo). Phiên Firebase dùng [recordVisitAsync]. */
    fun recordVisit(tripId: String, stopId: String, visitDate: String, expense: ExpenseItem? = null) {
        if (!isScopeCurrent()) return
        if (isFirebaseSessionActive() && expense != null) return
        require(TripDates.parse(visitDate) != null) { "Ngày ghé thăm không hợp lệ: $visitDate" }
        require(stopId.isNotBlank()) { "ID điểm dừng không được để trống." }
        require(expense == null || expense.amount in 0L..MAX_AMOUNT) { "Số tiền không hợp lệ." }
        withHistory {
            if (!isScopeCurrent()) return@withHistory
            if (isFirebaseSessionActive() && expense != null) return@withHistory
            database.runInTransaction {
                if (expense != null) {
                    upsertStopExpenseLocal(tripId, stopId, expense.title, expense.amount, expense.date, expense.note)
                }
                visitDao.upsert(TripVisitEntity(tripId, stopId, visitDate))
            }
        }
    }

    // ─── Thao tác bất đồng bộ chuẩn máy chủ (dùng chung cho mọi màn hình Trips) ──────────

    fun refreshTripsAsync(onResult: (RemoteOpResult<List<ManualTrip>>) -> Unit) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                val trips = allIncludingDefaults()
                deliverIfSameSession(null) { onResult(RemoteOpResult.Success(trips)) }
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            when (val result = gateway.fetchAllTrips(expectedUid)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorAllBundlesToRoom(expectedUid, result.value)
                    val trips = result.value.map { it.trip }
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(trips)) }
                }
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(result.message, result.isUnauthorized, result.isNotFound))
                    }
                }
            }
        }
    }

    fun loadTripDetailAsync(tripId: String, onResult: (RemoteOpResult<TripDetailSnapshot>) -> Unit) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        if (tripId.isBlank()) {
            deliverOnMain { onResult(RemoteOpResult.Error("Không tìm thấy chuyến đi.", isNotFound = true)) }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                val trip = resolveTrip(tripId)
                val response = if (trip != null) {
                    RemoteOpResult.Success(TripDetailSnapshot(trip, expenses(tripId)))
                } else {
                    RemoteOpResult.Error("Không tìm thấy chuyến đi.", isNotFound = true)
                }
                deliverIfSameSession(null) { onResult(response) }
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            when (val result = gateway.fetchTripDetail(expectedUid, tripId)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorBundleToRoom(expectedUid, result.value)
                    val snapshot = TripDetailSnapshot(result.value.trip, result.value.expenses)
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(snapshot)) }
                }
                is RemoteResult.Error -> {
                    if (result.isNotFound && isSessionValid(expectedUid)) {
                        removeLocalTripMirror(expectedUid, tripId)
                    }
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(result.message, result.isUnauthorized, result.isNotFound))
                    }
                }
            }
        }
    }

    fun saveTripAsync(
        trip: ManualTrip,
        isNew: Boolean,
        baseTrip: ManualTrip? = null,
        onResult: (RemoteOpResult<ManualTrip>) -> Unit
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        val validationError = TripStore.validationError(trip)
        if (validationError != null) {
            deliverOnMain { onResult(RemoteOpResult.Error(validationError)) }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                val ok = saveTrip(trip)
                val response = if (ok) RemoteOpResult.Success(trip)
                else RemoteOpResult.Error("Không thể lưu chuyến đi. Vui lòng thử lại.")
                deliverIfSameSession(null) { onResult(response) }
            }
            return
        }
        val normalizedTrip = normalizeTripForServer(trip)
        val normalizedBase = baseTrip?.let(::normalizeTripForServer)
        if (!isNew && normalizedBase == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Thiếu bản gốc của chuyến đi. Vui lòng tải lại trước khi lưu."))
            }
            return
        }
        if (!isNew && (!TripRemoteGateway.isValidUuid(normalizedTrip.id) || normalizedBase?.id != normalizedTrip.id)) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Không tìm thấy chuyến đi.", isNotFound = true))
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            val remoteResult = if (isNew) {
                gateway.createTrip(expectedUid, normalizedTrip, expenses = emptyList())
            } else {
                when (val detailResult = gateway.fetchTripDetail(expectedUid, normalizedTrip.id)) {
                    is RemoteResult.Success -> {
                        val merged = TripEditMerge.apply(normalizedBase!!, normalizedTrip, detailResult.value.trip)
                        if (merged == null) {
                            deliverIfSameSession(expectedUid) {
                                onResult(RemoteOpResult.Error("Chuyến đi đã thay đổi trên máy chủ. Vui lòng tải lại trước khi lưu."))
                            }
                            return@execute
                        }
                        val tripToSend = normalizeTripForServer(merged)
                        val preservedExpenses = TripEditMerge.preserveExpenses(detailResult.value.expenses, tripToSend.stops)
                        gateway.updateTrip(expectedUid, tripToSend.id, tripToSend, preservedExpenses)
                    }
                    is RemoteResult.Error -> detailResult
                }
            }
            when (remoteResult) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorBundleToRoom(expectedUid, remoteResult.value)
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(remoteResult.value.trip)) }
                }
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(remoteResult.message, remoteResult.isUnauthorized, remoteResult.isNotFound))
                    }
                }
            }
        }
    }

    fun renameTripAsync(
        tripId: String,
        newName: String,
        onResult: (RemoteOpResult<ManualTrip>) -> Unit
    ) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            deliverOnMain { onResult(RemoteOpResult.Error("Vui lòng nhập tên chuyến đi.")) }
            return
        }
        if (trimmed.length > 120) {
            deliverOnMain { onResult(RemoteOpResult.Error("Tên chuyến đi tối đa 120 ký tự.")) }
            return
        }
        patchTripAsync(tripId, onResult) { current -> current.copy(name = trimmed) }
    }

    fun updateBudgetAsync(
        tripId: String,
        newBudget: Long,
        onResult: (RemoteOpResult<ManualTrip>) -> Unit
    ) {
        if (newBudget <= 0L || newBudget > MAX_AMOUNT) {
            deliverOnMain { onResult(RemoteOpResult.Error("Vui lòng nhập ngân sách hợp lệ.")) }
            return
        }
        patchTripAsync(tripId, onResult) { current -> current.copy(budget = newBudget) }
    }

    private fun patchTripAsync(
        tripId: String,
        onResult: (RemoteOpResult<ManualTrip>) -> Unit,
        transform: (ManualTrip) -> ManualTrip
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        if (tripId.isBlank()) {
            deliverOnMain { onResult(RemoteOpResult.Error("Không tìm thấy chuyến đi.", isNotFound = true)) }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                val current = findTrip(tripId)
                if (current == null) {
                    deliverIfSameSession(null) {
                        onResult(RemoteOpResult.Error("Không tìm thấy chuyến đi.", isNotFound = true))
                    }
                    return@execute
                }
                val updated = normalizeTripForServer(transform(current))
                val validationError = TripStore.validationError(updated)
                if (validationError != null) {
                    deliverIfSameSession(null) { onResult(RemoteOpResult.Error(validationError)) }
                    return@execute
                }
                val ok = saveTrip(updated)
                val response = if (ok) RemoteOpResult.Success(updated)
                else RemoteOpResult.Error("Không thể cập nhật chuyến đi.")
                deliverIfSameSession(null) { onResult(response) }
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            val detail = when (val fetched = gateway.fetchTripDetail(expectedUid, tripId)) {
                is RemoteResult.Success -> fetched.value
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(fetched.message, fetched.isUnauthorized, fetched.isNotFound))
                    }
                    return@execute
                }
            }
            val updated = normalizeTripForServer(transform(detail.trip))
            val validationError = TripStore.validationError(updated)
            if (validationError != null) {
                deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Error(validationError)) }
                return@execute
            }
            when (val saved = gateway.updateTrip(expectedUid, tripId, updated, detail.expenses)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorBundleToRoom(expectedUid, saved.value)
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(saved.value.trip)) }
                }
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(saved.message, saved.isUnauthorized, saved.isNotFound))
                    }
                }
            }
        }
    }

    fun deleteTripAsync(tripId: String, onResult: (RemoteOpResult<Unit>) -> Unit) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        if (tripId.isBlank()) {
            deliverOnMain { onResult(RemoteOpResult.Error("Không tìm thấy chuyến đi.", isNotFound = true)) }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                val ok = deleteTrip(tripId)
                val response = if (ok) RemoteOpResult.Success(Unit)
                else RemoteOpResult.Error("Không thể xóa chuyến đi.")
                deliverIfSameSession(null) { onResult(response) }
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            when (val result = gateway.deleteTrip(expectedUid, tripId)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    removeLocalTripMirror(expectedUid, tripId)
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(Unit)) }
                }
                is RemoteResult.Error -> {
                    if (result.isNotFound && isSessionValid(expectedUid)) {
                        removeLocalTripMirror(expectedUid, tripId)
                    }
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(result.message, result.isUnauthorized, result.isNotFound))
                    }
                }
            }
        }
    }

    fun endEarlyAsync(tripId: String, onResult: (RemoteOpResult<ManualTrip>) -> Unit) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                val ok = endEarly(tripId)
                val updated = if (ok) findTrip(tripId) else null
                val response = if (updated != null) RemoteOpResult.Success(updated)
                else RemoteOpResult.Error("Không thể kết thúc chuyến đi. Vui lòng kiểm tra ngày và thử lại.")
                deliverIfSameSession(null) { onResult(response) }
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            val detail = when (val fetched = gateway.fetchTripDetail(expectedUid, tripId)) {
                is RemoteResult.Success -> fetched.value
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(fetched.message, fetched.isUnauthorized, fetched.isNotFound))
                    }
                    return@execute
                }
            }
            val today = TripDates.iso(Calendar.getInstance())
            val completionError = TripLifecycle.completionError(detail.trip, today)
            if (completionError != null) {
                deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Error(completionError)) }
                return@execute
            }
            val updatedTrip = normalizeTripForServer(detail.trip.copy(endedOn = today))
            when (val updated = gateway.updateTrip(expectedUid, tripId, updatedTrip, detail.expenses)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorBundleToRoom(expectedUid, updated.value)
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(updated.value.trip)) }
                }
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(updated.message, updated.isUnauthorized, updated.isNotFound))
                    }
                }
            }
        }
    }

    fun addStopAsync(
        tripId: String,
        stop: TripStop,
        alreadyInTrip: (ManualTrip) -> Boolean,
        onResult: (AddStopResult) -> Unit
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(AddStopResult(AddStopStatus.INVALID, errorMessage = "Phiên đăng nhập đã thay đổi. Vui lòng tải lại."))
            }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                val status = addStop(tripId, stop, alreadyInTrip)
                val trip = if (status == AddStopStatus.ADDED) findTrip(tripId) else null
                deliverIfSameSession(null) { onResult(AddStopResult(status, trip)) }
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(AddStopResult(AddStopStatus.INVALID, errorMessage = "Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            val detail = when (val fetched = gateway.fetchTripDetail(expectedUid, tripId)) {
                is RemoteResult.Success -> fetched.value
                is RemoteResult.Error -> {
                    val status = if (fetched.isNotFound) AddStopStatus.MISSING else AddStopStatus.INVALID
                    deliverIfSameSession(expectedUid) {
                        onResult(AddStopResult(status, errorMessage = fetched.message))
                    }
                    return@execute
                }
            }
            val currentTrip = detail.trip
            val today = TripDates.iso(Calendar.getInstance())
            if (TripLifecycle.isPast(currentTrip, today)) {
                deliverIfSameSession(expectedUid) { onResult(AddStopResult(AddStopStatus.PAST)) }
                return@execute
            }
            if (alreadyInTrip(currentTrip)) {
                deliverIfSameSession(expectedUid) { onResult(AddStopResult(AddStopStatus.DUPLICATE)) }
                return@execute
            }
            if (stop.day !in 0 until TripDates.days(currentTrip.startDate, currentTrip.endDate)) {
                deliverIfSameSession(expectedUid) { onResult(AddStopResult(AddStopStatus.INVALID)) }
                return@execute
            }
            val normalizedStop = normalizeStopForServer(stop)
            val updatedTrip = normalizeTripForServer(currentTrip.copy(stops = currentTrip.stops + normalizedStop))
            val validationError = TripStore.validationError(updatedTrip)
            if (validationError != null) {
                deliverIfSameSession(expectedUid) {
                    onResult(AddStopResult(AddStopStatus.INVALID, errorMessage = validationError))
                }
                return@execute
            }
            when (val updated = gateway.updateTrip(expectedUid, tripId, updatedTrip, detail.expenses)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorBundleToRoom(expectedUid, updated.value)
                    deliverIfSameSession(expectedUid) {
                        onResult(AddStopResult(AddStopStatus.ADDED, trip = updated.value.trip))
                    }
                }
                is RemoteResult.Error -> {
                    val status = if (updated.isNotFound) AddStopStatus.MISSING else AddStopStatus.INVALID
                    deliverIfSameSession(expectedUid) {
                        onResult(AddStopResult(status, errorMessage = updated.message))
                    }
                }
            }
        }
    }

    fun saveExpenseAsync(
        tripId: String,
        item: ExpenseItem,
        onResult: (RemoteOpResult<List<ExpenseItem>>) -> Unit
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        if (item.amount !in 0L..MAX_AMOUNT) {
            deliverOnMain { onResult(RemoteOpResult.Error("Số tiền phải nằm trong khoảng từ 0 đến $MAX_AMOUNT.")) }
            return
        }
        if (item.stopId != null && item.stopId.isBlank()) {
            deliverOnMain { onResult(RemoteOpResult.Error("ID điểm dừng không được để trống.")) }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                saveExpense(tripId, item)
                val list = expenses(tripId)
                deliverIfSameSession(null) { onResult(RemoteOpResult.Success(list)) }
            }
            return
        }
        mutateRemoteExpenses(expectedUid, tripId, onResult) { _, currentExpenses ->
            reconcileExpenseUpsert(currentExpenses, item)
        }
    }

    fun removeExpenseAsync(
        tripId: String,
        expenseId: String,
        onResult: (RemoteOpResult<List<ExpenseItem>>) -> Unit
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        if (expenseId.isBlank()) {
            deliverOnMain { onResult(RemoteOpResult.Error("Không tìm thấy khoản chi.")) }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                removeExpense(tripId, expenseId)
                val list = expenses(tripId)
                deliverIfSameSession(null) { onResult(RemoteOpResult.Success(list)) }
            }
            return
        }
        mutateRemoteExpenses(expectedUid, tripId, onResult) { _, currentExpenses ->
            currentExpenses.filterNot { it.id == expenseId }
        }
    }

    fun recordVisitAsync(
        tripId: String,
        stopId: String,
        visitDate: String,
        expense: ExpenseItem?,
        onResult: (RemoteOpResult<Unit>) -> Unit
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        if (TripDates.parse(visitDate) == null) {
            deliverOnMain { onResult(RemoteOpResult.Error("Ngày ghé thăm không hợp lệ.")) }
            return
        }
        if (stopId.isBlank()) {
            deliverOnMain { onResult(RemoteOpResult.Error("ID điểm dừng không được để trống.")) }
            return
        }
        if (expense != null && expense.amount !in 0L..MAX_AMOUNT) {
            deliverOnMain { onResult(RemoteOpResult.Error("Số tiền không hợp lệ.")) }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            executeLocal execute@{
                if (!isSessionValid(null)) return@execute
                recordVisit(tripId, stopId, visitDate, expense)
                deliverIfSameSession(null) { onResult(RemoteOpResult.Success(Unit)) }
            }
            return
        }
        if (expense == null) {
            executeLocal execute@{
                if (!isSessionValid(expectedUid)) return@execute
                val trip = tripDao.findWithStops(tripId)?.let { attachMediaUrls(RoomMappers.toDomain(appContext, it)) }
                if (trip == null || trip.stops.none { it.id == stopId }) {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error("Địa điểm không còn trong chuyến đi.", isNotFound = true))
                    }
                    return@execute
                }
                visitDao.upsert(TripVisitEntity(tripId, stopId, visitDate))
                deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(Unit)) }
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            val detail = when (val fetched = gateway.fetchTripDetail(expectedUid, tripId)) {
                is RemoteResult.Success -> fetched.value
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(fetched.message, fetched.isUnauthorized, fetched.isNotFound))
                    }
                    return@execute
                }
            }
            if (detail.trip.stops.none { it.id == stopId }) {
                deliverIfSameSession(expectedUid) {
                    onResult(RemoteOpResult.Error("Địa điểm không còn trong chuyến đi.", isNotFound = true))
                }
                return@execute
            }
            val nextExpenses = reconcileExpenseUpsert(detail.expenses, expense.copy(stopId = stopId))
            when (val updated = gateway.updateTrip(expectedUid, tripId, normalizeTripForServer(detail.trip), nextExpenses)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorBundleToRoomWithVisit(expectedUid, updated.value, stopId, visitDate)
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(Unit)) }
                }
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(updated.message, updated.isUnauthorized, updated.isNotFound))
                    }
                }
            }
        }
    }

    fun setVisitedAsync(
        tripId: String,
        stopId: String,
        visited: Boolean,
        visitDate: String?,
        onResult: (RemoteOpResult<Unit>) -> Unit
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        if (stopId.isBlank()) {
            deliverOnMain { onResult(RemoteOpResult.Error("ID điểm dừng không được để trống.")) }
            return
        }
        if (visited && visitDate != null && TripDates.parse(visitDate) == null) {
            deliverOnMain { onResult(RemoteOpResult.Error("Ngày ghé thăm không hợp lệ.")) }
            return
        }
        val expectedUid = currentFirebaseUid()
        executeLocal execute@{
            if (!isSessionValid(expectedUid)) return@execute
            val trip = resolveTrip(tripId)
            if (trip == null || trip.stops.none { it.id == stopId }) {
                deliverIfSameSession(expectedUid) {
                    onResult(RemoteOpResult.Error("Địa điểm không còn trong lịch trình.", isNotFound = true))
                }
                return@execute
            }
            markVisited(tripId, stopId, visited, visitDate)
            deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(Unit)) }
        }
    }

    fun uploadImageAsync(
        folder: String,
        uri: Uri,
        onResult: (RemoteOpResult<String>) -> Unit
    ) {
        if (!isScopeCurrent()) {
            deliverOnMain {
                onResult(RemoteOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng tải lại.", isUnauthorized = true))
            }
            return
        }
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null) {
            deliverOnMain {
                onResult(
                    RemoteOpResult.Error(
                        "Vui lòng đăng nhập bằng tài khoản để tải ảnh lên.",
                        isUnauthorized = true
                    )
                )
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            val prepared = try {
                TripImages.prepareUploadFile(appContext, uri)
            } catch (e: Exception) {
                deliverIfSameSession(expectedUid) {
                    onResult(RemoteOpResult.Error(e.message ?: "Không thể chuẩn bị tệp ảnh đã chọn."))
                }
                return@execute
            }
            try {
                when (val result = gateway.uploadImage(expectedUid, folder, prepared.toMultipartFile())) {
                    is RemoteResult.Success -> {
                        if (!isSessionValid(expectedUid)) return@execute
                        deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(result.value.url)) }
                    }
                    is RemoteResult.Error -> {
                        deliverIfSameSession(expectedUid) {
                            onResult(RemoteOpResult.Error(result.message, result.isUnauthorized, result.isNotFound))
                        }
                    }
                }
            } finally {
                prepared.cleanup()
            }
        }
    }

    private fun mutateRemoteExpenses(
        expectedUid: String,
        tripId: String,
        onResult: (RemoteOpResult<List<ExpenseItem>>) -> Unit,
        transform: (ManualTrip, List<ExpenseItem>) -> List<ExpenseItem>
    ) {
        val gateway = activeGateway()
        if (gateway == null) {
            deliverIfSameSession(expectedUid) {
                onResult(RemoteOpResult.Error("Chưa cấu hình kết nối máy chủ TravelMate."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) return@execute
            val detail = when (val fetched = gateway.fetchTripDetail(expectedUid, tripId)) {
                is RemoteResult.Success -> fetched.value
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(fetched.message, fetched.isUnauthorized, fetched.isNotFound))
                    }
                    return@execute
                }
            }
            val nextExpenses = transform(detail.trip, detail.expenses)
            when (val updated = gateway.updateTrip(expectedUid, tripId, normalizeTripForServer(detail.trip), nextExpenses)) {
                is RemoteResult.Success -> {
                    if (!isSessionValid(expectedUid)) return@execute
                    mirrorBundleToRoom(expectedUid, updated.value)
                    deliverIfSameSession(expectedUid) { onResult(RemoteOpResult.Success(updated.value.expenses)) }
                }
                is RemoteResult.Error -> {
                    deliverIfSameSession(expectedUid) {
                        onResult(RemoteOpResult.Error(updated.message, updated.isUnauthorized, updated.isNotFound))
                    }
                }
            }
        }
    }

    private fun reconcileExpenseUpsert(existing: List<ExpenseItem>, item: ExpenseItem): List<ExpenseItem> {
        val stopId = item.stopId?.takeIf { it.isNotBlank() }
        val matchIndex = if (stopId != null) {
            existing.indexOfFirst { it.stopId == stopId }.takeIf { it >= 0 }
                ?: existing.indexOfFirst { it.id == item.id }
        } else {
            existing.indexOfFirst { it.id == item.id }
        }
        val safeDate = normalizeExpenseDate(item.date)
        return if (matchIndex >= 0) {
            val previous = existing[matchIndex]
            val merged = item.copy(
                id = previous.id,
                title = item.title.trim().ifEmpty { previous.title },
                date = safeDate.ifBlank { previous.date },
                stopId = stopId ?: previous.stopId,
                note = item.note.trim()
            )
            existing.toMutableList().apply { set(matchIndex, merged) }
        } else {
            existing + item.copy(
                title = item.title.trim().ifEmpty { "Khoản chi" },
                date = safeDate.ifBlank { TripDates.label(TripHistoryData.today()) },
                stopId = stopId,
                note = item.note.trim()
            )
        }
    }

    private fun normalizeExpenseDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length == 10 && TripDates.parse(trimmed) != null) return trimmed
        if (trimmed.length == 10 && Regex("""\d{2}/\d{2}/\d{4}""").matches(trimmed)) return trimmed
        return TripDates.label(TripHistoryData.today())
    }

    private fun normalizeTripForServer(trip: ManualTrip): ManualTrip {
        val normalizedStops = trip.stops.map(::normalizeStopForServer)
        return trip.copy(
            name = trip.name.trim().ifEmpty { "Chuyến đi ${trip.destinationName.ifBlank { "mới" }}" },
            destinationId = trip.destinationId.trim(),
            destinationName = trip.destinationName.trim().ifEmpty { trip.destinationId.trim() },
            travelType = trip.travelType.trim().ifEmpty { "Tự túc" },
            pace = trip.pace.trim().ifEmpty { "Cân bằng" },
            interests = trip.interests.map { it.trim() }.filter { it.isNotEmpty() },
            coverImageUrl = trip.coverImageUrl?.trim()?.takeIf { it.isNotEmpty() },
            stops = normalizedStops
        )
    }

    private fun normalizeStopForServer(stop: TripStop): TripStop {
        val safeId = stop.id.trim().takeIf { TripRemoteGateway.isValidUuid(it) } ?: UUID.randomUUID().toString()
        val safeTime = stop.time.trim().takeIf { TripDates.validTime(it) } ?: "09:00"
        val resolvedImageName = stop.imageName?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (stop.image != 0) runCatching { appContext.resources.getResourceEntryName(stop.image) }.getOrNull() else null
        return stop.copy(
            id = safeId,
            title = stop.title.trim(),
            category = stop.category.trim().ifEmpty { "Hoạt động" },
            time = safeTime,
            description = stop.description.trim(),
            placeId = stop.placeId?.trim()?.takeIf { it.isNotEmpty() },
            imageName = resolvedImageName,
            imageUrl = stop.imageUrl?.trim()?.takeIf { it.isNotEmpty() }
        )
    }

    // ─── Đồng bộ bản sao Room cục bộ sau khi máy chủ xác nhận ─────────────────────────

    private fun mirrorAllBundlesToRoom(expectedUid: String, bundles: List<ServerTripBundle>) {
        runOnIo {
            if (!isSessionValid(expectedUid)) return@runOnIo
            database.runInTransaction {
                val activeIds = bundles.map { it.trip.id }.toSet()
                val existingIds = tripDao.getAllIds()
                existingIds.filterNot { it in activeIds }.forEach { staleId ->
                    tripDao.deleteTripById(staleId)
                    expenseDao.deleteForTrip(staleId)
                }
                bundles.forEachIndexed { index, bundle ->
                    val (tripEntity, stopEntities) = RoomMappers.toEntity(appContext, bundle.trip, index.toLong())
                    tripDao.saveTripWithStops(tripEntity, stopEntities.distinctBy { it.id })
                    val expenseEntities = bundle.expenses.mapIndexed { expIdx, item ->
                        RoomMappers.toEntity(bundle.trip.id, item, expIdx)
                    }
                    expenseDao.replaceForTrip(bundle.trip.id, expenseEntities)
                }
            }
            replaceMediaCache(bundles.map { it.trip })
        }
    }

    private fun mirrorBundleToRoom(expectedUid: String, bundle: ServerTripBundle) {
        runOnIo {
            if (!isSessionValid(expectedUid)) return@runOnIo
            database.runInTransaction {
                val sortOrder = tripDao.findSortOrder(bundle.trip.id) ?: ((tripDao.minSortOrder() ?: 0L) - 1L)
                val (tripEntity, stopEntities) = RoomMappers.toEntity(appContext, bundle.trip, sortOrder)
                tripDao.saveTripWithStops(tripEntity, stopEntities.distinctBy { it.id })
                val expenseEntities = bundle.expenses.mapIndexed { expIdx, item ->
                    RoomMappers.toEntity(bundle.trip.id, item, expIdx)
                }
                expenseDao.replaceForTrip(bundle.trip.id, expenseEntities)
            }
            updateMediaCacheForTrip(bundle.trip)
        }
    }

    private fun mirrorBundleToRoomWithVisit(expectedUid: String, bundle: ServerTripBundle, stopId: String, visitDate: String) {
        runOnIo {
            if (!isSessionValid(expectedUid)) return@runOnIo
            database.runInTransaction {
                val sortOrder = tripDao.findSortOrder(bundle.trip.id) ?: ((tripDao.minSortOrder() ?: 0L) - 1L)
                val (tripEntity, stopEntities) = RoomMappers.toEntity(appContext, bundle.trip, sortOrder)
                tripDao.saveTripWithStops(tripEntity, stopEntities.distinctBy { it.id })
                val expenseEntities = bundle.expenses.mapIndexed { expIdx, item ->
                    RoomMappers.toEntity(bundle.trip.id, item, expIdx)
                }
                expenseDao.replaceForTrip(bundle.trip.id, expenseEntities)
                visitDao.upsert(TripVisitEntity(bundle.trip.id, stopId, visitDate))
            }
            updateMediaCacheForTrip(bundle.trip)
        }
    }

    private fun removeLocalTripMirror(expectedUid: String, tripId: String) {
        runOnIo {
            if (!isSessionValid(expectedUid)) return@runOnIo
            database.runInTransaction {
                tripDao.deleteTripById(tripId)
                expenseDao.deleteForTrip(tripId)
            }
            removeMediaCacheForTrip(tripId)
        }
    }

    private fun ensureMediaLoadedLocked() {
        if (mediaLoaded) return
        mediaLoaded = true
        val raw = runCatching { mediaPrefs.getString(KEY_MEDIA_CACHE, null) }.getOrNull() ?: return
        runCatching {
            val root = JSONObject(raw)
            val covers = root.optJSONObject("covers")
            if (covers != null) {
                val keys = covers.keys()
                while (keys.hasNext()) {
                    val tid = keys.next()
                    val url = covers.optString(tid, "").trim()
                    if (url.isNotEmpty()) tripCoverUrls[tid] = url
                }
            }
            val stops = root.optJSONObject("stops")
            if (stops != null) {
                val tripKeys = stops.keys()
                while (tripKeys.hasNext()) {
                    val tid = tripKeys.next()
                    val stopObj = stops.optJSONObject(tid) ?: continue
                    val map = HashMap<String, String>()
                    val stopKeys = stopObj.keys()
                    while (stopKeys.hasNext()) {
                        val sid = stopKeys.next()
                        val url = stopObj.optString(sid, "").trim()
                        if (url.isNotEmpty()) map[sid] = url
                    }
                    if (map.isNotEmpty()) stopImageUrls[tid] = map
                }
            }
        }
    }

    private fun persistMediaCacheLocked() {
        val coversJson = JSONObject()
        tripCoverUrls.forEach { (tid, url) -> coversJson.put(tid, url) }
        val stopsJson = JSONObject()
        stopImageUrls.forEach { (tid, map) ->
            val obj = JSONObject()
            map.forEach { (sid, url) -> obj.put(sid, url) }
            stopsJson.put(tid, obj)
        }
        val root = JSONObject().apply {
            put("covers", coversJson)
            put("stops", stopsJson)
        }
        runCatching {
            mediaPrefs.edit().putString(KEY_MEDIA_CACHE, root.toString()).apply()
        }
    }

    private fun replaceMediaCache(trips: List<ManualTrip>) {
        synchronized(mediaLock) {
            mediaLoaded = true
            tripCoverUrls.clear()
            stopImageUrls.clear()
            trips.forEach { trip ->
                trip.coverImageUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { tripCoverUrls[trip.id] = it }
                val stopMap = HashMap<String, String>()
                trip.stops.forEach { stop ->
                    stop.imageUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { stopMap[stop.id] = it }
                }
                if (stopMap.isNotEmpty()) stopImageUrls[trip.id] = stopMap
            }
            persistMediaCacheLocked()
        }
    }

    private fun updateMediaCacheForTrip(trip: ManualTrip) {
        synchronized(mediaLock) {
            ensureMediaLoadedLocked()
            val cover = trip.coverImageUrl?.trim()?.takeIf { it.isNotEmpty() }
            if (cover != null) tripCoverUrls[trip.id] = cover else tripCoverUrls.remove(trip.id)
            val stopMap = HashMap<String, String>()
            trip.stops.forEach { stop ->
                stop.imageUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { stopMap[stop.id] = it }
            }
            if (stopMap.isNotEmpty()) stopImageUrls[trip.id] = stopMap else stopImageUrls.remove(trip.id)
            persistMediaCacheLocked()
        }
    }

    private fun removeMediaCacheForTrip(tripId: String) {
        synchronized(mediaLock) {
            ensureMediaLoadedLocked()
            tripCoverUrls.remove(tripId)
            stopImageUrls.remove(tripId)
            persistMediaCacheLocked()
        }
    }

    private fun attachMediaUrls(trip: ManualTrip): ManualTrip = synchronized(mediaLock) {
        ensureMediaLoadedLocked()
        val cachedCover = tripCoverUrls[trip.id]
        val cachedStops = stopImageUrls[trip.id]
        if (cachedCover == null && cachedStops == null) return@synchronized trip
        trip.copy(
            coverImageUrl = trip.coverImageUrl ?: cachedCover,
            stops = if (cachedStops == null) trip.stops else trip.stops.map { stop ->
                stop.copy(imageUrl = stop.imageUrl ?: cachedStops[stop.id])
            }
        )
    }

    private fun deliverIfSameSession(expectedUid: String?, block: () -> Unit) {
        deliverOnMain {
            if (isSessionValid(expectedUid)) {
                block()
            }
        }
    }

    private fun <T> withHistory(block: () -> T): T = runOnIo {
        if (!isFirebaseSessionActive() && isScopeCurrent() && scopeKey?.startsWith("uid_") != true) {
            legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.TRIP_HISTORY)
        }
        block()
    }

    private fun ensureImported() {
        if (!isFirebaseSessionActive() && isScopeCurrent() && scopeKey?.startsWith("uid_") != true) {
            legacyImporter.importIfNeeded(LegacyPreferencesImporter.Source.TRIPS)
        }
    }

    private fun executeLocal(block: () -> Unit) {
        ioExecutor.execute {
            val wasInIo = inIoThread.get() == true
            inIoThread.set(true)
            try {
                block()
            } finally {
                inIoThread.set(wasInIo)
            }
        }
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
        private const val KEY_MEDIA_CACHE = "media_urls_v1"
        private val inIoThread = ThreadLocal<Boolean>()
        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
        private val fallbackExecutor: ExecutorService by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "travelmate-io-fallback").apply { isDaemon = true }
            }
        }
        private val fallbackNetworkExecutor: ExecutorService by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "travelmate-trips-net-fallback").apply { isDaemon = true }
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
