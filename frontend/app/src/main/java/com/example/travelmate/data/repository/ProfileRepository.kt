package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.UserProfileEntity
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.domain.model.DestinationReview
import com.example.travelmate.domain.model.DestinationSpec
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TravelPlace
import org.json.JSONArray
import java.util.concurrent.Callable

/** Đọc/ghi hồ sơ cá nhân, tùy chọn cục bộ cùng dữ liệu điểm đến, đánh giá và chuyến đi từ Room. */
class ProfileRepository(
    context: Context,
    private val database: TravelMateDatabase,
    private val legacyImporter: LegacyPreferencesImporter,
    private val authRepository: AuthRepository,
    private val destinationRepository: DestinationRepository,
    private val reviewRepository: ReviewRepository,
    private val tripRepository: TripRepository
) {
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
        val interests: Set<String>,
        val reviews: List<Pair<DestinationSpec, DestinationReview>>,
        val saved: List<TravelPlace>,
        val visited: List<TravelPlace>,
        val tripCount: Int,
        val completed: List<ManualTrip>,
        val upcoming: List<ManualTrip>
    )

    fun name(): String = withProfiles { accountKey ->
        authRepository.currentName()?.takeIf { it.isNotBlank() }
            ?: userProfileDao.find(accountKey)?.name?.takeIf { it.isNotBlank() }
            ?: DEFAULT_NAME
    }

    fun email(): String = tripRepository.runOnIo {
        authRepository.currentEmail().orEmpty()
    }

    fun location(): String = withProfiles { accountKey ->
        userProfileDao.find(accountKey)?.location?.takeIf { it.isNotBlank() } ?: DEFAULT_LOCATION
    }

    fun avatarUri(): String? = withProfiles { accountKey ->
        userProfileDao.find(accountKey)?.avatarUri
    }

    fun saveProfile(name: String, location: String, avatarUri: String?): Boolean {
        if (name.isBlank() || location.isBlank()) return false
        val trimmedName = name.trim()
        val trimmedLocation = location.trim()
        return withProfiles { accountKey ->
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
    }

    fun interests(): Set<String> = withProfiles { accountKey ->
        decodeSelection(userProfileDao.find(accountKey)?.interestsJson, INTERESTS)
    }

    fun saveInterests(values: Set<String>) {
        val encoded = encodeSelection(values, INTERESTS)
        withProfiles { accountKey ->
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

    fun notifications(): Set<String> = withProfiles { accountKey ->
        decodeSelection(userProfileDao.find(accountKey)?.notificationsJson, NOTIFICATIONS)
    }

    fun saveNotifications(values: Set<String>) {
        val encoded = encodeSelection(values, NOTIFICATIONS)
        withProfiles { accountKey ->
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

    fun locale(): String = withProfiles { accountKey ->
        userProfileDao.find(accountKey)?.locale?.takeIf { it == "vi" || it == "en" } ?: DEFAULT_LOCALE
    }

    fun setLocale(locale: String) {
        if (locale !in setOf("vi", "en")) return
        withProfiles { accountKey ->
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
        Dashboard(
            name = name(),
            location = location(),
            avatarUri = avatarUri(),
            interests = interests(),
            reviews = reviewRepository.ownReviews(),
            saved = destinationRepository.saved(),
            visited = destinationRepository.visited(),
            tripCount = tripRepository.allIncludingDefaults().size,
            completed = TripHistoryData.list(appContext),
            upcoming = TripData.upcoming(appContext)
        )
    }

    private fun <T> withProfiles(block: (String) -> T): T = tripRepository.runOnIo {
        legacyImporter.importIfNeeded(
            LegacyPreferencesImporter.Source.AUTH,
            LegacyPreferencesImporter.Source.PROFILE
        )
        val accountKey = authRepository.currentFirebaseUid()
            ?: authRepository.currentEmail()
            ?: GUEST_ACCOUNT_KEY
        block(accountKey)
    }

    private fun encodeSelection(values: Set<String>, allowed: Set<String>): String =
        JSONArray(values.intersect(allowed).sorted()).toString()

    private fun decodeSelection(json: String?, defaultValues: Set<String>): Set<String> {
        if (json == null) return defaultValues.toMutableSet()
        return runCatching {
            val array = JSONArray(json)
            val result = linkedSetOf<String>()
            for (index in 0 until array.length()) {
                val value = array.optString(index)
                if (value in defaultValues) result.add(value)
            }
            result
        }.getOrDefault(defaultValues.toMutableSet())
    }

    companion object {
        val INTERESTS = setOf("beach", "nature", "food", "culture")
        val NOTIFICATIONS = setOf("trip_reminders", "itinerary_updates", "recommendations")
        private const val GUEST_ACCOUNT_KEY = "guest"
        private const val DEFAULT_NAME = "Khách du lịch"
        private const val DEFAULT_LOCATION = "Đà Nẵng, Việt Nam"
        private const val DEFAULT_LOCALE = "vi"

        fun from(context: Context): ProfileRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.profileRepository
            return ProfileRepository(appContext)
        }
    }
}
