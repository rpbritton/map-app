package com.rpbritton.mapapp.core.data.tiles

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.TileKey
import com.rpbritton.mapapp.core.model.TileStoreStats
import com.rpbritton.mapapp.core.model.TileCoord

/** Result of dropping all tile pins for a route. */
data class ReleaseResult(
    val refsRemoved: Int,
    val tilesDeleted: Int,
    val bytesFreed: Long,
)

/**
 * Shared tile cache + offline pin bookkeeping.
 *
 * Every cached tile lives in one table keyed by (source, z, x, y). Offline routes hold references
 * in [tile_refs]; a tile is never removed while at least one route references it. Unreferenced
 * tiles form a browser cache that can be evicted by LRU.
 */
interface TileStore {
    fun get(key: TileKey): TileData?

    /** Stores (or replaces) a tile without pinning it. */
    fun put(key: TileKey, tile: TileData)

    /** Pins [keys] for [routeId]. Idempotent. */
    fun pin(routeId: String, keys: List<TileKey>)

    fun isPinned(routeId: String, key: TileKey): Boolean

    fun routeTileCount(routeId: String): Int

    /** Total stored bytes of tiles referenced by [routeId]. */
    fun routeBytes(routeId: String): Long

    /** Removes all pins for [routeId] and deletes tiles no other route references. */
    fun releaseRoute(routeId: String): ReleaseResult

    fun stats(): TileStoreStats

    /** Removes unpinned tiles, oldest-used first, until the cache is at or below [maxBytes]. */
    fun evictUnpinned(maxBytes: Long): Int

    fun clearUnpinned(): Int

    /** Reclaims disk pages left behind by deletes/evictions (SQLite VACUUM + WAL checkpoint). */
    fun compact()

    fun close()
}

class SqliteTileStore(
    context: Context,
    dbName: String = "tiles.db",
) : TileStore {
    private val helper = Helper(context.applicationContext, dbName)
    private val db: SQLiteDatabase get() = helper.writableDatabase
    private var clock = 0L

    private fun nextTick(): Long {
        clock = maxOf(System.currentTimeMillis(), clock + 1)
        return clock
    }

    @Synchronized
    override fun get(key: TileKey): TileData? {
        val k = key
        db.query(
            "tiles",
            arrayOf("data", "format", "gzip"),
            "source = ? AND z = ? AND x = ? AND y = ?",
            arrayOf(k.source, k.z.toString(), k.x.toString(), k.y.toString()),
            null, null, null, "1",
        ).use { c ->
            if (!c.moveToFirst()) return null
            val data = c.getBlob(0)
            val format = TileFormat.entries.firstOrNull { it.name == c.getString(1) } ?: TileFormat.PNG
            val gzip = c.getInt(2) != 0
            db.update(
                "tiles",
                ContentValues().apply { put("last_used", nextTick()) },
                "source = ? AND z = ? AND x = ? AND y = ?",
                arrayOf(k.source, k.z.toString(), k.x.toString(), k.y.toString()),
            )
            return TileData(data, format, gzip)
        }
    }

    @Synchronized
    override fun put(key: TileKey, tile: TileData) {
        db.insertWithOnConflict(
            "tiles",
            null,
            ContentValues().apply {
                put("source", key.source)
                put("z", key.z)
                put("x", key.x)
                put("y", key.y)
                put("data", tile.bytes)
                put("format", tile.format.name)
                put("gzip", if (tile.gzip) 1 else 0)
                put("size", tile.bytes.size)
                put("last_used", nextTick())
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    override fun pin(routeId: String, keys: List<TileKey>) {
        val d = db
        d.beginTransaction()
        try {
            val cv = ContentValues()
            for (k in keys) {
                cv.clear()
                cv.put("source", k.source)
                cv.put("z", k.z)
                cv.put("x", k.x)
                cv.put("y", k.y)
                cv.put("route_id", routeId)
                d.insertWithOnConflict("tile_refs", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    @Synchronized
    override fun isPinned(routeId: String, key: TileKey): Boolean =
        db.rawQuery(
            "SELECT 1 FROM tile_refs WHERE source = ? AND z = ? AND x = ? AND y = ? AND route_id = ? LIMIT 1",
            arrayOf(key.source, key.z.toString(), key.x.toString(), key.y.toString(), routeId),
        ).use { it.moveToFirst() }

    @Synchronized
    override fun routeTileCount(routeId: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM tile_refs WHERE route_id = ?", arrayOf(routeId)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    @Synchronized
    override fun routeBytes(routeId: String): Long =
        db.rawQuery(
            """
            SELECT COALESCE(SUM(t.size), 0) FROM tile_refs r
            JOIN tiles t ON t.source = r.source AND t.z = r.z AND t.x = r.x AND t.y = r.y
            WHERE r.route_id = ?
            """.trimIndent(),
            arrayOf(routeId),
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

    @Synchronized
    override fun releaseRoute(routeId: String): ReleaseResult {
        val d = db
        d.beginTransaction()
        try {
            val keys = ArrayList<TileKey>()
            d.rawQuery("SELECT source, z, x, y FROM tile_refs WHERE route_id = ?", arrayOf(routeId)).use { c ->
                while (c.moveToNext()) {
                    keys += TileKey(c.getString(0), TileCoord(c.getInt(1), c.getInt(2), c.getInt(3)))
                }
            }
            val refsRemoved = d.delete("tile_refs", "route_id = ?", arrayOf(routeId))
            var tilesDeleted = 0
            var bytesFreed = 0L
            for (k in keys) {
                val args = arrayOf(k.source, k.z.toString(), k.x.toString(), k.y.toString())
                val stillReferenced = d.rawQuery(
                    "SELECT 1 FROM tile_refs WHERE source = ? AND z = ? AND x = ? AND y = ? LIMIT 1",
                    args,
                ).use { it.moveToFirst() }
                if (!stillReferenced) {
                    bytesFreed += d.rawQuery(
                        "SELECT COALESCE(size, 0) FROM tiles WHERE source = ? AND z = ? AND x = ? AND y = ?",
                        args,
                    ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                    tilesDeleted += d.delete(
                        "tiles",
                        "source = ? AND z = ? AND x = ? AND y = ?",
                        args,
                    )
                }
            }
            d.setTransactionSuccessful()
            return ReleaseResult(refsRemoved, tilesDeleted, bytesFreed)
        } finally {
            d.endTransaction()
        }
    }

    @Synchronized
    override fun stats(): TileStoreStats {
        val totalTiles = db.rawQuery("SELECT COUNT(*), COALESCE(SUM(size), 0) FROM tiles", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) to c.getLong(1) else 0 to 0L
        }
        val pinned = db.rawQuery(
            """
            SELECT COUNT(*), COALESCE(SUM(t.size), 0)
            FROM tiles t
            WHERE EXISTS (
                SELECT 1 FROM tile_refs r
                WHERE r.source = t.source AND r.z = t.z AND r.x = t.x AND r.y = t.y
            )
            """.trimIndent(),
            null,
        ).use { c -> if (c.moveToFirst()) c.getInt(0) to c.getLong(1) else 0 to 0L }
        return TileStoreStats(totalTiles.first, totalTiles.second, pinned.first, pinned.second)
    }

    @Synchronized
    override fun evictUnpinned(maxBytes: Long): Int {
        val unpinnedBytes = db.rawQuery(
            """
            SELECT COALESCE(SUM(t.size), 0) FROM tiles t
            WHERE NOT EXISTS (
                SELECT 1 FROM tile_refs r
                WHERE r.source = t.source AND r.z = t.z AND r.x = t.x AND r.y = t.y
            )
            """.trimIndent(),
            null,
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        var excess = unpinnedBytes - maxBytes
        if (excess <= 0) return 0
        var deleted = 0
        val d = db
        d.beginTransaction()
        try {
            d.rawQuery(
                """
                SELECT t.source, t.z, t.x, t.y, t.size FROM tiles t
                WHERE NOT EXISTS (
                    SELECT 1 FROM tile_refs r
                    WHERE r.source = t.source AND r.z = t.z AND r.x = t.x AND r.y = t.y
                )
                ORDER BY t.last_used ASC
                """.trimIndent(),
                null,
            ).use { c ->
                while (c.moveToNext() && excess > 0) {
                    val source = c.getString(0)
                    val z = c.getInt(1)
                    val x = c.getInt(2)
                    val y = c.getInt(3)
                    val size = c.getLong(4)
                    deleted += d.delete(
                        "tiles",
                        "source = ? AND z = ? AND x = ? AND y = ?",
                        arrayOf(source, z.toString(), x.toString(), y.toString()),
                    )
                    excess -= size
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
        return deleted
    }

    @Synchronized
    override fun clearUnpinned(): Int {
        val d = db
        val deleted = d.delete(
            "tiles",
            "NOT EXISTS (SELECT 1 FROM tile_refs r WHERE r.source = tiles.source AND r.z = tiles.z AND r.x = tiles.x AND r.y = tiles.y)",
            null,
        )
        return deleted
    }

    @Synchronized
    override fun compact() {
        val d = db
        d.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        d.execSQL("VACUUM")
        d.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
    }

    @Synchronized
    override fun close() = helper.close()

    private class Helper(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            db.enableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE tiles (
                    source TEXT NOT NULL,
                    z INTEGER NOT NULL,
                    x INTEGER NOT NULL,
                    y INTEGER NOT NULL,
                    data BLOB NOT NULL,
                    format TEXT NOT NULL,
                    gzip INTEGER NOT NULL,
                    size INTEGER NOT NULL,
                    last_used INTEGER NOT NULL,
                    PRIMARY KEY (source, z, x, y)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX idx_tiles_last_used ON tiles(last_used)")
            db.execSQL(
                """
                CREATE TABLE tile_refs (
                    source TEXT NOT NULL,
                    z INTEGER NOT NULL,
                    x INTEGER NOT NULL,
                    y INTEGER NOT NULL,
                    route_id TEXT NOT NULL,
                    PRIMARY KEY (source, z, x, y, route_id)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX idx_tile_refs_route ON tile_refs(route_id)")
            db.execSQL("CREATE INDEX idx_tile_refs_key ON tile_refs(source, z, x, y)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}

/** In-memory store used by tests and by previews. */
class InMemoryTileStore : TileStore {
    private data class Stored(val tile: TileData, var lastUsed: Long)
    private data class Key(val source: String, val z: Int, val x: Int, val y: Int)

    private val tiles = LinkedHashMap<Key, Stored>()
    private val refs = HashMap<String, MutableSet<Key>>()
    private var tick = 0L

    private fun key(k: TileKey) = Key(k.source, k.z, k.x, k.y)

    @Synchronized
    override fun get(key: TileKey): TileData? {
        val s = tiles[key(key)] ?: return null
        s.lastUsed = tick++
        return s.tile
    }

    @Synchronized
    override fun put(key: TileKey, tile: TileData) {
        tiles[key(key)] = Stored(tile, tick++)
    }

    @Synchronized
    override fun pin(routeId: String, keys: List<TileKey>) {
        val set = refs.getOrPut(routeId) { HashSet() }
        keys.forEach { set += key(it) }
    }

    @Synchronized
    override fun isPinned(routeId: String, key: TileKey): Boolean = refs[routeId]?.contains(key(key)) == true

    @Synchronized
    override fun routeTileCount(routeId: String): Int = refs[routeId]?.size ?: 0

    @Synchronized
    override fun routeBytes(routeId: String): Long {
        val set = refs[routeId] ?: return 0L
        return set.sumOf { k -> tiles[k]?.tile?.bytes?.size?.toLong() ?: 0L }
    }

    @Synchronized
    override fun releaseRoute(routeId: String): ReleaseResult {
        val keys = refs.remove(routeId) ?: return ReleaseResult(0, 0, 0)
        var deleted = 0
        var bytes = 0L
        for (k in keys) {
            val otherRef = refs.values.any { k in it }
            if (!otherRef) {
                tiles.remove(k)?.let {
                    deleted++
                    bytes += it.tile.bytes.size
                }
            }
        }
        return ReleaseResult(keys.size, deleted, bytes)
    }

    @Synchronized
    override fun stats(): TileStoreStats {
        val pinned = tiles.entries.filter { (k, _) -> refs.values.any { k in it } }
        val pinnedBytes = pinned.sumOf { it.value.tile.bytes.size.toLong() }
        return TileStoreStats(
            totalTiles = tiles.size,
            totalBytes = tiles.values.sumOf { it.tile.bytes.size.toLong() },
            pinnedTiles = pinned.size,
            pinnedBytes = pinnedBytes,
        )
    }

    @Synchronized
    override fun evictUnpinned(maxBytes: Long): Int {
        val unpinned = tiles.entries
            .filter { (k, _) -> refs.values.none { k in it } }
            .sortedBy { it.value.lastUsed }
        var total = unpinned.sumOf { it.value.tile.bytes.size.toLong() }
        var deleted = 0
        for ((k, v) in unpinned) {
            if (total <= maxBytes) break
            tiles.remove(k)
            total -= v.tile.bytes.size
            deleted++
        }
        return deleted
    }

    @Synchronized
    override fun clearUnpinned(): Int {
        val unpinned = tiles.keys.filter { k -> refs.values.none { k in it } }
        unpinned.forEach { tiles.remove(it) }
        return unpinned.size
    }

    override fun compact() = Unit

    override fun close() = Unit
}

