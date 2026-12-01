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
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalPlacePhotoMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "local-place-photo-${UUID.randomUUID()}.db"

    @get:Rule val helper = MigrationTestHelper(instrumentation, TravelMateDatabase::class.java)

    @After fun cleanUp() { context.deleteDatabase(name) }

    @Test fun productionMigrationKeepsOldPlaceAndPersistsNewPhoto() {
        helper.createDatabase(name, 3).use { db ->
            db.execSQL("""INSERT INTO local_places
                (id,name,imageRes,description,category,area,areaId,budget,time,mapFeature,regionBadge,locationTitle,locationSubtitle,latitude,longitude)
                VALUES ('my_khe','Saved place',0,'Private notes','Beach','Saved area','my_area','Free','08:30',
                    'pin','VN','Meeting point','South gate',0.0,108.24)""")
        }

        val db1 = TravelMateDatabase.open(context, name)
        val saved = try {
            val dao = db1.localPlaceDao()
            val legacy = RoomMappers.toDomain(context, requireNotNull(dao.find("my_khe")))
            assertEquals(4, db1.openHelper.writableDatabase.version)
            assertEquals("Private notes", legacy.description)
            assertEquals("my_area" to "Saved area", legacy.areaId to legacy.locationArea)
            assertEquals(0.0 to 108.24, legacy.latitude to legacy.longitude)
            assertTrue(legacy.hasExplicitCoordinates)
            assertNull(legacy.imageUrl)

            legacy.copy(imageUrl = "https://example.org/saved-place.jpg").also {
                dao.upsert(RoomMappers.toEntity(context, it))
            }
        } finally {
            db1.close()
        }
        val db2 = TravelMateDatabase.open(context, name)
        try {
            val row = requireNotNull(db2.localPlaceDao().find(saved.id))
            assertEquals(saved, RoomMappers.toDomain(context, row))
        } finally {
            db2.close()
        }
    }
}
