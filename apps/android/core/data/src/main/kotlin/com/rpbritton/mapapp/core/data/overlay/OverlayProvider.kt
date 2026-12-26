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
    /** WebView user agent captured by the app; sent only for authenticated requests. */
    private val userAgent: String? = null,
    /** Minimum delay between outbound requests for this auth session. */
    private val minRequestIntervalMs: Long = DEFAULT_MIN_REQUEST_INTERVAL_MS,
) : OverlayProvider {
    override val id: String get() = config.id
    override val name: String get() = config.name

    private val domain: String = config.resolvedCookieDomain()
    private val authenticated: Boolean get() = !config.loginUrl.isNullOrBlank()
    private val rateLock = Any()
    private var nextRequestAtMs = 0L

    private suspend fun waitForRateLimit() {
        if (minRequestIntervalMs <= 0L) return
        val waitMs = synchronized(rateLock) {
            val now = System.currentTimeMillis()
            val allowedAt = maxOf(now, nextRequestAtMs)
            nextRequestAtMs = allowedAt + minRequestIntervalMs
            allowedAt - now
        }
        if (waitMs > 0L) kotlinx.coroutines.delay(waitMs)
    }

    override suspend fun fetchHeatmapTile(tileUrl: String, z: Int, x: Int, y: Int): ByteArray? {
        if (tileUrl.isBlank()) return null
        return withContext(Dispatchers.IO) {
            try {
                val url = tileUrl
                    .replace("{z}", z.toString())
                    .replace("{x}", x.toString())
                    .replace("{y}", y.toString())
                waitForRateLimit()
                val request = Request.Builder()
                    .url(url)
                    .browserHeaders(
                        url = url,
                        accept = "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
                        destination = "image",
                        mode = "no-cors",
                    )
                    .applyCookie()
                    .build()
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
                waitForRateLimit()
                val request = Request.Builder()
                    .url(expanded)
                    .browserHeaders(
                        url = expanded,
                        accept = "application/geo+json,application/json,*/*;q=0.8",
                        destination = "empty",
                        mode = "cors",
                    )
                    .applyCookie()
                    .build()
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

    /**
     * Uses the same WebView session fingerprints for authenticated endpoints. Unauthenticated
     * layers keep the honest OkHttp client identity (important for public tile services).
     */
    private fun Request.Builder.browserHeaders(
        url: String,
        accept: String,
        destination: String,
        mode: String,
    ): Request.Builder {
        if (authenticated) {
            userAgent?.takeIf { it.isNotBlank() }?.let { header("User-Agent", it) }
            header("Accept", accept)
            header("Accept-Language", "en-US,en;q=0.9")
            val login = config.loginUrl?.takeIf { it.isNotBlank() }
            if (login != null) {
                header("Referer", login)
                val site = if (sameSite(url, login)) "same-site" else "cross-site"
                header("Sec-Fetch-Site", site)
                if (mode == "cors") {
                    originOf(login)?.takeIf { !sameHost(url, login) }?.let { header("Origin", it) }
                }
            }
            header("Sec-Fetch-Dest", destination)
            header("Sec-Fetch-Mode", mode)
        }
        for ((key, value) in config.requestHeaders) header(key, value)
        return this
    }

    companion object {
        const val DEFAULT_MIN_REQUEST_INTERVAL_MS = 80L

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .build()

        private fun host(url: String): String = hostOfUrlTemplate(url).lowercase().trimEnd('.')

        private fun sameHost(first: String, second: String): Boolean = host(first) == host(second)

        private fun sameSite(first: String, second: String): Boolean {
            fun site(url: String): String {
                val labels = host(url).split('.').filter { it.isNotEmpty() }
                return if (labels.size <= 2) labels.joinToString(".") else labels.takeLast(2).joinToString(".")
            }
            return site(first) == site(second)
        }

        private fun originOf(url: String): String? {
            val scheme = url.substringBefore("://", missingDelimiterValue = "")
            if (scheme.isBlank()) return null
            return "$scheme://${host(url)}"
        }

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
    private val segmentsAsset: String = "demo/segments.geojson",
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
            val text = runCatching { context.assets.open(segmentsAsset).bufferedReader().use { it.readText() } }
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
