package com.rpbritton.mapapp.core.data.tiles

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.RasterColorStop
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileKey
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking

/** Supplies MapLibre glyph PBFs from local storage so labels work offline. */
interface GlyphSource {
    fun glyph(fontStack: String, range: String): ByteArray?
}

/** Reads bundled glyph PBFs from `assets/fonts/<fontStack>/<range>.pbf`. */
class AssetGlyphSource(context: Context) : GlyphSource {
    private val assets = context.applicationContext.assets

    override fun glyph(fontStack: String, range: String): ByteArray? =
        runCatching { assets.open("fonts/$fontStack/$range.pbf").use { it.readBytes() } }.getOrNull()
}

/** Supplies MapLibre sprite JSON/PNG files from local storage so icons render offline. */
interface SpriteSource {
    fun sprite(name: String): ByteArray?
}

/** Reads bundled sprites from `assets/map_style/sprites/<name>`. */
class AssetSpriteSource(context: Context) : SpriteSource {
    private val assets = context.applicationContext.assets

    override fun sprite(name: String): ByteArray? =
        runCatching { assets.open("map_style/sprites/$name").use { it.readBytes() } }.getOrNull()
}

/** 502 status; NanoHTTPD's Status enum stops at 5xx codes it knows about. */
private val STATUS_BAD_GATEWAY: NanoHTTPD.Response.IStatus = object : NanoHTTPD.Response.IStatus {
    override fun getDescription(): String = "502 Bad Gateway"
    override fun getRequestStatus(): Int = 502
}

/**
 * Loopback HTTP tile server consumed by MapLibre.
 *
 * Endpoints:
 *  - `/tiles/{source}/{z}/{x}/{y}.{ext}`: cache first, then upstream. For inline raster sources,
 *    `/tiles/overlay/{providerId}/{urlHash}/{z}/{x}/{y}.png` resolves the cache key through
 *    [overlaySourceKey]; [urlHash] is derived from the full inline tile URL.
 *  - `/fonts/{fontStack}/{range}.pbf`: bundled glyphs.
 *  - `/sprites/{name}`: bundled MapLibre sprite JSON/PNG.
 *  - `/health`: liveness probe.
 *
 * The server is intentionally synchronous per request (NanoHTTPD worker threads); the cache makes
 * the common path a single SQLite lookup.
 */
class TileHttpServer(
    private val tileStore: TileStore,
    private val upstream: TileUpstream,
    private val glyphs: GlyphSource,
    private val sprites: SpriteSource? = null,
    private val overlaySourceKey: (String, String) -> String? = { _, _ -> null },
    private val rasterGradient: (String) -> List<RasterColorStop>? = { null },
    private val isOnline: () -> Boolean = { true },
    hostname: String = "127.0.0.1",
    requestedPort: Int = 0,
) : NanoHTTPD(hostname, requestedPort) {

    /** The bound port (resolved after [start]). */
    val port: Int get() = listeningPort

    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.GET && session.method != Method.HEAD) {
            return text(Response.Status.METHOD_NOT_ALLOWED, "GET only")
        }
        val segments = session.uri.trim('/').split('/').map { decode(it) }
        return try {
            when (segments.firstOrNull()) {
                "health" -> text(Response.Status.OK, "ok")
                "tiles" -> serveTile(segments, headOnly = session.method == Method.HEAD)
                "fonts" -> serveFont(segments)
                "sprites" -> serveSprite(segments)
                else -> text(Response.Status.NOT_FOUND, "not found")
            }
        } catch (e: IllegalArgumentException) {
            text(Response.Status.BAD_REQUEST, "bad request: ${e.message}")
        } catch (e: Exception) {
            text(Response.Status.INTERNAL_ERROR, "server error: ${e.message}")
        }
    }

    private fun serveTile(segments: List<String>, headOnly: Boolean): Response {
        // tiles/{source}/{z}/{x}/{y}.{ext}
        // or tiles/overlay/{providerId}/{urlHash}/{z}/{x}/{y}.{ext}
        val requestedSource = segments.getOrNull(1) ?: return text(Response.Status.NOT_FOUND, "not found")
        val isOverlay = requestedSource == TileCatalog.SOURCE_OVERLAY_PREFIX
        val coordIndex = if (isOverlay) 4 else 2
        if (segments.size < coordIndex + 3) return text(Response.Status.NOT_FOUND, "not found")
        val z = segments[coordIndex].toIntOrNull() ?: return text(Response.Status.BAD_REQUEST, "bad z")
        val x = segments[coordIndex + 1].toIntOrNull() ?: return text(Response.Status.BAD_REQUEST, "bad x")
        val y = segments[coordIndex + 2].substringBefore('.').toIntOrNull() ?: return text(Response.Status.BAD_REQUEST, "bad y")
        val coord = TileCoord(z, x, y)

        val source = if (isOverlay) {
            val providerId = segments[2].takeIf { it.isNotBlank() }
                ?: return text(Response.Status.BAD_REQUEST, "bad overlay provider")
            val urlHash = segments[3].takeIf { it.isNotBlank() }
                ?: return text(Response.Status.BAD_REQUEST, "bad raster URL hash")
            overlaySourceKey(providerId, urlHash)
                ?: return text(Response.Status.NOT_FOUND, "no raster source '$providerId/$urlHash'")
        } else {
            requestedSource
        }
        val key = TileKey(source, coord)

        tileStore.get(key)?.let { return tileResponse(it, key, headOnly) }
        if (!isOnline()) {
            return text(Response.Status.NOT_FOUND, "tile not cached for offline use")
        }

        return when (val fetched = runBlocking { upstream.fetch(source, coord) }) {
            is TileFetch.Data -> {
                tileStore.put(key, fetched.tile)
                tileResponse(fetched.tile, key, headOnly)
            }
            TileFetch.NotFound -> text(Response.Status.NOT_FOUND, "tile not available")
            is TileFetch.AuthRequired -> json(
                Response.Status.UNAUTHORIZED,
                "{\"error\":\"auth_required\",\"detail\":\"${escapeJson(fetched.detail)}\"}",
            )
            is TileFetch.Failure -> text(STATUS_BAD_GATEWAY, "upstream error: ${fetched.message}")
        }
    }

    private fun serveSprite(segments: List<String>): Response {
        val raw = segments.getOrNull(1) ?: return text(Response.Status.NOT_FOUND, "not found")
        if (raw.contains("..") || raw.contains('/') || raw.contains('\\')) {
            return text(Response.Status.BAD_REQUEST, "bad sprite name")
        }
        val name = if ('.' in raw) raw else "$raw.json"
        val bytes = sprites?.sprite(name) ?: return text(Response.Status.NOT_FOUND, "sprite not found")
        val mime = when {
            name.endsWith(".json") -> "application/json"
            name.endsWith(".png") -> "image/png"
            else -> "application/octet-stream"
        }
        val response = NanoHTTPD.newFixedLengthResponse(
            Response.Status.OK,
            mime,
            ByteArrayInputStream(bytes),
            bytes.size.toLong(),
        )
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Cache-Control", "public, max-age=604800")
        return response
    }

    private fun serveFont(segments: List<String>): Response {
        // fonts/{fontStack}/{range}.pbf
        if (segments.size < 3) return text(Response.Status.NOT_FOUND, "not found")
        val fontStack = segments[1]
        val range = segments[2].removeSuffix(".pbf")
        val bytes = glyphs.glyph(fontStack, range) ?: return text(Response.Status.NOT_FOUND, "glyph not found")
        val gzip = TileData.isGzip(bytes)
        val response = NanoHTTPD.newFixedLengthResponse(
            Response.Status.OK,
            "application/x-protobuf",
            ByteArrayInputStream(bytes),
            bytes.size.toLong(),
        )
        if (gzip) response.addHeader("Content-Encoding", "gzip")
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Cache-Control", "public, max-age=604800")
        return response
    }

    private fun tileResponse(tile: TileData, key: TileKey, headOnly: Boolean): Response {
        val gradient = rasterGradient(key.source)?.takeIf { it.isNotEmpty() }
        val bytes = if (!headOnly && gradient != null && tile.format == com.rpbritton.mapapp.core.model.TileFormat.PNG) {
            RasterColorizer.apply(tile.bytes, gradient) ?: tile.bytes
        } else {
            tile.bytes
        }
        val body: java.io.InputStream =
            if (headOnly) ByteArrayInputStream(ByteArray(0)) else ByteArrayInputStream(bytes)
        val response = NanoHTTPD.newFixedLengthResponse(
            Response.Status.OK,
            tile.format.mimeType,
            body,
            bytes.size.toLong(),
        )
        if (tile.gzip) response.addHeader("Content-Encoding", "gzip")
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Cache-Control", "public, max-age=86400")
        response.addHeader("X-Map-App-Source", key.source)
        return response
    }

    private fun text(status: Response.IStatus, body: String): Response =
        NanoHTTPD.newFixedLengthResponse(status, "text/plain; charset=utf-8", body)

    private fun json(status: Response.IStatus, body: String): Response =
        NanoHTTPD.newFixedLengthResponse(status, "application/json", body)

    private fun decode(segment: String): String =
        runCatching { URLDecoder.decode(segment, "UTF-8") }.getOrDefault(segment)

    private fun escapeJson(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}

/** Lightweight connectivity check for the loopback tile server. */
class NetworkMonitor(context: Context) {
    private val appContext = context.applicationContext

    fun isOnline(): Boolean {
        val connectivity = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
