package com.example.travelmate.data.repository

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.UserProfileEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.ProfileRemoteGateway
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.data.remote.TripRemoteGateway.RemoteResult
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TravelPlace
import com.example.travelmate.domain.validation.TripLifecycle
import com.example.travelmate.ui.trip.TripImages
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Đọc/ghi hồ sơ cá nhân, tùy chọn cục bộ và đồng bộ hồ sơ người dùng đã đăng nhập với máy chủ. */
class ProfileRepository internal constructor(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val authRepository: AuthRepository,
    private val destinationRepository: DestinationRepository,
    private val reviewRepository: ReviewRepository,
    private val tripRepository: TripRepository,
    private val scopeKey: String? = null,
    private val networkExecutor: ExecutorService = fallbackNetworkExecutor,
    private val remoteGateway: ProfileRemoteGateway? = null,
    private val firebaseSession: FirebaseSession? = null,
    private val deliverOnMain: (() -> Unit) -> Unit = { action -> mainHandler.post(action) }
) {
    constructor(
        context: Context,
        database: TravelMateDatabase,
        legacyImporter: LegacyPreferencesImporter,
        authRepository: AuthRepository,
        destinationRepository: DestinationRepository,
        reviewRepository: ReviewRepository,
        tripRepository: TripRepository
    ) : this(
        context = context,
        database = database,
        legacyImporter = legacyImporter,
        authRepository = authRepository,
        destinationRepository = destinationRepository,
        reviewRepository = reviewRepository,
        tripRepository = tripRepository,
        scopeKey = null,
        networkExecutor = fallbackNetworkExecutor,
        remoteGateway = null,
        firebaseSession = null
    )

    constructor(context: Context) : this(
        context = context.applicationContext,
        database = TravelMateDatabase.getInstance(context.applicationContext),
        legacyImporter = LegacyPreferencesImporter(
            context.applicationContext,
            TravelMateDatabase.getInstance(context.applicationContext)
        ),
        authRepository = AuthRepository.from(context.applicationContext),
        destinationRepository = DestinationRepository.from(context.applicationContext),
        reviewRepository = ReviewRepository.from(context.applicationContext),
        tripRepository = TripRepository.from(context.applicationContext)
    )

    private val appContext = context.applicationContext
    private val userProfileDao = database.userProfileDao()

    data class Dashboard(
        val name: String,
        val location: String,
        val avatarUri: String?,
        val isAdmin: Boolean,
        val interests: Set<String>,
        val reviews: List<Pair<DestinationSpec, DestinationReview>>,
        val saved: List<TravelPlace>,
        val visited: List<TravelPlace>,
        val tripCount: Int,
        val completed: List<ManualTrip>,
        val upcoming: List<ManualTrip>,
        val savedCatalogIds: List<String> = emptyList()
    ) {
        val totalSavedCount: Int get() = saved.size + savedCatalogIds.size
    }

    sealed interface ProfileOpResult {
        data class Success(val name: String, val location: String, val avatarUri: String?) : ProfileOpResult
        data class Error(val message: String, val isUnauthorized: Boolean = false) : ProfileOpResult
    }

    fun isFirebaseSessionActive(): Boolean = currentFirebaseUid() != null

    internal val storageScopeKey get() = scopeKey ?: tripRepository.storageScopeKey

    internal fun isScopeCurrent(): Boolean {
        val key = storageScopeKey ?: return tripRepository.isScopeCurrent()
        val identity = activeSession()?.activeIdentity() ?: FirebaseSession.Identity.SignedOut
        return TripScope.matches(key, identity)
    }

    private fun isSessionValid(expectedUid: String?): Boolean =
        !expectedUid.isNullOrBlank() && currentFirebaseUid() == expectedUid && isScopeCurrent()

    private fun activeSession(): FirebaseSession? =
        firebaseSession ?: (appContext as? TravelMateApplication)?.container?.firebaseSession

    private fun currentFirebaseUid(): String? = activeSession()?.currentUid()

    private fun activeGateway(): ProfileRemoteGateway? {
        if (remoteGateway != null) return remoteGateway
        val app = appContext as? TravelMateApplication ?: return null
        return ProfileRemoteGateway(
            apiClient = app.container.apiClient,
            firebaseSession = app.container.firebaseSession
        )
    }

    fun name(): String = withProfiles(DEFAULT_NAME) { accountKey ->
        authRepository.currentName()?.takeIf { it.isNotBlank() }
            ?: userProfileDao.find(accountKey)?.name?.takeIf { it.isNotBlank() }
            ?: DEFAULT_NAME
    }

    fun email(): String = withProfiles("") { authRepository.currentEmail().orEmpty() }

    fun location(): String = withProfiles("") { accountKey ->
        userProfileDao.find(accountKey)?.location?.takeIf { it.isNotBlank() }
            ?: authRepository.currentLocation().orEmpty()
    }

    fun avatarUri(): String? = withProfiles(null) { accountKey ->
        userProfileDao.find(accountKey)?.avatarUri?.trim()?.takeIf { it.isNotEmpty() }
            ?: authRepository.currentAvatarUrl()
    }

    /** Đồng bộ bản ghi hồ sơ trả về từ backend vào Room theo đúng UID đang hoạt động. */
    internal fun mirrorBackendUser(user: TravelMateApiClient.BackendUser) {
        val uid = user.uid
        if (uid.isBlank() || uid != uid.trim() || uid.length > 128) return
        tripRepository.runOnIo {
            if (!isSessionValid(uid)) return@runOnIo
            upsertMirroredProfile(uid, user)
        }
    }

    /** Làm mới hồ sơ từ GET /api/auth/me trên luồng mạng và phản chiếu về Room. */
    fun refreshProfileAsync(onComplete: (ProfileOpResult) -> Unit) {
        val expectedUid = currentFirebaseUid()
        if (expectedUid == null || !isScopeCurrent()) {
            deliverOnMain {
                if (!isScopeCurrent()) onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi.", isUnauthorized = true))
                else onComplete(ProfileOpResult.Success(name(), location(), avatarUri()))
            }
            return
        }
        val gateway = activeGateway()
        if (gateway == null) {
            deliverOnMain {
                onComplete(ProfileOpResult.Error("Chưa cấu hình kết nối máy chủ hồ sơ."))
            }
            return
        }
        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) {
                deliverOnMain {
                    onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi.", isUnauthorized = true))
                }
                return@execute
            }
            when (val result = gateway.fetchCurrentUser(expectedUid)) {
                is RemoteResult.Success -> {
                    val user = result.value
                    if (!isSessionValid(expectedUid) || user.uid != expectedUid) {
                        deliverOnMain {
                            onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi.", isUnauthorized = true))
                        }
                        return@execute
                    }
                    val savedEntity = tripRepository.runOnIo {
                        if (!isSessionValid(expectedUid)) null
                        else upsertMirroredProfile(expectedUid, user)
                    }
                    if (savedEntity == null) {
                        deliverOnMain {
                            onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi.", isUnauthorized = true))
                        }
                        return@execute
                    }
                    authRepository.applyBackendUserProfile(
                        expectedUid = expectedUid,
                        name = savedEntity.name ?: user.name,
                        avatarUrl = user.avatarUrl,
                        location = savedEntity.location,
                        role = user.role
                    )
                    deliverOnMain {
                        onComplete(
                            ProfileOpResult.Success(
                                name = savedEntity.name ?: DEFAULT_NAME,
                                location = savedEntity.location.orEmpty(),
                                avatarUri = savedEntity.avatarUri
                            )
                        )
                    }
                }
                is RemoteResult.Error -> {
                    deliverOnMain {
                        onComplete(ProfileOpResult.Error(result.message, result.isUnauthorized))
                    }
                }
            }
        }
    }

    /**
     * Lưu hồ sơ:
     * - Phiên demo (debug): lưu cục bộ vào Room.
     * - Phiên Firebase: tải ảnh đại diện mới lên Cloudinary (nếu là ảnh cục bộ), gọi PUT /api/auth/me rồi phản chiếu Room.
     */
    fun saveProfileAsync(
        name: String,
        location: String,
        avatarUri: String?,
        onComplete: (ProfileOpResult) -> Unit
    ) {
        val trimmedName = name.trim()
        val trimmedLocation = location.trim()
        if (trimmedName.isBlank() || trimmedLocation.isBlank()) {
            deliverOnMain {
                onComplete(ProfileOpResult.Error("Vui lòng nhập đầy đủ họ tên và nơi sinh sống."))
            }
            return
        }

        if (!isFirebaseSessionActive()) {
            tripRepository.runOnIo {
                val ok = saveProfileLocalInternal(trimmedName, trimmedLocation, avatarUri)
                deliverOnMain {
                    if (ok) {
                        onComplete(ProfileOpResult.Success(trimmedName, trimmedLocation, avatarUri))
                    } else {
                        onComplete(ProfileOpResult.Error("Không thể lưu hồ sơ. Vui lòng thử lại."))
                    }
                }
            }
            return
        }

        val expectedUid = currentFirebaseUid()
        val gateway = activeGateway()
        if (expectedUid.isNullOrBlank() || gateway == null) {
            deliverOnMain {
                onComplete(ProfileOpResult.Error("Chưa sẵn sàng đồng bộ hồ sơ với máy chủ."))
            }
            return
        }

        networkExecutor.execute {
            if (!isSessionValid(expectedUid)) {
                deliverOnMain {
                    onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng thử lại.", isUnauthorized = true))
                }
                return@execute
            }

            val normalizedInputAvatar = avatarUri?.trim()?.takeIf { it.isNotEmpty() }
            var resolvedRemoteAvatar: String? = null
            var shouldReplaceAvatar = false
            var localAvatarFileToCleanup: File? = null

            if (normalizedInputAvatar != null) {
                if (normalizedInputAvatar.startsWith("https://", ignoreCase = true)) {
                    if (!TripRemoteGateway.isValidPublicHttpsUrl(normalizedInputAvatar)) {
                        deliverOnMain {
                            onComplete(ProfileOpResult.Error("URL ảnh đại diện không hợp lệ."))
                        }
                        return@execute
                    }
                    val existingCachedAvatar = tripRepository.runOnIo {
                        userProfileDao.find(expectedUid)?.avatarUri?.trim()?.takeIf { it.isNotEmpty() }
                    }
                    if (normalizedInputAvatar != existingCachedAvatar) {
                        resolvedRemoteAvatar = normalizedInputAvatar
                        shouldReplaceAvatar = true
                    }
                } else {
                    val parsedUri = runCatching { Uri.parse(normalizedInputAvatar) }.getOrNull()
                    if (parsedUri == null) {
                        deliverOnMain {
                            onComplete(ProfileOpResult.Error("Không thể đọc ảnh đại diện đã chọn."))
                        }
                        return@execute
                    }
                    if (parsedUri.scheme.equals("file", ignoreCase = true)) {
                        val filePath = parsedUri.path
                        val file = filePath?.let(::File)
                        if (file == null || !file.exists()) {
                            deliverOnMain {
                                onComplete(ProfileOpResult.Error("Không tìm thấy tệp ảnh đã chọn. Vui lòng chọn lại ảnh."))
                            }
                            return@execute
                        }
                        localAvatarFileToCleanup = file
                    }

                    val prepared = try {
                        TripImages.prepareUploadFile(appContext, parsedUri)
                    } catch (e: Exception) {
                        deliverOnMain {
                            onComplete(ProfileOpResult.Error(e.message ?: "Không thể chuẩn bị ảnh đại diện để tải lên."))
                        }
                        return@execute
                    }

                    val uploadResult = try {
                        gateway.uploadAvatar(expectedUid, prepared.toMultipartFile())
                    } finally {
                        prepared.cleanup()
                    }

                    when (uploadResult) {
                        is RemoteResult.Success -> {
                            resolvedRemoteAvatar = uploadResult.value.url
                            shouldReplaceAvatar = true
                        }
                        is RemoteResult.Error -> {
                            deliverOnMain {
                                onComplete(ProfileOpResult.Error(uploadResult.message, uploadResult.isUnauthorized))
                            }
                            return@execute
                        }
                    }
                }
            }

            if (!isSessionValid(expectedUid)) {
                deliverOnMain {
                    onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi. Vui lòng thử lại.", isUnauthorized = true))
                }
                return@execute
            }

            when (val updateResult = gateway.updateProfile(
                expectedUid = expectedUid,
                name = trimmedName,
                location = trimmedLocation,
                avatarUrl = resolvedRemoteAvatar,
                replaceAvatar = shouldReplaceAvatar
            )) {
                is RemoteResult.Success -> {
                    val updatedUser = updateResult.value
                    if (!isSessionValid(expectedUid) || updatedUser.uid != expectedUid) {
                        deliverOnMain {
                            onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi.", isUnauthorized = true))
                        }
                        return@execute
                    }

                    val savedLocation = updatedUser.location?.trim()?.takeIf { it.isNotEmpty() } ?: trimmedLocation
                    val savedAvatar = updatedUser.avatarUrl?.trim()?.takeIf { it.isNotEmpty() }
                    val persisted = tripRepository.runOnIo {
                        if (!isSessionValid(expectedUid)) return@runOnIo false
                        database.runInTransaction {
                            val existing = userProfileDao.find(expectedUid)
                            userProfileDao.upsert(
                                UserProfileEntity(
                                    accountKey = expectedUid,
                                    name = updatedUser.name,
                                    location = savedLocation,
                                    avatarUri = savedAvatar,
                                    interestsJson = existing?.interestsJson,
                                    notificationsJson = existing?.notificationsJson,
                                    locale = existing?.locale,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                        true
                    }
                    if (!persisted) {
                        deliverOnMain {
                            onComplete(ProfileOpResult.Error("Phiên đăng nhập đã thay đổi.", isUnauthorized = true))
                        }
                        return@execute
                    }

                    authRepository.applyBackendUserProfile(
                        expectedUid = expectedUid,
                        name = updatedUser.name,
                        avatarUrl = savedAvatar,
                        location = savedLocation,
                        role = updatedUser.role
                    )

                    cleanupTemporaryLocalAvatar(localAvatarFileToCleanup)

                    deliverOnMain {
                        onComplete(
                            ProfileOpResult.Success(
                                name = updatedUser.name,
                                location = savedLocation,
                                avatarUri = savedAvatar
                            )
                        )
                    }
                }
                is RemoteResult.Error -> {
                    deliverOnMain {
                        onComplete(ProfileOpResult.Error(updateResult.message, updateResult.isUnauthorized))
                    }
                }
            }
        }
    }

    fun saveProfile(name: String, location: String, avatarUri: String?): Boolean {
        if (name.isBlank() || location.isBlank()) return false
        return saveProfileLocalInternal(name.trim(), location.trim(), avatarUri)
    }

    private fun saveProfileLocalInternal(trimmedName: String, trimmedLocation: String, avatarUri: String?): Boolean =
        withProfiles(false) { accountKey ->
            database.runInTransaction(Callable {
                if (authRepository.isSignedIn() && !authRepository.updateCurrentName(trimmedName)) {
                    return@Callable false
                }
                val existing = userProfileDao.find(accountKey)
                userProfileDao.upsert(
                    UserProfileEntity(
                        accountKey = accountKey,
                        name = trimmedName,
                        location = trimmedLocation,
                        avatarUri = avatarUri,
                        interestsJson = existing?.interestsJson,
                        notificationsJson = existing?.notificationsJson,
                        locale = existing?.locale,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                true
            })
        }

    private fun upsertMirroredProfile(uid: String, user: TravelMateApiClient.BackendUser): UserProfileEntity =
        database.runInTransaction(Callable {
            val existing = userProfileDao.find(uid)
            val resolvedName = user.name.trim().ifEmpty { existing?.name ?: DEFAULT_NAME }
            val serverLocation = user.location?.trim()?.takeIf { it.isNotEmpty() }
            val resolvedLocation = serverLocation ?: existing?.location?.trim()?.takeIf { it.isNotEmpty() }
            val serverAvatar = user.avatarUrl?.trim()?.takeIf { it.isNotEmpty() }
            val resolvedAvatar = serverAvatar ?: preserveLocalSelectedAvatar(existing?.avatarUri)
            val entity = UserProfileEntity(
                accountKey = uid,
                name = resolvedName,
                location = resolvedLocation,
                avatarUri = resolvedAvatar,
                interestsJson = existing?.interestsJson,
                notificationsJson = existing?.notificationsJson,
                locale = existing?.locale,
                updatedAt = System.currentTimeMillis()
            )
            userProfileDao.upsert(entity)
            entity
        })

    private fun preserveLocalSelectedAvatar(existingAvatar: String?): String? {
        val trimmed = existingAvatar?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            val path = runCatching { Uri.parse(trimmed).path }.getOrNull() ?: return null
            return trimmed.takeIf { File(path).exists() }
        }
        if (trimmed.startsWith("content://", ignoreCase = true)) {
            return trimmed
        }
        // URL HTTP/HTTPS không còn trên máy chủ (ví dụ ảnh Google cũ đã dọn) -> quay về mặc định.
        return null
    }

    private fun cleanupTemporaryLocalAvatar(file: File?) {
        if (file == null) return
        val avatarDir = File(appContext.filesDir, "profile_avatars")
        val isManagedAvatar = runCatching {
            file.canonicalPath.startsWith(avatarDir.canonicalPath)
        }.getOrDefault(false)
        if (isManagedAvatar) {
            runCatching { file.delete() }
        }
    }

    fun interests(): Set<String> = withProfiles(emptySet()) { accountKey ->
        // Categories are choices, not a claim that this person selected every interest.
        decodeSelection(userProfileDao.find(accountKey)?.interestsJson, INTERESTS, defaultValues = emptySet())
    }

    fun saveInterests(values: Set<String>) {
        val encoded = encodeSelection(values, INTERESTS)
        withProfiles(Unit) { accountKey ->
            database.runInTransaction {
                val existing = userProfileDao.find(accountKey)
                userProfileDao.upsert(
                    UserProfileEntity(
                        accountKey = accountKey,
                        name = existing?.name,
                        location = existing?.location,
                        avatarUri = existing?.avatarUri,
                        interestsJson = encoded,
                        notificationsJson = existing?.notificationsJson,
                        locale = existing?.locale,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun notifications(): Set<String> = withProfiles(emptySet()) { accountKey ->
        decodeSelection(userProfileDao.find(accountKey)?.notificationsJson, NOTIFICATIONS)
    }

    fun saveNotifications(values: Set<String>) {
        val encoded = encodeSelection(values, NOTIFICATIONS)
        withProfiles(Unit) { accountKey ->
            database.runInTransaction {
                val existing = userProfileDao.find(accountKey)
                userProfileDao.upsert(
                    UserProfileEntity(
                        accountKey = accountKey,
                        name = existing?.name,
                        location = existing?.location,
                        avatarUri = existing?.avatarUri,
                        interestsJson = existing?.interestsJson,
                        notificationsJson = encoded,
                        locale = existing?.locale,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun locale(): String = withProfiles(DEFAULT_LOCALE) { accountKey ->
        userProfileDao.find(accountKey)?.locale?.takeIf { it == "vi" || it == "en" } ?: DEFAULT_LOCALE
    }

    fun setLocale(locale: String) {
        if (locale !in setOf("vi", "en")) return
        withProfiles(Unit) { accountKey ->
            database.runInTransaction {
                val existing = userProfileDao.find(accountKey)
                userProfileDao.upsert(
                    UserProfileEntity(
                        accountKey = accountKey,
                        name = existing?.name,
                        location = existing?.location,
                        avatarUri = existing?.avatarUri,
                        interestsJson = existing?.interestsJson,
                        notificationsJson = existing?.notificationsJson,
                        locale = locale,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun dashboard(): Dashboard = tripRepository.runOnIo {
        if (!isScopeCurrent()) return@runOnIo emptyDashboard()
        // Only persisted trips are personal history, including any genuinely saved legacy trips.
        val trips = tripRepository.allTrips()
        val today = TripHistoryData.today()
        val (completed, upcoming) = trips.partition { TripLifecycle.isPast(it, today) }
        Dashboard(
            name = name(),
            location = location(),
            avatarUri = avatarUri(),
            isAdmin = authRepository.isAdmin(),
            interests = interests(),
            reviews = reviewRepository.ownReviews(),
            saved = destinationRepository.saved(),
            visited = destinationRepository.visited(),
            tripCount = trips.size,
            completed = completed,
            upcoming = upcoming,
            savedCatalogIds = destinationRepository.savedCatalogIds()
        ).takeIf { isScopeCurrent() } ?: emptyDashboard()
    }

    private fun emptyDashboard() = Dashboard(
        name = DEFAULT_NAME, location = "", avatarUri = null, isAdmin = false, interests = emptySet(),
        reviews = emptyList(), saved = emptyList(), visited = emptyList(), tripCount = 0,
        completed = emptyList(), upcoming = emptyList()
    )

    private fun <T> withProfiles(unavailable: T, block: (String) -> T): T = tripRepository.runOnIo {
        if (!isScopeCurrent()) return@runOnIo unavailable
        legacyImporter.importIfNeeded(
            LegacyPreferencesImporter.Source.AUTH,
            LegacyPreferencesImporter.Source.PROFILE
        )
        val accountKey = authRepository.currentFirebaseUid()
            ?: authRepository.currentEmail()
            ?: SIGNED_OUT_ACCOUNT_KEY
        if (isScopeCurrent()) block(accountKey) else unavailable
    }

    private fun encodeSelection(values: Set<String>, allowed: Set<String>): String =
        JSONArray(values.intersect(allowed).sorted()).toString()

    private fun decodeSelection(json: String?, allowed: Set<String>, defaultValues: Set<String> = allowed): Set<String> {
        if (json == null) return defaultValues.toMutableSet()
        return runCatching {
            val array = JSONArray(json)
            val result = linkedSetOf<String>()
            for (index in 0 until array.length()) {
                val value = array.optString(index)
                if (value in allowed) result.add(value)
            }
            result
        }.getOrDefault(defaultValues.toMutableSet())
    }

    companion object {
        val INTERESTS = setOf("beach", "nature", "food", "culture")
        val NOTIFICATIONS = setOf("trip_reminders", "itinerary_updates", "recommendations")
        private const val SIGNED_OUT_ACCOUNT_KEY = "signed_out"
        private const val DEFAULT_NAME = "Bạn đồng hành"
        private const val DEFAULT_LOCALE = "vi"
        private val mainHandler = Handler(Looper.getMainLooper())
        private val fallbackNetworkExecutor: ExecutorService by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "travelmate-profile-net-fallback").apply { isDaemon = true }
            }
        }

        fun from(context: Context): ProfileRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.profileRepository
            return ProfileRepository(appContext)
        }
    }
}
