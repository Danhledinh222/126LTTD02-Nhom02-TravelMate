package com.example.travelmate.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.LegacyImportEntity
import com.example.travelmate.data.local.preferences.DestinationLocalData
import com.example.travelmate.data.local.preferences.LegacyPreferencesImporter
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.mapper.RoomMappers
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class DestinationRepositoryWave2RegressionTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val testPrefsName = "wave2_local_places_test_${UUID.randomUUID()}"
    private val context = object : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            check(name == DestinationLocalData.PREFS_NAME) { "Unexpected preference access: $name" }
            return base.getSharedPreferences(testPrefsName, mode)
        }
    }
    private val db = Room.inMemoryDatabaseBuilder(base, TravelMateDatabase::class.java)
        .addMigrations(TravelMateDatabase.MIGRATION_1_2).build()
    private val importer = LegacyPreferencesImporter(context, db)
    private val executor = Executors.newSingleThreadExecutor()
    private val trips = TripRepository(context, db, importer, executor)
    private val destinations = DestinationRepository(context, db, importer, trips)
    private val legacy get() = context.getSharedPreferences(DestinationLocalData.PREFS_NAME, Context.MODE_PRIVATE)

    @After fun tearDown() {
        executor.shutdownNow()
        db.close()
        base.deleteSharedPreferences(testPrefsName)
    }

    @Test fun v1UpgradeRecoversOverlapsEvenForRetiredIdsWithoutReplacingRoomEdits() {
        val bundledId = DestinationCatalog.ID_MY_KHE
        val retiredId = "trip_quy_nhon_0"
        val editedId = DestinationCatalog.ID_SON_TRA
        assertNull(DestinationCatalog.find(retiredId))
        val oldMarker = LegacyImportEntity("local_places_v1", 123L, false)
        db.legacyImportDao().upsert(oldMarker)
        val edited = DestinationCatalog.get(editedId).copy(name = "Renamed in Room", description = "My newer notes")
        val newerRow = RoomMappers.toEntity(context, edited)
        db.localPlaceDao().upsert(newerRow)
        assertTrue(legacy.edit()
            .putString(bundledId, legacyPlace("My own beach"))
            .putString(retiredId, legacyPlace("My own stop"))
            .putString(editedId, legacyPlace("Obsolete name"))
            .putString("ordinary_v1_id", legacyPlace("Already handled by v1"))
            .commit())
        val oldPrefs = legacy.all.toMap()

        assertFalse(importer.isImported(LegacyPreferencesImporter.Source.LOCAL_PLACES))
        assertEquals("My own beach", destinations.getDestination(bundledId)?.name)
        assertEquals("My own stop", destinations.getDestination(retiredId)?.name)
        assertEquals(newerRow, db.localPlaceDao().find(editedId))
        assertEquals(setOf(bundledId, retiredId, editedId), destinations.localPlaces().map { it.id }.toSet())
        assertEquals(oldPrefs, legacy.all)
        assertEquals(oldMarker, db.legacyImportDao().find("local_places_v1"))
        assertTrue(importer.isImported(LegacyPreferencesImporter.Source.LOCAL_PLACES))

        // A later read with a fresh importer must not replay the preference file.
        assertTrue(legacy.edit().putString("late_record", legacyPlace("Too late")).commit())
        LegacyPreferencesImporter(context, db).importIfNeeded(LegacyPreferencesImporter.Source.LOCAL_PLACES)
        assertNull(db.localPlaceDao().find("late_record"))
    }

    @Test fun openingAStopDoesNotMaterializeBundledDataOrOverwriteAnExplicitCustomEdit() {
        val bundled = DestinationCatalog.get(DestinationCatalog.ID_MY_KHE)
        destinations.rememberStopIfMissing(bundled)
        assertNull(destinations.findLocalPlace(bundled.id))
        assertNull(destinations.getDestination("trip_quy_nhon_0"))

        val custom = bundled.copy(name = "My beach", description = "My notes")
        destinations.saveLocalPlace(custom)
        val edit = requireNotNull(destinations.findLocalPlace(custom.id)).copy(name = "My renamed beach")
        destinations.saveLocalPlace(edit)
        destinations.rememberStopIfMissing(bundled)
        assertEquals(edit, destinations.getDestination(edit.id))
        assertEquals(edit, destinations.allDestinationSpecs().single { it.id == edit.id })
        assertEquals(edit.name, destinations.places().single { it.id == edit.id }.title)

        val retired = edit.copy(id = "trip_quy_nhon_0")
        destinations.rememberStopIfMissing(retired)
        destinations.rememberStopIfMissing(retired.copy(name = "Stale itinerary snapshot"))
        assertEquals(retired, destinations.getDestination(retired.id))
    }

    private fun legacyPlace(name: String) = JSONObject()
        .put("name", name).put("description", "Legacy notes").put("category", "Visit")
        .put("area", "My area").put("image", 0).put("budget", "120000").toString()
}
