package com.rpbritton.mapapp.core.data.tiles

import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.MapThemeConfig
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import com.rpbritton.mapapp.core.model.layer.TrailsLayerConfig
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** Resolves the active profile's remote basemap and terrain sources. */
class MapSourceResolver(
    private val http: OkHttpClient = OkHttpClient.Builder().followRedirects(true).build(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val tileJsonTemplates = ConcurrentHashMap<String, String>()

    @Volatile
    private var snapshot = Snapshot(null, null, null, computeRevision(null, null, null))

    private data class Snapshot(
        val basemapUrl: String?,
        val trailsUrl: String?,
        val terrainUrl: String?,
        val revision: String,
    )

    val revision: String get() = snapshot.revision

    fun update(basemapUrl: String?, trailsUrl: String?, terrainUrl: String?) {
        snapshot = Snapshot(
            basemapUrl,
            trailsUrl,
            terrainUrl,
            computeRevision(basemapUrl, trailsUrl, terrainUrl),
        )
    }

    /** Configures sources from the active profile's layer settings and map theme. */
    fun updateFrom(settings: AppSettings, catalog: SportProfileCatalog) {
        val activeProfile = catalog.profile(settings.activeProfileKey)
        val activeLayers = settings.layersFor(activeProfile)
        val basemap = activeLayers.firstNotNullOfOrNull { it.config as? BasemapLayerConfig }
        val defaultBasemap = activeProfile.layers.firstNotNullOfOrNull { it.config as? BasemapLayerConfig }
        val basemapUrl = basemap?.tileUrl?.takeIf { it.isNotBlank() }
            ?: defaultBasemap?.tileUrl?.takeIf { it.isNotBlank() }
            ?: MapThemeConfig.DEFAULT_BASEMAP_URL
        val trails = activeLayers.firstNotNullOfOrNull { it.config as? TrailsLayerConfig }
        val defaultTrails = activeProfile.layers.firstNotNullOfOrNull { it.config as? TrailsLayerConfig }
        val trailsUrl = trails?.tileUrl?.takeIf { it.isNotBlank() }
            ?: defaultTrails?.tileUrl?.takeIf { it.isNotBlank() }
            ?: MapThemeConfig.DEFAULT_TRAILS_URL
        update(basemapUrl, trailsUrl, activeProfile.mapTheme.terrainUrl)
    }

    /** Returns null when the source has no configured URL. */
    suspend fun fetch(source: String, coord: TileCoord): TileFetch? {
        val snap = snapshot
        val url = when (source) {
            TileCatalog.SOURCE_BASEMAP -> snap.basemapUrl
            TileCatalog.SOURCE_TRAILS -> snap.trailsUrl
            TileCatalog.SOURCE_TERRAIN -> snap.terrainUrl
            else -> null
        }?.takeIf { it.isNotBlank() }
        return url?.let { fetchRemote(source, it, coord) } ?: TileFetch.NotFound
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
                    response.code == 204 || response.code == 404 -> TileFetch.NotFound
                    !response.isSuccessful -> TileFetch.Failure("Map source HTTP ${response.code}")
                    else -> {
                        val body = response.body ?: return@use TileFetch.Failure("Empty map tile response")
                        val bytes = body.bytes()
                        if (bytes.isEmpty()) return@use TileFetch.NotFound
                        val contentType = response.header("Content-Type").orEmpty().lowercase()
                        val isVector = source == TileCatalog.SOURCE_BASEMAP || source == TileCatalog.SOURCE_TRAILS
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
    @Synchronized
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

    companion object {
        fun computeRevision(basemapUrl: String?, trailsUrl: String?, terrainUrl: String?): String {
            val payload = "${basemapUrl.orEmpty()}|${trailsUrl.orEmpty()}|${terrainUrl.orEmpty()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            return digest.take(6).joinToString("") { "%02x".format(it) }
        }
    }
}
