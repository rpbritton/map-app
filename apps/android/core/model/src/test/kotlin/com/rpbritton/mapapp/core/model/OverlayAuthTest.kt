package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import org.junit.Test

class OverlayAuthTest {
    private val authId = heatmapAuthProviderId("https://example.com/login", "example.com")

    private fun raster(enabled: Boolean) = MapLayerInstance(
        id = "raster",
        title = "Raster",
        enabled = enabled,
        config = RasterLayerConfig(
            tileUrl = "https://example.com/{z}/{x}/{y}.png",
            loginUrl = "https://example.com/login",
            cookieDomain = "example.com",
        ),
    )

    private fun segments(enabled: Boolean) = MapLayerInstance(
        id = "segments",
        title = "Segments",
        enabled = enabled,
        config = SegmentsLayerConfig(
            segmentsUrl = "https://example.com/segments.geojson",
            loginUrl = "https://example.com/login",
            cookieDomain = "example.com",
        ),
    )

    @Test
    fun `expired sign-in only flags enabled layers`() {
        val expired = mapOf(authId!! to OverlayAuthState.NEEDS_RECONNECT)
        assertThat(listOf(raster(true)).hasEnabledExpiredAuth(expired)).isTrue()
        assertThat(listOf(segments(true)).hasEnabledExpiredAuth(expired)).isTrue()
        assertThat(listOf(raster(false), segments(false)).hasEnabledExpiredAuth(expired)).isFalse()
        assertThat(listOf(raster(true)).hasEnabledExpiredAuth(mapOf(authId to OverlayAuthState.READY))).isFalse()
    }

    @Test
    fun `shared auth id is stable and layers without login have none`() {
        assertThat(authId).isEqualTo(heatmapAuthProviderId("https://www.example.com/other", "example.com"))
        assertThat(raster(true).authProviderId()).isEqualTo(authId)
        val public = MapLayerInstance(
            id = "topo",
            title = "Topo",
            config = RasterLayerConfig(tileUrl = "https://example.com/{z}/{x}/{y}.png"),
        )
        assertThat(public.authProviderId()).isNull()
    }
}
