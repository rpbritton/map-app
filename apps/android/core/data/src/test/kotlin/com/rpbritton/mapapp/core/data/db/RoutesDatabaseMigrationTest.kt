package com.rpbritton.mapapp.core.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.RouteSourceKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoutesDatabaseMigrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(DB_NAME)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun `version 1 route survives migration to version 2`() = runTest {
        createVersion1Database()

        val database = Room.databaseBuilder(context, RoutesDatabase::class.java, DB_NAME)
            .addMigrations(RoutesDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            val route = database.routeDao().get("legacy-id")
            assertThat(route).isNotNull()
            assertThat(route!!.name).isEqualTo("Legacy ride")
            assertThat(route.sourceKind).isEqualTo(RouteSourceKind.SAMPLE.name)
            assertThat(route.createdAtEpochMs).isEqualTo(42L)
            assertThat(route.offlineState).isEqualTo("NONE")
        } finally {
            database.close()
        }
    }

    private fun createVersion1Database() {
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                """
                CREATE TABLE routes (
                    id TEXT NOT NULL PRIMARY KEY,
                    name TEXT NOT NULL,
                    description TEXT,
                    sourceKind TEXT NOT NULL,
                    localPath TEXT NOT NULL,
                    south REAL NOT NULL,
                    west REAL NOT NULL,
                    north REAL NOT NULL,
                    east REAL NOT NULL,
                    distanceM REAL NOT NULL,
                    ascentM REAL NOT NULL,
                    descentM REAL NOT NULL,
                    minEleM REAL,
                    maxEleM REAL,
                    elevationProfileJson TEXT NOT NULL,
                    offlineRequested INTEGER NOT NULL,
                    offlineState TEXT NOT NULL,
                    offlineBytes INTEGER NOT NULL,
                    offlineTileCount INTEGER NOT NULL,
                    offlineProgress REAL,
                    offlineError TEXT,
                    hintsCached INTEGER NOT NULL,
                    createdAtEpochMs INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            val values = ContentValues().apply {
                put("id", "legacy-id")
                put("name", "Legacy ride")
                putNull("description")
                put("sourceKind", "DEMO_DRIVE")
                put("localPath", "/data/legacy-id.gpx")
                put("south", 43.0)
                put("west", -70.0)
                put("north", 44.0)
                put("east", -69.0)
                put("distanceM", 1234.5)
                put("ascentM", 100.0)
                put("descentM", 90.0)
                putNull("minEleM")
                putNull("maxEleM")
                put("elevationProfileJson", "[]")
                put("offlineRequested", 0)
                put("offlineState", "NONE")
                put("offlineBytes", 0)
                put("offlineTileCount", 0)
                putNull("offlineProgress")
                putNull("offlineError")
                put("hintsCached", 0)
                put("createdAtEpochMs", 42L)
            }
            db.insertOrThrow("routes", null, values)
            db.version = 1
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "routes.db"
    }
}
