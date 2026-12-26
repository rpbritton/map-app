package com.rpbritton.mapapp.core.data.overlay

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.OverlayProviderConfig
import com.rpbritton.mapapp.core.model.RasterTileSourceSpec
import com.rpbritton.mapapp.core.model.SegmentCleaner
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OverlayRepositoryTest {
    private lateinit var repository: OverlayRepository
    private val cookies = InMemoryCookieStore()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(context.cacheDir, "overlay-repo-${System.nanoTime()}").apply { mkdirs() }
        repository = OverlayRepository(context, cookies, OkHttpClient(), File(dir, "hints"))
    }

    private val demoProvider = OverlayProviderConfig(
        id = "demo-heatmap",
        name = "Demo heatmap",
    )

    private val sharedProvider = OverlayProviderConfig(
        id = "rider-heatmap",
        name = "Rider heatmap",
        loginUrl = "https://example.com/login",
        cookieDomain = "example.com",
    )

    @Test
    fun `inline layer URLs share one provider auth session`() = runTest {
        val yearlyUrl = "https://example.com/yearly/{z}/{x}/{y}.png"
        val monthlyUrl = "https://example.com/monthly/{z}/{x}/{y}.png"
        repository.updateOverlay(
            newConfigs = listOf(demoProvider, sharedProvider),
            heatmaps = listOf(
                RasterTileSourceSpec("demo-heatmap", "demo://heatmap/yearly/{z}/{x}/{y}.png"),
                RasterTileSourceSpec("rider-heatmap", yearlyUrl),
                RasterTileSourceSpec("rider-heatmap", monthlyUrl),
            ),
        )

        assertThat(repository.configs.value.keys).containsExactly("demo-heatmap", "rider-heatmap")
        val yearlyKey = TileCatalog.overlaySource("rider-heatmap", yearlyUrl)
        val monthlyKey = TileCatalog.overlaySource("rider-heatmap", monthlyUrl)
        assertThat(yearlyKey).isNotEqualTo(monthlyKey)
        assertThat(repository.overlaySourceKey("rider-heatmap", TileCatalog.overlayUrlHash(yearlyUrl)))
            .isEqualTo(yearlyKey)
        assertThat(repository.overlaySourceKey("rider-heatmap", TileCatalog.overlayUrlHash(monthlyUrl)))
            .isEqualTo(monthlyKey)
        assertThat(repository.tileSources.forSource(yearlyKey)).isNotNull()
        assertThat(repository.tileSources.forSource(monthlyKey)).isNotNull()

        assertThat(repository.authStates.value["demo-heatmap"]).isEqualTo(OverlayAuthState.READY)
        assertThat(repository.authStates.value["rider-heatmap"]).isEqualTo(OverlayAuthState.UNCONFIGURED)

        repository.markReconnectNeeded("rider-heatmap")
        assertThat(repository.authStates.value["rider-heatmap"]).isEqualTo(OverlayAuthState.NEEDS_RECONNECT)
        repository.onSessionCaptured("rider-heatmap")
        assertThat(repository.authStates.value["rider-heatmap"]).isEqualTo(OverlayAuthState.READY)
        repository.onSessionCleared("rider-heatmap")
        assertThat(repository.authStates.value["rider-heatmap"]).isEqualTo(OverlayAuthState.UNCONFIGURED)
    }

    @Test
    fun `bundled demo segments clean into deduplicated trails with bidirectional flag`() = runTest {
        repository.updateOverlay(emptyList(), emptyList())
        val raw = repository.fetchSegments(GeoBounds(43.76, -70.34, 43.80, -70.31))
        assertThat(raw).hasSize(11)
        val cleaned = SegmentCleaner.clean(raw)
        assertThat(cleaned.map { it.name }).containsExactly(
            "Greenline Trail",
            "Raven Trail",
            "Updraft Trail",
            "Flow Creek",
            "Bustamove",
        ).inOrder()
        val greenline = cleaned.first { it.name == "Greenline Trail" }
        assertThat(greenline.bidirectional).isTrue()
        assertThat(cleaned.none { it.name?.startsWith("Raven DH") == true }).isTrue()
    }

    @Test
    fun `live segments endpoint uses inline shared auth and expands bbox`() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            val loginUrl = "https://example.com/login"
            val providerId = heatmapAuthProviderId(loginUrl, "example.com")!!
            cookies.save("example.com", "session=abc")
            repository.updateOverlay(
                newConfigs = listOf(
                    OverlayProviderConfig(
                        id = providerId,
                        name = "example.com",
                        loginUrl = loginUrl,
                        cookieDomain = "example.com",
                    ),
                ),
                heatmaps = emptyList(),
            )
            val body = """
                {"type":"FeatureCollection","features":[
                  {"type":"Feature","properties":{"name":"Live"},"geometry":{"type":"LineString","coordinates":[[9.6,47.1],[9.61,47.1]]}}
                ]}
            """.trimIndent()
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(body.toByteArray())))
            val url = "http://127.0.0.1:${server.port}/segments.geojson?bbox={bbox}"
            val segments = repository.fetchSegments(
                bounds = GeoBounds(south = 47.0, west = 9.5, north = 47.2, east = 9.7),
                segmentsUrl = url,
                loginUrl = loginUrl,
                cookieDomain = "example.com",
            )
            assertThat(segments.map { it.name }).containsExactly("Live")
            val request = server.takeRequest()
            assertThat(request.path).isEqualTo("/segments.geojson?bbox=9.500000,47.000000,9.700000,47.200000")
            assertThat(request.getHeader("Cookie")).isEqualTo("session=abc")
            assertThat(repository.authStates.value[providerId]).isEqualTo(OverlayAuthState.READY)

            server.enqueue(MockResponse().setResponseCode(401))
            assertThat(
                repository.fetchSegments(
                    bounds = GeoBounds(south = 47.0, west = 9.5, north = 47.2, east = 9.7),
                    segmentsUrl = url,
                    loginUrl = loginUrl,
                    cookieDomain = "example.com",
                ),
            ).isEmpty()
            assertThat(repository.authStates.value[providerId]).isEqualTo(OverlayAuthState.NEEDS_RECONNECT)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `expired raster session marks reconnect and fresh sign-in restores ready`() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            val tileUrl = "http://127.0.0.1:${server.port}/heatmap/{z}/{x}/{y}.png"
            repository.updateOverlay(
                newConfigs = listOf(sharedProvider),
                heatmaps = listOf(RasterTileSourceSpec(sharedProvider.id, tileUrl)),
            )
            val sourceKey = TileCatalog.overlaySource(sharedProvider.id, tileUrl)
            val source = repository.tileSources.forSource(sourceKey)!!
            server.enqueue(MockResponse().setResponseCode(403))
            assertThat(source.fetch(TileCoord(13, 1, 1))).isInstanceOf(TileFetch.AuthRequired::class.java)
            assertThat(repository.authStates.value[sharedProvider.id]).isEqualTo(OverlayAuthState.NEEDS_RECONNECT)

            repository.onSessionCaptured(sharedProvider.id)
            assertThat(repository.authStates.value[sharedProvider.id]).isEqualTo(OverlayAuthState.READY)

            repository.onSessionCleared(sharedProvider.id)
            assertThat(repository.authStates.value[sharedProvider.id]).isEqualTo(OverlayAuthState.UNCONFIGURED)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `bundled demo url scheme serves generated heatmap tile assets`() = runTest {
        val tileUrl = "demo://heatmap/yearly/{z}/{x}/{y}.png"
        repository.updateOverlay(
            newConfigs = listOf(demoProvider),
            heatmaps = listOf(RasterTileSourceSpec("demo-heatmap", tileUrl)),
        )
        val sourceKey = TileCatalog.overlaySource("demo-heatmap", tileUrl)
        val source = repository.tileSources.forSource(sourceKey)
        assertThat(source).isNotNull()
        val fetched = source!!.fetch(TileCoord(13, 2467, 2997))
        assertThat(fetched).isInstanceOf(TileFetch.Data::class.java)
        val data = fetched as TileFetch.Data
        assertThat(data.tile.format).isEqualTo(TileFormat.PNG)
        assertThat(data.tile.bytes).isNotEmpty()
        assertThat(data.tile.bytes[0]).isEqualTo(0x89.toByte())
    }
}
