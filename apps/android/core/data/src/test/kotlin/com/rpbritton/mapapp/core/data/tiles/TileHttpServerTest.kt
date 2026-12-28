package com.rpbritton.mapapp.core.data.tiles

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.TileKey
import java.net.HttpURLConnection
import java.net.URL
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Runs the real loopback HTTP server and talks to it with plain sockets/HttpURLConnection. */
class TileHttpServerTest {
    private data class Resp(val code: Int, val body: ByteArray, val headers: Map<String, String>)

    private lateinit var store: InMemoryTileStore
    private lateinit var server: TileHttpServer
    private val requested = ArrayList<TileKey>()
    private var upstreamHandler: (TileKey) -> TileFetch = { TileFetch.NotFound }

    private val upstream = TileUpstream { source, coord ->
        val key = TileKey(source, coord)
        requested += key
        upstreamHandler(key)
    }

    private val glyphs = object : GlyphSource {
        override fun glyph(fontStack: String, range: String): ByteArray? =
            if (fontStack == "Noto Sans Regular" && range == "0-255") byteArrayOf(10, 20, 30) else null
    }

    private val sprites = object : SpriteSource {
        override fun sprite(name: String): ByteArray? = when (name) {
            "mapapp.json" -> "{\"waypoint-pin\":{}}".toByteArray()
            "mapapp.png" -> byteArrayOf(1, 2, 3)
            else -> null
        }
    }

    @Before
    fun setUp() {
        store = InMemoryTileStore()
        startServer(overlayKey = { provider, hash -> "overlay:$provider:$hash" })
    }

    private fun startServer(overlayKey: (String, String) -> String?, isOnline: () -> Boolean = { true }) {
        server = TileHttpServer(
            tileStore = store,
            upstream = upstream,
            glyphs = glyphs,
            sprites = sprites,
            overlaySourceKey = overlayKey,
            isOnline = isOnline,
        )
        server.start()
    }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun get(path: String, method: String = "GET"): Resp {
        val url = URL("http://127.0.0.1:${server.port}$path")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.use { it.readBytes() } ?: ByteArray(0)
        val headers = conn.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.joinToString(",") }
        conn.disconnect()
        return Resp(code, body, headers)
    }

    private val gzipBytes = byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 1, 2, 3)
    private val tileKey = TileKey("base", TileCoord(14, 8625, 10625))
    private val tilePath = "/tiles/base/14/8625/10625.pbf"

    @Test
    fun `serves tile from upstream then from cache with correct headers`() {
        upstreamHandler = { TileFetch.Data(TileData(gzipBytes, TileFormat.MVT, gzip = true)) }

        val first = get(tilePath)
        assertThat(first.code).isEqualTo(200)
        assertThat(first.body).isEqualTo(gzipBytes)
        assertThat(first.headers["content-type"]).contains("application/x-protobuf")
        assertThat(first.headers["content-encoding"]).isEqualTo("gzip")
        assertThat(first.headers["x-map-app-source"]).isEqualTo("base")
        assertThat(requested).containsExactly(tileKey)
        assertThat(store.get(tileKey)).isNotNull()

        val second = get(tilePath)
        assertThat(second.code).isEqualTo(200)
        assertThat(second.body).isEqualTo(gzipBytes)
        assertThat(second.headers["content-encoding"]).isEqualTo("gzip")
        // No second upstream call: served from the shared cache.
        assertThat(requested).hasSize(1)
    }

    @Test
    fun `png tiles omit content-encoding`() {
        upstreamHandler = { TileFetch.Data(TileData(byteArrayOf(9, 8, 7), TileFormat.PNG, gzip = false)) }
        val resp = get("/tiles/dem/13/4312/5312.png")
        assertThat(resp.code).isEqualTo(200)
        assertThat(resp.headers["content-type"]).isEqualTo("image/png")
        assertThat(resp.headers["content-encoding"]).isNull()
        assertThat(resp.body).isEqualTo(byteArrayOf(9, 8, 7))
    }

    @Test
    fun `unknown tiles return 404 and are not cached`() {
        upstreamHandler = { TileFetch.NotFound }
        val first = get(tilePath)
        assertThat(first.code).isEqualTo(404)
        val second = get(tilePath)
        assertThat(second.code).isEqualTo(404)
        assertThat(requested).hasSize(2)
        assertThat(store.get(tileKey)).isNull()
    }

    @Test
    fun `auth errors surface as 401 json and are not cached`() {
        upstreamHandler = { TileFetch.AuthRequired("token expired") }
        val resp = get("/tiles/overlay/test/h1/12/2156/1438.png")
        assertThat(resp.code).isEqualTo(401)
        assertThat(String(resp.body)).contains("auth_required")
        assertThat(String(resp.body)).contains("token expired")
        assertThat(store.stats().totalTiles).isEqualTo(0)
        // Overlay requests are resolved through the alias to the active provider source key.
        assertThat(requested.single().source).isEqualTo("overlay:test:h1")
    }

    @Test
    fun `offline uncached tiles return 404 without calling upstream but cached tiles still serve`() {
        val cached = TileKey("base", TileCoord(14, 1, 2))
        store.put(cached, TileData(byteArrayOf(7, 8), TileFormat.MVT, gzip = false))
        server.stop()
        startServer(overlayKey = { _, _ -> null }, isOnline = { false })
        val hit = get("/tiles/base/14/1/2.pbf")
        assertThat(hit.code).isEqualTo(200)
        assertThat(hit.body).isEqualTo(byteArrayOf(7, 8))
        val miss = get(tilePath)
        assertThat(miss.code).isEqualTo(404)
        assertThat(requested).isEmpty()
    }

    @Test
    fun `upstream failures surface as 502`() {
        upstreamHandler = { TileFetch.Failure("boom") }
        val resp = get(tilePath)
        assertThat(resp.code).isEqualTo(502)
        assertThat(String(resp.body)).contains("boom")
    }

    @Test
    fun `overlay alias resolves active provider and 404s when none configured`() {
        upstreamHandler = { TileFetch.Data(TileData(byteArrayOf(1), TileFormat.PNG, gzip = false)) }
        val ok = get("/tiles/overlay/test/h2/11/1078/719.png")
        assertThat(ok.code).isEqualTo(200)
        assertThat(requested.single()).isEqualTo(TileKey("overlay:test:h2", TileCoord(11, 1078, 719)))

        server.stop()
        startServer(overlayKey = { _, _ -> null })
        assertThat(get("/tiles/overlay/test/h1/11/1078/719.png").code).isEqualTo(404)
        assertThat(get("/tiles/overlay/test/h2/11/1078/719.png").code).isEqualTo(404)
        assertThat(get("/tiles/overlay/test/h3/11/1078/719.png").code).isEqualTo(404)
    }

    @Test
    fun `glyphs are served from local fonts`() {
        val resp = get("/fonts/Noto%20Sans%20Regular/0-255.pbf")
        assertThat(resp.code).isEqualTo(200)
        assertThat(resp.body).isEqualTo(byteArrayOf(10, 20, 30))
        assertThat(resp.headers["content-type"]).contains("application/x-protobuf")
        assertThat(get("/fonts/Noto%20Sans%20Bold/0-255.pbf").code).isEqualTo(404)
    }

    @Test
    fun `sprites are served from local assets and traversal is rejected`() {
        val json = get("/sprites/mapapp.json")
        assertThat(json.code).isEqualTo(200)
        assertThat(json.headers["content-type"]).contains("application/json")
        assertThat(String(json.body)).contains("waypoint-pin")
        val png = get("/sprites/mapapp.png")
        assertThat(png.code).isEqualTo(200)
        assertThat(png.headers["content-type"]).contains("image/png")
        assertThat(png.body).isEqualTo(byteArrayOf(1, 2, 3))
        assertThat(get("/sprites/mapapp@2x.png").code).isEqualTo(404)
        assertThat(get("/sprites/..%2Fbase.json").code).isEqualTo(400)
    }

    @Test
    fun `health, bad coordinates and unknown routes`() {
        assertThat(get("/health").code).isEqualTo(200)
        assertThat(get("/tiles/base/14/99999/1.pbf").code).isEqualTo(400)
        assertThat(get("/tiles/base/14/1").code).isEqualTo(404) // missing y segment
        assertThat(get("/nope").code).isEqualTo(404)
        assertThat(get(tilePath, method = "POST").code).isEqualTo(405)
    }
}
