package com.rpbritton.mapapp.core.data.tiles

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Fetches a tile from "the network" (or a bundled archive). */
fun interface TileUpstream {
    suspend fun fetch(source: String, coord: TileCoord): TileFetch
}

/** Fetches overlay (heatmap) tiles for one provider + period. */
interface OverlayTileSource {
    /** Cache key, e.g. `overlay:my-provider:weekly`. */
    val sourceKey: String

    suspend fun fetch(coord: TileCoord): TileFetch
}

fun interface OverlayTileSourceProvider {
    fun forSource(source: String): OverlayTileSource?
}

/**
 * Reader for the demo MBTiles archives bundled in assets. On first use the archives are copied to
 * filesDir so SQLite can open them read-only. In production these sources are replaced by a
 * configured remote XYZ endpoint (see [TileUpstream]); the rest of the app is unchanged.
 */
class DemoMbtilesUpstream(
    private val context: Context,
    private val demoDir: File,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) : TileUpstream {
    private val archiveNames = mapOf(
        TileCatalog.SOURCE_BASE to "vector.mbtiles",
        TileCatalog.SOURCE_TERRAIN to "dem.mbtiles",
        TileCatalog.SOURCE_CONTOURS to "contours.mbtiles",
    )
    private val mutex = Mutex()
    @Volatile private var prepared = false
    private val databases = HashMap<String, SQLiteDatabase>()
    private val formats = HashMap<String, TileFormat>()

    suspend fun prepare() {
        if (prepared) return
        mutex.withLock {
            if (prepared) return
            withContext(ioDispatcher) {
                demoDir.mkdirs()
                val stamp = File(demoDir, ".assets-version")
                val upToDate = stamp.exists() && stamp.readText() == ASSET_VERSION
                for ((source, assetName) in archiveNames) {
                    val target = File(demoDir, assetName)
                    if (!upToDate || !target.exists()) {
                        val tmp = File(demoDir, "$assetName.tmp")
                        context.assets.open("demo/tiles/$assetName").use { input ->
                            tmp.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                    val db = SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY)
                    databases[source] = db
                    formats[source] = readFormat(db)
                }
                stamp.writeText(ASSET_VERSION)
                prepared = true
            }
        }
    }

    /** True once the bundled archives have been installed and opened. */
    override suspend fun fetch(source: String, coord: TileCoord): TileFetch {
        prepare()
        return withContext(ioDispatcher) {
            val db = databases[source] ?: return@withContext TileFetch.NotFound
            val format = formats[source] ?: TileFormat.PNG
            db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ? LIMIT 1",
                arrayOf(coord.z.toString(), coord.x.toString(), coord.tmsY.toString()),
            ).use { c ->
                if (!c.moveToFirst()) return@withContext TileFetch.NotFound
                val bytes = c.getBlob(0) ?: return@withContext TileFetch.NotFound
                TileFetch.Data(TileData(bytes = bytes, format = format, gzip = format == TileFormat.MVT && TileData.isGzip(bytes)))
            }
        }
    }

    fun close() {
        databases.values.forEach { runCatching { it.close() } }
        databases.clear()
        prepared = false
    }

    companion object {
        const val ASSET_VERSION = "demo-tiles-v11"
    }

    private fun readFormat(db: SQLiteDatabase): TileFormat {
        val value = runCatching {
            db.rawQuery("SELECT value FROM metadata WHERE name = 'format' LIMIT 1", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return when (value?.lowercase()) {
            "pbf", "mvt" -> TileFormat.MVT
            "jpg", "jpeg" -> TileFormat.JPEG
            else -> TileFormat.PNG
        }
    }
}

/** Routes tile requests to configured map sources, bundled demo archives or overlay sources. */
class AppTileUpstream(
    private val demo: DemoMbtilesUpstream,
    private val mapSources: MapSourceResolver,
    private val overlays: OverlayTileSourceProvider,
) : TileUpstream {
    override suspend fun fetch(source: String, coord: TileCoord): TileFetch {
        if (TileCatalog.isOverlay(source)) {
            return overlays.forSource(source)?.fetch(coord) ?: TileFetch.NotFound
        }
        return mapSources.fetch(source, coord) ?: demo.fetch(source, coord)
    }
}
