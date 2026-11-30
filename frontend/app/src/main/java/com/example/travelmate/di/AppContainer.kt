package com.example.travelmate.di

import android.content.Context
import com.example.travelmate.BuildConfig
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.remote.CatalogRemoteGateway
import com.example.travelmate.data.remote.FirebaseSession
import com.example.travelmate.data.remote.ProfileRemoteGateway
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.CatalogRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.data.repository.ProfileRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.data.repository.WeatherRepository
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Khối khởi tạo phụ thuộc dùng chung cho toàn ứng dụng, tách kho dữ liệu theo từng danh tính. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "travelmate-io").apply { isDaemon = true }
    }

    private val authExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "travelmate-auth-io").apply { isDaemon = true }
    }

    private val tripsNetworkExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "travelmate-trips-net").apply { isDaemon = true }
    }

    val apiClient = TravelMateApiClient(BuildConfig.TRAVELMATE_API_BASE_URL)

    val catalogRepository: CatalogRepository by lazy {
        CatalogRepository(
            context = appContext,
            gateway = CatalogRemoteGateway(apiClient)
        )
    }

    internal val authDatabase: TravelMateDatabase by lazy {
        TravelMateDatabase.getInstance(appContext)
    }

    internal val authLegacyImporter: LegacyPreferencesImporter by lazy {
        LegacyPreferencesImporter(appContext, authDatabase)
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(
            context = appContext,
            database = authDatabase,
            legacyImporter = authLegacyImporter,
            ioExecutor = authExecutor,
            apiClient = apiClient,
            onScopeChanged = ::syncUserScope,
            onProfileSynced = { user ->
                activeUserScope().profileRepository.mirrorBackendUser(user)
            }
        )
    }

    val firebaseSession: FirebaseSession
        get() = authRepository.firebaseSession

    private class UserScope(
        val scopeKey: String,
        val database: TravelMateDatabase,
        val legacyImporter: LegacyPreferencesImporter,
        val tripRepository: TripRepository,
        val journalRepository: JournalRepository,
        val destinationRepository: DestinationRepository,
        val reviewRepository: ReviewRepository,
        val profileRepository: ProfileRepository,
        val weatherRepository: WeatherRepository,
        val adminRepository: AdminRepository
    )

    private val scopeLock = Any()

    @Volatile
    private var currentUserScope: UserScope? = null

    val database: TravelMateDatabase
        get() = activeUserScope().database

    val legacyImporter: LegacyPreferencesImporter
        get() = activeUserScope().legacyImporter

    val tripRepository: TripRepository
        get() = activeUserScope().tripRepository

    val journalRepository: JournalRepository
        get() = activeUserScope().journalRepository

    val destinationRepository: DestinationRepository
        get() = activeUserScope().destinationRepository

    val reviewRepository: ReviewRepository
        get() = activeUserScope().reviewRepository

    val profileRepository: ProfileRepository
        get() = activeUserScope().profileRepository

    val weatherRepository: WeatherRepository
        get() = activeUserScope().weatherRepository

    val adminRepository: AdminRepository
        get() = activeUserScope().adminRepository

    private fun syncUserScope() {
        activeUserScope()
    }

    private fun activeUserScope(): UserScope {
        val desiredKey = authRepository.activeStorageScopeKey()
        val existing = currentUserScope
        if (existing != null && existing.scopeKey == desiredKey) return existing
        return synchronized(scopeLock) {
            val doubleChecked = currentUserScope
            if (doubleChecked != null && doubleChecked.scopeKey == desiredKey) {
                return@synchronized doubleChecked
            }
            createUserScope(desiredKey).also { currentUserScope = it }
        }
    }

    private fun createUserScope(scopeKey: String): UserScope {
        val dbName = when {
            scopeKey.startsWith("uid_") -> "travelmate_scope_$scopeKey.db"
            scopeKey == "demo" -> "travelmate_scope_demo.db"
            else -> "travelmate_scope_guest.db"
        }
        val scopedDb = TravelMateDatabase.forDatabaseName(appContext, dbName)
        // Không tự nhập SharedPreferences cũ của thiết bị vào kho riêng của từng tài khoản hoặc khách.
        val scopedImporter = LegacyPreferencesImporter(
            context = appContext,
            database = scopedDb,
            importLegacySharedPrefs = false
        )
        val tripGateway = TripRemoteGateway(
            apiClient = apiClient,
            firebaseSession = firebaseSession,
            resolveDrawableRes = { name ->
                appContext.resources.getIdentifier(name, "drawable", appContext.packageName)
            },
            resolveDrawableName = { resId ->
                if (resId == 0) null else runCatching { appContext.resources.getResourceEntryName(resId) }.getOrNull()
            }
        )
        val trips = TripRepository(
            context = appContext,
            database = scopedDb,
            legacyImporter = scopedImporter,
            ioExecutor = ioExecutor,
            scopeKey = scopeKey,
            networkExecutor = tripsNetworkExecutor,
            remoteGateway = tripGateway,
            firebaseSession = firebaseSession
        )
        val journals = JournalRepository(scopedDb, scopedImporter, trips)
        val destinations = DestinationRepository(
            context = appContext,
            database = scopedDb,
            legacyImporter = scopedImporter,
            tripRepository = trips,
            prefsScope = scopeKey,
            legacyPrefsEnabled = false
        )
        val reviews = ReviewRepository(appContext, scopedDb, scopedImporter, destinations, trips)
        val profileGateway = ProfileRemoteGateway(
            apiClient = apiClient,
            firebaseSession = firebaseSession
        )
        val profiles = ProfileRepository(
            context = appContext,
            database = scopedDb,
            legacyImporter = scopedImporter,
            authRepository = authRepository,
            destinationRepository = destinations,
            reviewRepository = reviews,
            tripRepository = trips,
            scopeKey = scopeKey,
            networkExecutor = tripsNetworkExecutor,
            remoteGateway = profileGateway,
            firebaseSession = firebaseSession
        )
        val weather = WeatherRepository(scopedDb, scopedImporter, trips, apiClient)
        val admin = AdminRepository(appContext, scopedDb, trips)
        return UserScope(
            scopeKey = scopeKey,
            database = scopedDb,
            legacyImporter = scopedImporter,
            tripRepository = trips,
            journalRepository = journals,
            destinationRepository = destinations,
            reviewRepository = reviews,
            profileRepository = profiles,
            weatherRepository = weather,
            adminRepository = admin
        )
    }
}
