package com.example.travelmate.data.local.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.travelmate.data.mapper.RoomMappers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripStopMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "wave3-stop-migration-test.db"

    @get:Rule val helper = MigrationTestHelper(instrumentation, TravelMateDatabase::class.java)

    @After fun deleteTestDb() { context.deleteDatabase(name) }

    @Test fun v1RowsSurviveAndNewStopPairsRoundTrip() {
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("""INSERT INTO trips (id,name,destinationId,destinationName,startDate,endDate,
                budget,people,travelType,interestsJson,pace,sortOrder,updatedAt) VALUES
                ('t','My trip','da_nang','Đà Nẵng','2026-12-01','2026-12-01',500000,2,'Friends','[]','Slow',0,1234)""")
            db.execSQL("""INSERT INTO trip_stops (tripId,id,position,title,category,imageRes,cost,day,time,description,placeId)
                VALUES ('t','s',0,'Biển Mỹ Khê','Beach',0,45000,0,'08:30','My notes','catalog:my_khe')""")
            db.execSQL("INSERT INTO trip_visits (tripId,stopId,visitedDate) VALUES ('t','s','2026-12-01')")
        }

        helper.runMigrationsAndValidate(name, 2, true, TravelMateDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT t.name,s.id,s.cost,s.description,s.placeId,s.latitude,s.longitude,v.visitedDate " +
                "FROM trips t JOIN trip_stops s ON s.tripId=t.id JOIN trip_visits v ON v.tripId=t.id AND v.stopId=s.id").use {
                assertTrue(it.moveToFirst())
                assertEquals("My trip", it.getString(0))
                assertEquals("s", it.getString(1))
                assertEquals(45000, it.getInt(2))
                assertEquals("My notes", it.getString(3))
                assertEquals("catalog:my_khe", it.getString(4))
                assertTrue(it.isNull(5) && it.isNull(6))
                assertEquals("2026-12-01", it.getString(7))
            }
        }

        val db = TravelMateDatabase.open(context, name)
        try {
            val dao = db.tripDao()
            val trip = RoomMappers.toDomain(context, requireNotNull(dao.findWithStops("t")))
            val located = trip.stops.single().copy(latitude = -12.34567, longitude = 0.0)
            val equator = located.copy(id = "equator", latitude = 0.0, longitude = 108.0)
            val partial = located.copy(id = "partial", latitude = null)
            val origin = located.copy(id = "origin", latitude = 0.0)
            val (row, stops) = RoomMappers.toEntity(context, trip.copy(stops = listOf(located, equator, partial, origin)), 0L)
            assertTrue(stops.drop(2).all { it.latitude == null && it.longitude == null })
            dao.saveTripWithStops(row, stops)
            // Simulate malformed rows written outside the mapper, too.
            dao.upsertStops(listOf(
                stops[2].copy(id = "invalid", position = 4, latitude = 91.0, longitude = 10.0),
                stops[2].copy(id = "raw_origin", position = 5, latitude = 0.0, longitude = 0.0)
            ))
            val restored = RoomMappers.toDomain(context, requireNotNull(dao.findWithStops("t"))).stops
            assertEquals(listOf(located, equator), restored.take(2))
            assertEquals(6, restored.size)
            for (stop in restored.drop(2)) {
                assertNull(stop.latitude)
                assertNull(stop.longitude)
            }
        } finally {
            db.close()
        }
    }
}
