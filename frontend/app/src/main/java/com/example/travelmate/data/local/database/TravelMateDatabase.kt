package com.example.travelmate.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.travelmate.data.local.dao.AuthAccountDao
import com.example.travelmate.data.local.dao.AuthSessionDao
import com.example.travelmate.data.local.dao.DestinationReviewDao
import com.example.travelmate.data.local.dao.DestinationStateDao
import com.example.travelmate.data.local.dao.JournalDao
import com.example.travelmate.data.local.dao.LegacyImportDao
import com.example.travelmate.data.local.dao.LocalPlaceDao
import com.example.travelmate.data.local.dao.TripDao
import com.example.travelmate.data.local.dao.TripExpenseDao
import com.example.travelmate.data.local.dao.TripVisitDao
import com.example.travelmate.data.local.dao.UserProfileDao
import com.example.travelmate.data.local.dao.WeatherCacheDao
import com.example.travelmate.data.local.entity.AuthAccountEntity
import com.example.travelmate.data.local.entity.AuthSessionEntity
import com.example.travelmate.data.local.entity.DeletedTripEntity
import com.example.travelmate.data.local.entity.DestinationReviewEntity
import com.example.travelmate.data.local.entity.DestinationStateEntity
import com.example.travelmate.data.local.entity.JournalEntryEntity
import com.example.travelmate.data.local.entity.LegacyImportEntity
import com.example.travelmate.data.local.entity.LocalPlaceEntity
import com.example.travelmate.data.local.entity.TripEntity
import com.example.travelmate.data.local.entity.TripExpenseEntity
import com.example.travelmate.data.local.entity.TripStopEntity
import com.example.travelmate.data.local.entity.TripVisitEntity
import com.example.travelmate.data.local.entity.UserProfileEntity
import com.example.travelmate.data.local.entity.WeatherCacheEntity

/**
 * Cơ sở dữ liệu Room cục bộ của TravelMate.
 * Không dùng allowMainThreadQueries() và không dùng fallbackToDestructiveMigration().
 */
@Database(
    entities = [
        TripEntity::class,
        TripStopEntity::class,
        DeletedTripEntity::class,
        TripExpenseEntity::class,
        TripVisitEntity::class,
        JournalEntryEntity::class,
        LocalPlaceEntity::class,
        DestinationStateEntity::class,
        DestinationReviewEntity::class,
        AuthAccountEntity::class,
        AuthSessionEntity::class,
        UserProfileEntity::class,
        WeatherCacheEntity::class,
        LegacyImportEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class TravelMateDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun tripExpenseDao(): TripExpenseDao
    abstract fun tripVisitDao(): TripVisitDao
    abstract fun journalDao(): JournalDao
    abstract fun localPlaceDao(): LocalPlaceDao
    abstract fun destinationStateDao(): DestinationStateDao
    abstract fun destinationReviewDao(): DestinationReviewDao
    abstract fun authAccountDao(): AuthAccountDao
    abstract fun authSessionDao(): AuthSessionDao
    abstract fun userProfileDao(): UserProfileDao
    abstract fun weatherCacheDao(): WeatherCacheDao
    internal abstract fun legacyImportDao(): LegacyImportDao

    companion object {
        const val DATABASE_NAME = "travelmate.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // No backfill: v1 did not record stop coordinates or their provenance.
                db.execSQL("ALTER TABLE trip_stops ADD COLUMN latitude REAL")
                db.execSQL("ALTER TABLE trip_stops ADD COLUMN longitude REAL")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Only the isolated illustrative admin tables are retired. Never filter user rows by ID.
                db.execSQL("DROP TABLE IF EXISTS admin_destinations")
                db.execSQL("DROP TABLE IF EXISTS admin_categories")
                db.execSQL("DROP TABLE IF EXISTS admin_users")
                db.execSQL("DROP TABLE IF EXISTS admin_reviews")
                db.execSQL("DROP TABLE IF EXISTS admin_seed_marker")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Stop photos belong to occurrences; a same-ID stop need not be this saved place.
                db.execSQL("ALTER TABLE local_places ADD COLUMN imageUrl TEXT")
            }
        }

        internal fun open(context: Context, dbName: String): TravelMateDatabase =
            Room.databaseBuilder(context.applicationContext, TravelMateDatabase::class.java, dbName)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        @Volatile
        private var instance: TravelMateDatabase? = null

        private val scopedInstances = mutableMapOf<String, TravelMateDatabase>()

        fun getInstance(context: Context): TravelMateDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context, DATABASE_NAME).also { instance = it }
            }

        /** Trả về kho Room riêng biệt cho từng phạm vi danh tính (UID Firebase, demo hoặc signed_out). */
        internal fun forDatabaseName(context: Context, dbName: String): TravelMateDatabase {
            if (dbName == DATABASE_NAME) return getInstance(context)
            return synchronized(scopedInstances) {
                scopedInstances[dbName] ?: open(context, dbName).also { scopedInstances[dbName] = it }
            }
        }
    }
}
