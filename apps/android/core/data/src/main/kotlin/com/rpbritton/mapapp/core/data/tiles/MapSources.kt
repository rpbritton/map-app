package com.rpbritton.mapapp.core.data.tiles

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.rpbritton.mapapp.core.model.MapThemeConfig
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** One user-imported MBTiles archive replacing a bundled core map source. */
data class ImportedMapFile(
    val source: String,
    val file: File,
    val bytes: Long,
    val modifiedMs: Long,
)

/** Owns imported region MBTiles under `filesDir/maps`. */
class MapSourceRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "maps")

    private val _imported = MutableStateFlow<Map<String, ImportedMapFile>>(emptyMap())
    val imported: StateFlow<Map<String, ImportedMapFile>> = _imported.asStateFlow()

    init {
        migrateLegacyBaseFile()
        _imported.value = load()
    }

    fun fileFor(source: String): File? = File(dir, "$source.mbtiles").takeIf { it.isFile }

    suspend fun importMbtiles(source: String, uri: Uri): Result<ImportedMapFile> = withContext(Dispatchers.IO) {
        runCatching {
            require(source in TileCatalog.coreSources) { "Unknown map source '$source'" }
            dir.mkdirs()
            val tmp = File(dir, "$source.mbtiles.tmp")
            val input = appContext.contentResolver.openInputStream(uri)
                ?: error("Could not open selected file")
            input.use { stream ->
                tmp.outputStream().use { output -> stream.copyTo(output) }
            }
            validateMbtiles(tmp)
            val target = File(dir, "$source.mbtiles")
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "Could not save imported map data" }
            val updated = load()
            _imported.value = updated
            updated[source] ?: error("Imported map data missing")
        }.onFailure {
            File(dir, "$source.mbtiles.tmp").delete()
        }
    }

    suspend fun removeMbtiles(source: String): Boolean = withContext(Dispatchers.IO) {
        if (source !in TileCatalog.coreSources) return@withContext false
        val deleted = File(dir, "$source.mbtiles").delete()
        _imported.value = load()
        deleted
    }

    fun refresh() {
        _imported.value = load()
    }

    /** Earlier builds stored the custom MtbProfile archive as base.mbtiles; it is now the overlay pack. */
    private fun migrateLegacyBaseFile() {
        val legacy = File(dir, "base.mbtiles")
        val target = File(dir, "${TileCatalog.SOURCE_OSM}.mbtiles")
        if (!legacy.isFile || target.isFile) return
        if (!legacy.renameTo(target)) {
            runCatching { legacy.copyTo(target, overwrite = true); legacy.delete() }
        }
    }

    private fun load(): Map<String, ImportedMapFile> = TileCatalog.coreSources.mapNotNull { source ->
        val file = File(dir, "$source.mbtiles").takeIf { it.isFile } ?: return@mapNotNull null
        source to ImportedMapFile(source, file, file.length(), file.lastModified())
    }.toMap()

    private fun validateMbtiles(file: File) {
        require(file.length() > 0) { "Selected file is empty" }
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val hasTiles = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'tiles' LIMIT 1",
                null,
            ).use { it.moveToFirst() }
            require(hasTiles) { "Selected file is not an MBTiles archive" }
        } finally {
            db.close()
        }
    }
}

/** Resolves core map sources from profile remote URLs, imported MBTiles, or the bundled demo. */
class MapSourceResolver(
    private val repository: MapSourceRepository,
    private val http: OkHttpClient = OkHttpClient.Builder().followRedirects(true).build(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val tileJsonTemplates = ConcurrentHashMap<String, String>()
    private data class Snapshot(
        val theme: MapThemeConfig,
        val imported: Map<String, ImportedMapFile>,
        val revision: String,
    )

    private data class OpenArchive(val stamp: Long, val db: SQLiteDatabase, val format: TileFormat)

    private val archives = HashMap<String, OpenArchive>()

    @Volatile
    private var snapshot = Snapshot(MapThemeConfig(), repository.imported.value, computeRevision(MapThemeConfig(), repository.imported.value))

    val revision: String get() = snapshot.revision

    fun update(theme: MapThemeConfig, imported: Map<String, ImportedMapFile>) {
        snapshot = Snapshot(theme, imported, computeRevision(theme, imported))
        val current = imported.entries.associate { it.key to it.value.modifiedMs }
        synchronized(archives) {
            val stale = archives.entries.filter { (source, open) -> current[source] != open.stamp }
            stale.forEach { (source, open) ->
                archives.remove(source)
                runCatching { open.db.close() }
            }
        }
    }

    /** Returns null when the source has no imported/remote override and should use bundled demo tiles. */
    suspend fun fetch(source: String, coord: TileCoord): TileFetch? {
        val snap = snapshot
        snap.imported[source]?.let { imported -> return fetchMbtiles(source, imported, coord) }
        val url = when (source) {
            TileCatalog.SOURCE_BASEMAP -> snap.theme.basemapUrl
            TileCatalog.SOURCE_OSM -> snap.theme.overlayUrl
            TileCatalog.SOURCE_TERRAIN -> snap.theme.terrainUrl
            TileCatalog.SOURCE_CONTOURS -> snap.theme.contoursUrl
            else -> null
        }?.takeIf { it.isNotBlank() }
        if (url == null) return null
        return fetchRemote(source, url, coord)
    }

    private suspend fun fetchRemote(source: String, urlTemplate: String, coord: TileCoord): TileFetch = withContext(Dispatchers.IO) {
        try {
            val template = resolveTemplate(urlTemplate)
            val url = template
                .replace("{z}", coord.z.toString())
                .replace("{x}", coord.x.toString())
                .replace("{y}", coord.y.toString())
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "map-app")
                .header("Accept", "*/*")
                .build()
            http.newCall(request).execute().use { response ->
                when {
                    !response.isSuccessful -> TileFetch.Failure("Map source HTTP ${response.code}")
                    else -> {
                        val body = response.body ?: return@use TileFetch.Failure("Empty map tile response")
                        val bytes = body.bytes()
                        if (bytes.isEmpty()) return@use TileFetch.NotFound
                        val contentType = response.header("Content-Type").orEmpty().lowercase()
                        val isVector = source == TileCatalog.SOURCE_BASEMAP || source == TileCatalog.SOURCE_OSM
                        val format = when {
                            "protobuf" in contentType -> TileFormat.MVT
                            "jpeg" in contentType || "jpg" in contentType -> TileFormat.JPEG
                            "png" in contentType -> TileFormat.PNG
                            isVector -> TileFormat.MVT
                            else -> TileFormat.PNG
                        }
                        TileFetch.Data(
                            TileData(
                                bytes = bytes,
                                format = format,
                                gzip = format == TileFormat.MVT && TileData.isGzip(bytes),
                            ),
                        )
                    }
                }
            }
        } catch (e: Exception) {
            TileFetch.Failure("Map source request failed: ${e.message}")
        }
    }

    /**
     * Resolves a profile map URL. XYZ templates pass through; URLs without placeholders are
     * fetched as TileJSON and their first tile template is cached in memory.
     */
    private fun resolveTemplate(url: String): String {
        if (url.contains("{z}") && url.contains("{x}") && url.contains("{y}")) return url
        if ('{' in url) error("Map source URL has incomplete XYZ placeholders")
        tileJsonTemplates[url]?.let { return it }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "map-app")
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "TileJSON HTTP ${response.code}" }
            val body = response.body?.string() ?: error("Empty TileJSON response")
            val tiles = json.parseToJsonElement(body).jsonObject["tiles"]?.jsonArray
                ?: error("TileJSON has no tiles")
            val template = tiles.firstOrNull()?.jsonPrimitive?.content
                ?: error("TileJSON has an empty tiles list")
            check(template.contains("{z}") && template.contains("{x}") && template.contains("{y}")) {
                "TileJSON tile template is incomplete"
            }
            tileJsonTemplates[url] = template
            return template
        }
    }

    private fun fetchMbtiles(source: String, imported: ImportedMapFile, coord: TileCoord): TileFetch {
        val archive = synchronized(archives) {
            val existing = archives[source]
            if (existing != null && existing.stamp == imported.modifiedMs) {
                existing
            } else {
                runCatching {
                    existing?.db?.close()
                    val db = SQLiteDatabase.openDatabase(imported.file.path, null, SQLiteDatabase.OPEN_READONLY)
                    OpenArchive(imported.modifiedMs, db, readFormat(db)).also { archives[source] = it }
                }.getOrNull()
            }
        } ?: return TileFetch.NotFound
        return try {
            archive.db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ? LIMIT 1",
                arrayOf(coord.z.toString(), coord.x.toString(), coord.tmsY.toString()),
            ).use { c ->
                if (!c.moveToFirst()) return TileFetch.NotFound
                val bytes = c.getBlob(0) ?: return TileFetch.NotFound
                TileFetch.Data(
                    TileData(
                        bytes = bytes,
                        format = archive.format,
                        gzip = archive.format == TileFormat.MVT && TileData.isGzip(bytes),
                    ),
                )
            }
        } catch (e: Exception) {
            TileFetch.Failure("Could not read imported map tile: ${e.message}")
        }
    }

    private fun readFormat(db: SQLiteDatabase): TileFormat {
        val value = runCatching {
            db.rawQuery("SELECT value FROM metadata WHERE name = 'format' LIMIT 1", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.lowercase()
        return when (value) {
            "pbf", "mvt" -> TileFormat.MVT
            "jpg", "jpeg" -> TileFormat.JPEG
            else -> TileFormat.PNG
        }
    }

    companion object {
        fun computeRevision(theme: MapThemeConfig, imported: Map<String, ImportedMapFile>): String {
            val payload = buildString {
                append(theme.basemapUrl.orEmpty()).append('|')
                append(theme.overlayUrl.orEmpty()).append('|')
                append(theme.terrainUrl.orEmpty()).append('|')
                append(theme.contoursUrl.orEmpty())
                for (entry in imported.toSortedMap().entries) {
                    append('|').append(entry.key).append(':')
                        .append(entry.value.bytes).append(':').append(entry.value.modifiedMs)
                }
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            return digest.take(6).joinToString("") { "%02x".format(it) }
        }
    }
}
