package com.rpbritton.mapapp.core.data.overlay

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.OverlayProviderConfig
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.TrailSegment
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test

class TrailSegmentsCodecTest {
    @Test
    fun `parses line strings, multi line strings and skips invalid features`() {
        val geojson = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"name":"Flow","id":"a"},"geometry":{"type":"LineString","coordinates":[[9.6,47.1],[9.61,47.1]]}},
              {"type":"Feature","properties":{"name":"Multi"},"geometry":{"type":"MultiLineString","coordinates":[[[9.6,47.1],[9.6,47.11]],[[9.7,47.2]]]}},
              {"type":"Feature","properties":{},"geometry":{"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,0]]]}},
              {"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[[9.6,47.1]]}}
            ]}
        """.trimIndent()
        val segments = TrailSegmentsCodec.parse(geojson)
        assertThat(segments).hasSize(2)
        assertThat(segments[0].id).isEqualTo("a")
        assertThat(segments[0].name).isEqualTo("Flow")
        assertThat(segments[0].points).hasSize(2)
        assertThat(segments[0].bearingDegrees).isWithin(1.0).of(90.0)
        assertThat(segments[1].id).isEqualTo("Multi-0")
        assertThat(segments[1].points).hasSize(2)
    }

    @Test
    fun `filters hints by bounds`() {
        val geojson = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"id":"near"},"geometry":{"type":"LineString","coordinates":[[9.6,47.1],[9.61,47.1]]}},
              {"type":"Feature","properties":{"id":"far"},"geometry":{"type":"LineString","coordinates":[[10.5,48.0],[10.6,48.0]]}}
            ]}
        """.trimIndent()
        val near = TrailSegmentsCodec.parse(geojson, GeoBounds(47.0, 9.5, 47.2, 9.7))
        assertThat(near.map { it.id }).containsExactly("near")
    }

    @Test
    fun `encode then parse round trips hints including bearing`() {
        val segments = listOf(
            TrailSegment("h1", listOf(LatLng(47.10, 9.60), LatLng(47.101, 9.605)), "Climb"),
            TrailSegment("h2", listOf(LatLng(47.10, 9.61), LatLng(47.10, 9.62)), null, bidirectional = true),
        )
        val encoded = TrailSegmentsCodec.encode(segments)
        val decoded = TrailSegmentsCodec.parse(encoded)
        assertThat(decoded).hasSize(2)
        assertThat(decoded[0].id).isEqualTo("h1")
        assertThat(decoded[0].name).isEqualTo("Climb")
        assertThat(decoded[0].points).isEqualTo(segments[0].points)
        assertThat(decoded[0].bearingDegrees).isWithin(0.5).of(segments[0].bearingDegrees)
        assertThat(decoded[0].bidirectional).isFalse()
        assertThat(decoded[1].name).isNull()
        assertThat(decoded[1].bidirectional).isTrue()
        assertThat(decoded[1].points).isEqualTo(segments[1].points)
    }

    @Test
    fun `empty and malformed collections yield no hints`() {
        assertThat(TrailSegmentsCodec.parse("""{"type":"FeatureCollection","features":[]}""")).isEmpty()
        assertThat(TrailSegmentsCodec.parse("""{"type":"FeatureCollection"}""")).isEmpty()
        assertThat(TrailSegmentsCodec.parse("<html>not geojson</html>")).isEmpty()
        assertThat(TrailSegmentsCodec.parse("""{"features":[1,{"geometry":"bad"}]}""")).isEmpty()
    }
}

 class WebViewSessionsTest {
    @Test
    fun `builds login, origin and cookie domain urls`() {
        assertThat(
            WebViewSessions.sessionUrls("https://login.example.com/maps?x=1", "example.com"),
        ).containsExactly(
            "https://login.example.com/maps?x=1",
            "https://login.example.com",
            "https://example.com",
            "https://www.example.com",
        ).inOrder()
        assertThat(WebViewSessions.sessionUrls(null, "example.com"))
            .containsExactly("https://example.com", "https://www.example.com").inOrder()
    }

    @Test
    fun `extracts unique cookie names and expiry headers for host and domain cookies`() {
        val names = WebViewSessions.cookieNames("session=abc; malformed; theme=dark; session=fresh")
        assertThat(names).containsExactly("session", "theme").inOrder()
        assertThat(WebViewSessions.expiryHeaders(listOf("session"), "example.com")).containsExactly(
            "session=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/",
            "session=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Domain=example.com",
            "session=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Domain=.example.com",
        ).inOrder()
    }
}

class OverlayProviderTest {
    private lateinit var server: MockWebServer
    private lateinit var cookies: InMemoryCookieStore
    private val http = OkHttpClient()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cookies = InMemoryCookieStore()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun config(
        segmentsUrl: String? = null,
        loginUrl: String? = null,
        cookieDomain: String? = null,
    ) = OverlayProviderConfig(
        id = "test-provider",
        name = "Test Provider",
        loginUrl = loginUrl,
        segmentsUrl = segmentsUrl,
        cookieDomain = cookieDomain ?: "127.0.0.1",
    )

    private fun tileUrl(key: String) = "http://127.0.0.1:${server.port}/heatmap/$key/{z}/{x}/{y}.png"

    @Test
    fun `expands template, sends stored cookies and returns bytes`() = runTest {
        val body = byteArrayOf(1, 2, 3, 4)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(body)))
        cookies.save("127.0.0.1", "session=abc; theme=dark")

        val provider = GenericOverlayProvider(config(), cookies, http)
        val bytes = provider.fetchHeatmapTile(tileUrl("weekly"), 14, 8625, 10625)
        assertThat(bytes).isEqualTo(body)

        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/heatmap/weekly/14/8625/10625.png")
        assertThat(request.getHeader("Cookie")).isEqualTo("session=abc; theme=dark")
        assertThat(provider.id).isEqualTo("test-provider")

        // Each layer can point at its own inline URL template.
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(byteArrayOf(7, 8))))
        val yearly = provider.fetchHeatmapTile(tileUrl("yearly"), 14, 8625, 10625)
        assertThat(yearly).isEqualTo(byteArrayOf(7, 8))
        assertThat(server.takeRequest().path).isEqualTo("/heatmap/yearly/14/8625/10625.png")

        val direct = GenericOverlayProvider(config(), cookies, http)
        assertThat(direct.fetchHeatmapTile("", 1, 2, 3)).isNull()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(byteArrayOf(5))))
        assertThat(provider.fetchHeatmapTile(tileUrl("monthly"), 14, 8625, 10625)).isEqualTo(byteArrayOf(5))
        assertThat(server.takeRequest().path).isEqualTo("/heatmap/monthly/14/8625/10625.png")
    }

    @Test
    fun `omits cookie header when no session is stored`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(byteArrayOf(9))))
        GenericOverlayProvider(config(), cookies, http).fetchHeatmapTile(tileUrl("weekly"), 1, 2, 3)
        val request = server.takeRequest()
        assertThat(request.getHeader("Cookie")).isNull()
        assertThat(request.getHeader("Referer")).isNull()
        assertThat(request.path).isEqualTo("/heatmap/weekly/1/2/3.png")
    }

    @Test
    fun `authenticated requests use the webview session headers`() = runTest {
        val loginUrl = "http://127.0.0.1:${server.port}/maps/global-heatmap"
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(byteArrayOf(1))))
        cookies.save("127.0.0.1", "_strava_idcf=id; CloudFront-Signature=sig")

        val provider = GenericOverlayProvider(
            config = config(loginUrl = loginUrl, cookieDomain = "127.0.0.1"),
            cookies = cookies,
            http = http,
            userAgent = "TestWebView/1.0",
            minRequestIntervalMs = 0L,
        )
        provider.fetchHeatmapTile(tileUrl("weekly"), 14, 8625, 10625)
        val request = server.takeRequest()
        assertThat(request.getHeader("User-Agent")).isEqualTo("TestWebView/1.0")
        assertThat(request.getHeader("Referer")).isEqualTo(loginUrl)
        assertThat(request.getHeader("Accept")).contains("image/*")
        assertThat(request.getHeader("Accept-Language")).startsWith("en-US")
        assertThat(request.getHeader("Sec-Fetch-Site")).isEqualTo("same-site")
        assertThat(request.getHeader("Sec-Fetch-Dest")).isEqualTo("image")
        assertThat(request.getHeader("Sec-Fetch-Mode")).isEqualTo("no-cors")
        assertThat(request.getHeader("Cookie")).isEqualTo("_strava_idcf=id; CloudFront-Signature=sig")
    }

    @Test
    fun `merges duplicate cookies with later values winning`() {
        assertThat(
            mergeCookieHeaders(
                "a=1; b=2",
                "b=3; _strava_idcf=xyz",
                " ; malformed ; x=1; _strava_idcf=fresh",
            ),
        ).isEqualTo("a=1; b=3; _strava_idcf=fresh; x=1")
        assertThat(mergeCookieHeaders(null, "  ")).isEmpty()
    }

    @Test
    fun `404 and 204 mean tile not available`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(204))
        val provider = GenericOverlayProvider(config(), cookies, http)
        assertThat(provider.fetchHeatmapTile(tileUrl("weekly"), 10, 1, 1)).isNull()
        assertThat(provider.fetchHeatmapTile(tileUrl("weekly"), 10, 1, 2)).isNull()
    }

    @Test
    fun `401 and 403 raise OverlayAuthException with status`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(403))
        val provider = GenericOverlayProvider(config(), cookies, http)
        var status = 0
        try {
            provider.fetchHeatmapTile(tileUrl("weekly"), 10, 1, 1)
        } catch (e: OverlayAuthException) {
            status = e.status
        }
        assertThat(status).isEqualTo(401)
        var status2 = 0
        try {
            provider.fetchHeatmapTile(tileUrl("weekly"), 10, 1, 1)
        } catch (e: OverlayAuthException) {
            status2 = e.status
        }
        assertThat(status2).isEqualTo(403)
    }

    @Test
    fun `server errors raise OverlayRequestException`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("nope"))
        var failed = false
        try {
            GenericOverlayProvider(config(), cookies, http).fetchHeatmapTile(tileUrl("weekly"), 10, 1, 1)
        } catch (e: OverlayRequestException) {
            failed = true
            assertThat(e.status).isEqualTo(500)
        }
        assertThat(failed).isTrue()
    }

    @Test
    fun `hints endpoint is fetched with cookies, parsed and filtered by bounds`() = runTest {
        val hintsJson = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"id":"near","name":"Near"},"geometry":{"type":"LineString","coordinates":[[9.6,47.1],[9.61,47.1]]}},
              {"type":"Feature","properties":{"id":"far"},"geometry":{"type":"LineString","coordinates":[[10.5,48.0],[10.6,48.0]]}}
            ]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(hintsJson))
        cookies.save("127.0.0.1", "session=xyz")
        val hintsUrl = "http://127.0.0.1:${server.port}/hints.geojson"
        val provider = GenericOverlayProvider(config(segmentsUrl = hintsUrl), cookies, http)

        val hints = provider.fetchSegments(GeoBounds(47.0, 9.5, 47.2, 9.7))
        assertThat(hints.map { it.id }).containsExactly("near")
        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/hints.geojson")
        assertThat(request.getHeader("Cookie")).isEqualTo("session=xyz")
    }

    @Test
    fun `segments endpoint expands bbox placeholders for live requests`() = runTest {
        val body = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"id":"near"},"geometry":{"type":"LineString","coordinates":[[9.6,47.1],[9.61,47.1]]}}
            ]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val url = "http://127.0.0.1:${server.port}/segments.geojson?bbox={bbox}&west={west}"
        val segments = GenericOverlayProvider(config(segmentsUrl = url), cookies, http)
            .fetchSegments(GeoBounds(south = 47.0, west = 9.5, north = 47.2, east = 9.7))
        assertThat(segments.map { it.id }).containsExactly("near")
        assertThat(server.takeRequest().path)
            .isEqualTo("/segments.geojson?bbox=9.500000,47.000000,9.700000,47.200000&west=9.500000")
    }

    @Test
    fun `hints endpoint is optional and auth errors propagate`() = runTest {
        assertThat(GenericOverlayProvider(config(), cookies, http).fetchSegments(GeoBounds(0.0, 0.0, 1.0, 1.0))).isEmpty()

        server.enqueue(MockResponse().setResponseCode(403))
        val hintsUrl = "http://127.0.0.1:${server.port}/hints.geojson"
        var auth = false
        try {
            GenericOverlayProvider(config(segmentsUrl = hintsUrl), cookies, http).fetchSegments(GeoBounds(0.0, 0.0, 1.0, 1.0))
        } catch (e: OverlayAuthException) {
            auth = e.status == 403
        }
        assertThat(auth).isTrue()
    }

    @Test
    fun `malformed hints response is empty and invalid hints url is a request error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>oops</html>"))
        val url = "http://127.0.0.1:${server.port}/hints.geojson"
        assertThat(
            GenericOverlayProvider(config(segmentsUrl = url), cookies, http).fetchSegments(GeoBounds(0.0, 0.0, 1.0, 1.0)),
        ).isEmpty()

        var failed = false
        try {
            GenericOverlayProvider(config(segmentsUrl = "not a url"), cookies, http)
                .fetchSegments(GeoBounds(0.0, 0.0, 1.0, 1.0))
        } catch (e: OverlayRequestException) {
            failed = true
        }
        assertThat(failed).isTrue()
    }

    @Test
    fun `host extraction handles templates, credentials and custom cookie domains`() {
        assertThat(GenericOverlayProvider.hostOf("https://tiles.example.com/{z}/{x}/{y}.png")).isEqualTo("tiles.example.com")
        assertThat(GenericOverlayProvider.hostOf("http://user:pass@127.0.0.1:8080/tiles/{z}/{x}/{y}")).isEqualTo("127.0.0.1")
        assertThat(GenericOverlayProvider.hostOf("https://cdn.example.org:444/path")).isEqualTo("cdn.example.org")
    }

    @Test
    fun `provider backed tile source maps provider outcomes to TileFetch`() = runTest {
        val authEvents = ArrayList<OverlayAuthException>()
        val provider = object : OverlayProvider {
            override val id = "fake"
            override val name = "Fake"
            var mode = "data"
            override suspend fun fetchHeatmapTile(tileUrl: String, z: Int, x: Int, y: Int): ByteArray? = when (mode) {
                "data" -> byteArrayOf(1, 2)
                "mvt" -> byteArrayOf(0x1F, 0x8B.toByte(), 0x08)
                "null" -> null
                "auth" -> throw OverlayAuthException("expired", 401)
                else -> throw OverlayRequestException("down")
            }
            override suspend fun fetchSegments(bounds: GeoBounds): List<TrailSegment> = emptyList()
        }
        val source = ProviderBackedOverlayTileSource(
            sourceKey = "overlay:fake:weekly:hash",
            provider = provider,
            tileUrl = "https://example.com/weekly/{z}/{x}/{y}.png",
            format = TileFormat.PNG,
            onAuthRequired = { authEvents += it },
        )
        val coord = TileCoord(14, 1, 1)

        val data = source.fetch(coord) as TileFetch.Data
        assertThat(data.tile.gzip).isFalse()
        assertThat(data.tile.format).isEqualTo(TileFormat.PNG)
        assertThat(data.tile.bytes).hasLength(2)
        assertThat(source.sourceKey).isEqualTo("overlay:fake:weekly:hash")

        val mvtSource = ProviderBackedOverlayTileSource(
            sourceKey = "overlay:fake:yearly:hash",
            provider = provider,
            tileUrl = "https://example.com/yearly/{z}/{x}/{y}.png",
            format = TileFormat.MVT,
            onAuthRequired = {},
        )
        assertThat(mvtSource.sourceKey).isEqualTo("overlay:fake:yearly:hash")
        provider.mode = "mvt"
        val mvt = mvtSource.fetch(coord) as TileFetch.Data
        assertThat(mvt.tile.format).isEqualTo(TileFormat.MVT)

        provider.mode = "auth"
        val authFetch = source.fetch(coord)
        assertThat(authFetch).isInstanceOf(TileFetch.AuthRequired::class.java)
        assertThat(authEvents).hasSize(1)
        assertThat(authEvents.single().status).isEqualTo(401)

        provider.mode = "failure"
        assertThat(source.fetch(coord)).isInstanceOf(TileFetch.Failure::class.java)

        provider.mode = "null"
        assertThat(source.fetch(coord)).isEqualTo(TileFetch.NotFound)
    }
}
