package com.rpbritton.mapapp.core.data.overlay

import android.content.Context
import com.rpbritton.mapapp.core.data.tiles.OverlayTileSource
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.OverlayProviderConfig
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.hostOfUrlTemplate
import com.rpbritton.mapapp.core.model.normalizedCookieDomain
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.TrailSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Provider auth failure (HTTP 401/403). UI responds with a one-tap WebView reconnect. */
class OverlayAuthException(message: String, val status: Int) : Exception(message)

/** Any other provider failure. */
class OverlayRequestException(message: String, val status: Int? = null, cause: Throwable? = null) : Exception(message, cause)

/** Stores session cookies captured from the provider's WebView login flow. */
interface CookieStore {
    fun cookieFor(domain: String): String?
    fun save(domain: String, cookieHeader: String)
    fun clear(domain: String)
}

/**
 * The pluggable boundary between map-app and any third-party trail overlay. A provider holds the
 * shared auth/cookie configuration; each heatmap layer passes its own inline tile URL template.
 */
interface OverlayProvider {
    val id: String
    val name: String
    suspend fun fetchHeatmapTile(tileUrl: String, z: Int, x: Int, y: Int): ByteArray?
    suspend fun fetchSegments(bounds: GeoBounds): List<TrailSegment>
}

/**
 * Generic HTTP provider: expands the layer's inline XYZ URL template and attaches cookies for the
 * provider's configured cookie domain.
 */
class GenericOverlayProvider(
    private val config: OverlayProviderConfig,
    private val cookies: CookieStore,
    private val http: OkHttpClient = defaultHttpClient(),
) : OverlayProvider {
    override val id: String get() = config.id
    override val name: String get() = config.name

    private val domain: String = config.resolvedCookieDomain()

    override suspend fun fetchHeatmapTile(tileUrl: String, z: Int, x: Int, y: Int): ByteArray? {
        if (tileUrl.isBlank()) return null
        return withContext(Dispatchers.IO) {
            try {
                val url = tileUrl
                    .replace("{z}", z.toString())
                    .replace("{x}", x.toString())
                    .replace("{y}", y.toString())
                val request = Request.Builder().url(url).applyCookie().build()
                http.newCall(request).execute().use { response ->
                    when {
                        response.code == 401 || response.code == 403 ->
                            throw OverlayAuthException("Overlay provider rejected tile request (HTTP ${response.code})", response.code)
                        response.code == 404 || response.code == 204 -> null
                        !response.isSuccessful ->
                            throw OverlayRequestException("Overlay tile request failed (HTTP ${response.code})", response.code)
                        else -> response.body?.bytes()
                    }
                }
            } catch (e: OverlayAuthException) {
                throw e
            } catch (e: OverlayRequestException) {
                throw e
            } catch (e: Exception) {
                throw OverlayRequestException("Overlay tile request failed: ${e.message}", cause = e)
            }
        }
    }

    override suspend fun fetchSegments(bounds: GeoBounds): List<TrailSegment> {
        val url = config.segmentsUrl?.takeIf { it.isNotBlank() } ?: return emptyList()
        val expanded = expandSegmentsUrl(url, bounds)
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(expanded).applyCookie().build()
                http.newCall(request).execute().use { response ->
                    when {
                        response.code == 401 || response.code == 403 ->
                            throw OverlayAuthException("Overlay provider rejected segments request (HTTP ${response.code})", response.code)
                        !response.isSuccessful -> emptyList()
                        else -> TrailSegmentsCodec.parse(response.body?.string().orEmpty(), bounds)
                    }
                }
            } catch (e: OverlayAuthException) {
                throw e
            } catch (e: OverlayRequestException) {
                throw e
            } catch (e: Exception) {
                throw OverlayRequestException("Overlay segments request failed: ${e.message}", cause = e)
            }
        }
    }

    private fun Request.Builder.applyCookie(): Request.Builder {
        val cookie = cookies.cookieFor(domain)
        if (!cookie.isNullOrBlank()) header("Cookie", cookie)
        return this
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .build()

        /** Extracts the host from a URL template, tolerating `{z}/{x}/{y}` placeholders. */
        fun hostOf(urlTemplate: String): String = hostOfUrlTemplate(urlTemplate)

        /** Expands optional bbox placeholders so a live segments endpoint can query a viewport. */
        fun expandSegmentsUrl(url: String, bounds: GeoBounds): String {
            val west = String.format(java.util.Locale.US, "%.6f", bounds.west)
            val south = String.format(java.util.Locale.US, "%.6f", bounds.south)
            val east = String.format(java.util.Locale.US, "%.6f", bounds.east)
            val north = String.format(java.util.Locale.US, "%.6f", bounds.north)
            return url
                .replace("{west}", west)
                .replace("{south}", south)
                .replace("{east}", east)
                .replace("{north}", north)
                .replace("{bbox}", "$west,$south,$east,$north")
        }
    }
}

/** Cookie scope for auth: explicit cookie domain, login host, or segments endpoint host. */
fun OverlayProviderConfig.resolvedCookieDomain(): String =
    normalizedCookieDomain(loginUrl, cookieDomain)
        ?: segmentsUrl?.takeIf { it.isNotBlank() }?.let { hostOfUrlTemplate(it) }
        ?: ""

/**
 * Bundled mock provider. For `demo://` layer templates it maps the URL path under `assets/demo/`
 * (for example `demo://heatmap/yearly/{z}/{x}/{y}.png` -> `assets/demo/heatmap/yearly/...`) and
 * it supplies bundled trail segments when no remote source defines a segments URL.
 */
class DemoOverlayProvider(
    private val context: Context,
    private val config: OverlayProviderConfig? = null,
) : OverlayProvider {
    override val id: String = config?.id ?: DEMO_ID
    override val name: String = config?.name ?: "Demo trail flow (bundled)"

    @Volatile private var cached: List<TrailSegment>? = null

    override suspend fun fetchHeatmapTile(tileUrl: String, z: Int, x: Int, y: Int): ByteArray? {
        if (!tileUrl.startsWith(DEMO_SCHEME)) return null
        val assetPath = tileUrl
            .removePrefix(DEMO_SCHEME)
            .replace("{z}", z.toString())
            .replace("{x}", x.toString())
            .replace("{y}", y.toString())
        return withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("demo/$assetPath").use { it.readBytes() }
            }.getOrNull()
        }
    }

    override suspend fun fetchSegments(bounds: GeoBounds): List<TrailSegment> {
        val all = cached ?: withContext(Dispatchers.IO) {
            val text = runCatching { context.assets.open("demo/segments.geojson").bufferedReader().use { it.readText() } }
                .getOrNull() ?: return@withContext emptyList()
            TrailSegmentsCodec.parse(text)
        }.also { cached = it }
        return all.filter { it.bounds.intersects(bounds) }
    }

    companion object {
        const val DEMO_ID = "demo"
        const val DEMO_SCHEME = "demo://"
    }
}

/** Adapts one inline heatmap URL source into cache-friendly [TileFetch] results. */
class ProviderBackedOverlayTileSource(
    override val sourceKey: String,
    private val provider: OverlayProvider,
    private val tileUrl: String,
    private val format: TileFormat,
    private val onAuthRequired: (OverlayAuthException) -> Unit,
    private val onOtherError: (Throwable) -> Unit = {},
) : OverlayTileSource {
    override suspend fun fetch(coord: TileCoord): TileFetch {
        return try {
            val bytes = provider.fetchHeatmapTile(tileUrl, coord.z, coord.x, coord.y) ?: return TileFetch.NotFound
            TileFetch.Data(
                TileData(
                    bytes = bytes,
                    format = format,
                    gzip = format == TileFormat.MVT && TileData.isGzip(bytes),
                ),
            )
        } catch (e: OverlayAuthException) {
            onAuthRequired(e)
            TileFetch.AuthRequired(e.message ?: "Authentication required")
        } catch (e: OverlayRequestException) {
            onOtherError(e)
            TileFetch.Failure(e.message ?: "Overlay request failed")
        }
    }
}
