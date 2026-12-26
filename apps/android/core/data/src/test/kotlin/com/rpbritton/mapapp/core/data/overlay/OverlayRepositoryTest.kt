package com.rpbritton.mapapp.core.data.overlay

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.HeatmapTileSourceSpec
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.OverlayProviderConfig
import com.rpbritton.mapapp.core.model.SegmentCleaner
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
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
                HeatmapTileSourceSpec("demo-heatmap", "yearly", "demo://heatmap/yearly/{z}/{x}/{y}.png"),
                HeatmapTileSourceSpec("rider-heatmap", "yearly", yearlyUrl),
                HeatmapTileSourceSpec("rider-heatmap", "monthly", monthlyUrl),
            ),
        )

        assertThat(repository.configs.value.keys).containsExactly("demo-heatmap", "rider-heatmap")
        val yearlyKey = TileCatalog.overlaySource("rider-heatmap", "yearly", yearlyUrl)
        val monthlyKey = TileCatalog.overlaySource("rider-heatmap", "monthly", monthlyUrl)
        assertThat(yearlyKey).isNotEqualTo(monthlyKey)
        assertThat(repository.overlaySourceKey("rider-heatmap", "yearly", TileCatalog.overlayUrlHash(yearlyUrl)))
            .isEqualTo(yearlyKey)
        assertThat(repository.overlaySourceKey("rider-heatmap", "monthly", TileCatalog.overlayUrlHash(monthlyUrl)))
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
    fun `bundled demo url scheme serves generated heatmap tile assets`() = runTest {
        val tileUrl = "demo://heatmap/yearly/{z}/{x}/{y}.png"
        repository.updateOverlay(
            newConfigs = listOf(demoProvider),
            heatmaps = listOf(HeatmapTileSourceSpec("demo-heatmap", "yearly", tileUrl)),
        )
        val sourceKey = TileCatalog.overlaySource("demo-heatmap", "yearly", tileUrl)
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
