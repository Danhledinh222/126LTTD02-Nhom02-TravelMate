package com.example.travelmate.di

import android.content.Context
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.repository.AdminRepository
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.DestinationRepository
import com.example.travelmate.data.repository.JournalRepository
import com.example.travelmate.data.repository.ProfileRepository
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import com.example.travelmate.data.repository.WeatherRepository
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Khối khởi tạo phụ thuộc dùng chung cho toàn ứng dụng theo tầng sạch. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "travelmate-io").apply { isDaemon = true }
    }

    val database: TravelMateDatabase by lazy {
        TravelMateDatabase.getInstance(appContext)
    }

    val legacyImporter: LegacyPreferencesImporter by lazy {
        LegacyPreferencesImporter(appContext, database)
    }

    val tripRepository: TripRepository by lazy {
        TripRepository(appContext, database, legacyImporter, ioExecutor)
    }

    val journalRepository: JournalRepository by lazy {
        JournalRepository(database, legacyImporter, tripRepository)
    }

    val destinationRepository: DestinationRepository by lazy {
        DestinationRepository(appContext, database, legacyImporter, tripRepository)
    }

    val reviewRepository: ReviewRepository by lazy {
        ReviewRepository(appContext, database, legacyImporter, destinationRepository, tripRepository)
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(appContext, database, legacyImporter, tripRepository)
    }

    val profileRepository: ProfileRepository by lazy {
        ProfileRepository(
            appContext,
            database,
            legacyImporter,
            authRepository,
            destinationRepository,
            reviewRepository,
            tripRepository
        )
    }

    val weatherRepository: WeatherRepository by lazy {
        WeatherRepository(database, legacyImporter, tripRepository)
    }

    val adminRepository: AdminRepository by lazy {
        AdminRepository(appContext, database, tripRepository)
    }
}
