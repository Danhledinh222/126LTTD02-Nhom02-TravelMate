package com.example.travelmate.data.local.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdminTablesMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "retire-admin-tables-test.db"
    private val retired = setOf("admin_destinations", "admin_categories", "admin_users", "admin_reviews", "admin_seed_marker")

    @get:Rule val helper = MigrationTestHelper(instrumentation, TravelMateDatabase::class.java)

    @Before fun startClean() { context.deleteDatabase(name) }
    @After fun cleanUp() { context.deleteDatabase(name) }

    @Test fun v2ToV3DropsOnlyTheIllustrativeTablesAndPreservesEveryUserColumn() {
        val before = helper.createDatabase(name, 2).use { db ->
            // All five retired tables may be populated. Their identifiers are not evidence
            // that similarly named rows in the user's tables are disposable.
            db.execSQL("""INSERT INTO admin_destinations (id,name,city,category,rating,price,isFeaturedHome,description,address,catalogId,sortOrder)
                VALUES ('dest_1','Old admin place','City','Beach',4,0,1,'Demo','Address','my_khe',0)""")
            db.execSQL("INSERT INTO admin_categories VALUES ('cat_1','Beach','beach',0)")
            db.execSQL("INSERT INTO admin_users VALUES ('usr_1','Old admin user','minhanh@example.com','','User','Active','2026-01-10','MA',0)")
            db.execSQL("INSERT INTO admin_reviews VALUES ('rev_1','Old author','2026-01-10','Old admin place',4,'Demo','Visible',NULL,0)")
            db.execSQL("INSERT INTO admin_seed_marker VALUES ('seed',123)")

            db.execSQL("""INSERT INTO trips (id,name,destinationId,destinationName,startDate,endDate,budget,people,travelType,interestsJson,pace,sortOrder,updatedAt)
                VALUES ('sample_hue_da_nang','My own trip','da_nang','Da Nang','2026-12-01','2026-12-03',123400,2,'Friends','[]','Slow',1,1001)""")
            db.execSQL("""INSERT INTO trip_stops (tripId,id,position,title,category,imageRes,cost,day,time,description,placeId,latitude,longitude)
                VALUES ('sample_hue_da_nang','sample_hdn_1',0,'My chosen stop','Beach',0,1200,0,'10:00','Meet here','dest_1',16.05,108.24)""")
            db.execSQL("INSERT INTO deleted_trips VALUES ('initial_planning_da_lat',1002)")
            db.execSQL("""INSERT INTO trip_expenses (tripId,id,position,title,amount,date,stopId,note)
                VALUES ('sample_hue_da_nang','expense_1',0,'Lunch',54000,'2026-12-01','sample_hdn_1','Paid personally')""")
            db.execSQL("INSERT INTO trip_visits VALUES ('sample_hue_da_nang','sample_hdn_1','2026-12-01')")
            db.execSQL("""INSERT INTO journal_entries (tripId,id,experienceDate,emotion,title,body,photosJson,isDraft,createdAt,updatedAt,stopId)
                VALUES ('sample_hue_da_nang','rev_1','2026-12-01','Joy','My journal','My memory','["content://photos/1"]',1,1003,1004,'sample_hdn_1')""")
            db.execSQL("""INSERT INTO local_places (id,name,imageRes,description,category,area,areaId,budget,time,mapFeature,regionBadge,locationTitle,locationSubtitle,latitude,longitude)
                VALUES ('dest_1','My chosen stop',0,'My description','Beach','Da Nang','da_nang','Free','Morning','pin','VN','Meeting point','South gate',16.05,108.24)""")
            db.execSQL("INSERT INTO destination_states VALUES ('dest_1',1,1,1005)")
            db.execSQL("INSERT INTO destination_reviews VALUES ('dest_1',5,'My private review',1006)")
            db.execSQL("INSERT INTO auth_accounts VALUES ('minhanh@example.com','My account','my-salt','my-hash',1007)")
            db.execSQL("INSERT INTO auth_sessions VALUES (0,'minhanh@example.com',NULL,0)")
            db.execSQL("""INSERT INTO user_profiles (accountKey,name,location,interestsJson,locale,updatedAt)
                VALUES ('usr_1','My real profile','Hue','["Beach"]','vi',1008)""")
            db.execSQL("""INSERT INTO weather_cache VALUES ('16.05:108.24','{"temp":27}',NULL,1009)""")
            db.execSQL("INSERT INTO legacy_imports VALUES ('old_preferences',1010,1)")

            val tables = userTables(db)
            assertTrue(tables.containsAll(retired))
            (tables - retired).associateWith { savedRow(db, it) }
        }

        helper.runMigrationsAndValidate(name, 3, true, TravelMateDatabase.MIGRATION_2_3).use { db ->
            assertEquals(before.keys, userTables(db))
            for ((table, row) in before) assertEquals(table, row, savedRow(db, table))
        }
    }

    @Test fun freshProductionDatabaseHasNoAdminTables() {
        val room = TravelMateDatabase.open(context, name)
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(4, db.version)
            assertTrue(userTables(db).none { it.startsWith("admin_") })
        } finally {
            room.close()
        }
    }

    private fun userTables(db: SupportSQLiteDatabase): Set<String> =
        db.query("""SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT GLOB 'sqlite_*'
            AND name NOT IN ('android_metadata', 'room_master_table')""").use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    // Each genuine table has one row. Compare every column (including nulls and relationship keys), not just counts.
    private fun savedRow(db: SupportSQLiteDatabase, table: String): List<String?> =
        db.query("SELECT * FROM `$table`").use { cursor ->
            assertEquals(table, 1, cursor.count)
            assertTrue(cursor.moveToFirst())
            List(cursor.columnCount) { i -> if (cursor.isNull(i)) null else cursor.getString(i) }
        }
}
