package com.rpbritton.mapapp.core.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rpbritton.mapapp.core.model.ElevationSample
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.OfflineState
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.RouteSourceKind
import com.rpbritton.mapapp.core.model.RouteStats
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.double

@Entity(tableName = "routes")
data class RouteEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String?,
    val sourceKind: String,
    val localPath: String,
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
    val distanceM: Double,
    val ascentM: Double,
    val descentM: Double,
    val minEleM: Double?,
    val maxEleM: Double?,
    val elevationProfileJson: String,
    val offlineRequested: Boolean = false,
    val offlineState: String = OfflineState.NONE.name,
    val offlineBytes: Long = 0,
    val offlineTileCount: Int = 0,
    val offlineProgress: Float? = null,
    val offlineError: String? = null,
    val hintsCached: Boolean = false,
    val createdAtEpochMs: Long = 0,
)

@Dao
interface RouteDao {
    @Query("SELECT * FROM routes ORDER BY createdAtEpochMs DESC, name ASC")
    fun observeAll(): Flow<List<RouteEntity>>

    @Query("SELECT * FROM routes WHERE id = :id")
    suspend fun get(id: String): RouteEntity?

    @Query("SELECT * FROM routes")
    suspend fun getAll(): List<RouteEntity>

    @Query("SELECT offlineRequested FROM routes WHERE id = :id")
    suspend fun isOfflineRequested(id: String): Boolean?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: RouteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RouteEntity)

    @Query(
        "UPDATE routes SET offlineRequested = :requested, offlineState = :state, offlineProgress = :progress, " +
            "offlineBytes = :bytes, offlineTileCount = :tiles, offlineError = :error WHERE id = :id",
    )
    suspend fun setOffline(
        id: String,
        requested: Boolean,
        state: String,
        progress: Float?,
        bytes: Long,
        tiles: Int,
        error: String?,
    )

    @Query("UPDATE routes SET offlineState = :state, offlineProgress = :progress, offlineBytes = :bytes, offlineTileCount = :tiles, offlineError = NULL WHERE id = :id AND offlineRequested = 1")
    suspend fun updateProgressIfRequested(id: String, state: String, progress: Float?, bytes: Long, tiles: Int): Int

    @Query(
        "UPDATE routes SET offlineState = :state, offlineProgress = :progress, offlineBytes = :bytes, " +
            "offlineTileCount = :tiles, offlineError = :error WHERE id = :id AND offlineRequested = 1",
    )
    suspend fun finishOfflineIfRequested(
        id: String,
        state: String,
        progress: Float?,
        bytes: Long,
        tiles: Int,
        error: String?,
    ): Int

    @Query("UPDATE routes SET hintsCached = :cached WHERE id = :id")
    suspend fun setHintsCached(id: String, cached: Boolean)

    @Query("UPDATE routes SET hintsCached = :cached WHERE id = :id AND offlineRequested = 1")
    suspend fun setHintsCachedIfRequested(id: String, cached: Boolean)

    @Query("UPDATE routes SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String): Int

    @Query("DELETE FROM routes WHERE id = :id")
    suspend fun delete(id: String): Int
}

@Database(entities = [RouteEntity::class], version = 2, exportSchema = false)
abstract class RoutesDatabase : RoomDatabase() {
    abstract fun routeDao(): RouteDao

    companion object {
        private const val NAME = "routes.db"

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE routes_new (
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
                db.execSQL(
                    """
                    INSERT INTO routes_new (
                        id, name, description, sourceKind, localPath, south, west, north, east,
                        distanceM, ascentM, descentM, minEleM, maxEleM, elevationProfileJson,
                        offlineRequested, offlineState, offlineBytes, offlineTileCount, offlineProgress,
                        offlineError, hintsCached, createdAtEpochMs
                    )
                    SELECT
                        id, name, description,
                        CASE sourceKind
                            WHEN 'DEMO_DRIVE' THEN 'SAMPLE'
                            WHEN 'GOOGLE_DRIVE' THEN 'LOCAL_FILE'
                            ELSE sourceKind
                        END,
                        localPath, south, west, north, east,
                        distanceM, ascentM, descentM, minEleM, maxEleM, elevationProfileJson,
                        offlineRequested, offlineState, offlineBytes, offlineTileCount, offlineProgress,
                        offlineError, hintsCached, createdAtEpochMs
                    FROM routes
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE routes")
                db.execSQL("ALTER TABLE routes_new RENAME TO routes")
            }
        }

        fun build(context: Context): RoutesDatabase =
            Room.databaseBuilder(context.applicationContext, RoutesDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}

/** Maps Room rows to domain models and back. */
object RouteMapper {
    fun RouteEntity.toDomain(): Route = Route(
        id = id,
        name = name,
        description = description,
        source = RouteSourceKind.entries.firstOrNull { it.name == sourceKind } ?: RouteSourceKind.LOCAL_FILE,
        localPath = localPath,
        bounds = GeoBounds(south, west, north, east),
        stats = RouteStats(distanceM, ascentM, descentM, minEleM, maxEleM),
        elevationProfile = decodeProfile(elevationProfileJson),
        offlineState = OfflineState.entries.firstOrNull { it.name == offlineState } ?: OfflineState.NONE,
        offlineBytes = offlineBytes,
        offlineTileCount = offlineTileCount,
        offlineProgress = offlineProgress,
        offlineError = offlineError,
        hintsCached = hintsCached,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun entity(
        id: String,
        name: String,
        description: String?,
        source: RouteSourceKind,
        localPath: String,
        bounds: GeoBounds,
        stats: RouteStats,
        profile: List<ElevationSample>,
        createdAtEpochMs: Long,
        offlineRequested: Boolean = false,
        offlineState: OfflineState = OfflineState.NONE,
        hintsCached: Boolean = false,
    ): RouteEntity = RouteEntity(
        id = id,
        name = name,
        description = description,
        sourceKind = source.name,
        localPath = localPath,
        south = bounds.south,
        west = bounds.west,
        north = bounds.north,
        east = bounds.east,
        distanceM = stats.distanceM,
        ascentM = stats.ascentM,
        descentM = stats.descentM,
        minEleM = stats.minEleM,
        maxEleM = stats.maxEleM,
        elevationProfileJson = encodeProfile(profile),
        offlineRequested = offlineRequested,
        offlineState = offlineState.name,
        hintsCached = hintsCached,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun encodeProfile(profile: List<ElevationSample>): String =
        buildJsonArray {
            for (s in profile) {
                val values = ArrayList<JsonPrimitive>(4)
                values += JsonPrimitive(s.distanceM)
                values += JsonPrimitive(s.eleM)
                s.lat?.let { values += JsonPrimitive(it) }
                s.lon?.let { values += JsonPrimitive(it) }
                add(JsonArray(values))
            }
        }.toString()

    fun decodeProfile(json: String): List<ElevationSample> = runCatching {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(json).jsonArray
        arr.map { pair ->
            val p = pair.jsonArray
            ElevationSample(
                distanceM = p[0].jsonPrimitive.double,
                eleM = p[1].jsonPrimitive.double,
                lat = p.getOrNull(2)?.jsonPrimitive?.double,
                lon = p.getOrNull(3)?.jsonPrimitive?.double,
            )
        }
    }.getOrDefault(emptyList())
}

