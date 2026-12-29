package com.rpbritton.mapapp.core.data.offline

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.ProfileSettings
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import org.junit.Test

class OfflineCachePlannerTest {
    private fun profile(key: String, layers: String): String = buildString {
        appendLine("  - key: $key")
        appendLine("    title: $key")
        appendLine("    tagline: test")
        appendLine("    layers:")
        appendLine(layers.prependIndent("      "))
        appendLine("    legends:")
        appendLine("      - title: L")
        appendLine("        attribute: class")
        appendLine("        grades:")
        appendLine("          - { level: 0, label: A, color_hex: \"#112233\", description: d }")
    }

    private fun layer(
        id: String,
        enabled: Boolean,
        name: String,
        domain: String? = null,
    ): String = buildString {
        appendLine("- id: $id")
        appendLine("  kind: raster")
        appendLine("  title: $id")
        appendLine("  enabled: $enabled")
        appendLine("  settings:")
        appendLine("    tile_url: \"https://tiles.example.com/$name/{z}/{x}/{y}.png\"")
        if (domain != null) {
            appendLine("    login_url: \"https://www.$domain/login\"")
            appendLine("    cookie_domain: $domain")
        }
        appendLine("    opacity: 0.5")
    }

    @Test
    fun `offline plan covers every profile layer regardless of visibility and uses the largest buffer`() {
        val profileA = profile(
            "a",
            layer("a-yearly", true, "yearly", "example.com") +
                layer("a-monthly", false, "monthly", "example.com") +
                layer("a-hidden", false, "hidden-only", "hidden.example"),
        )
        val profileB = profile(
            "b",
            layer("b-monthly", true, "monthly", "example.com") +
                layer("b-yearly", true, "yearly", "other.com") +
                layer("b-hidden", false, "b-hidden", "hidden.example"),
        )
        val catalog = SportProfileCatalog.parseYaml("profiles:\n" + profileA + profileB)
        val settings = AppSettings(
            activeProfileKey = "a",
            profileSettings = mapOf(
                "a" to ProfileSettings(offlineBufferKm = 2),
                "b" to ProfileSettings(offlineBufferKm = 5),
            ),
        )

        assertThat(OfflineCachePlanner.bufferKm(settings, catalog)).isEqualTo(5)
        val refs = OfflineCachePlanner.overlaySources(settings, catalog)
        val exampleAuth = heatmapAuthProviderId("https://www.example.com/login", "example.com")
        val otherAuth = heatmapAuthProviderId("https://www.other.com/login", "other.com")
        val hiddenAuth = heatmapAuthProviderId("https://www.hidden.example/login", "hidden.example")
        val yearlyUrl = "https://tiles.example.com/yearly/{z}/{x}/{y}.png"
        val monthlyUrl = "https://tiles.example.com/monthly/{z}/{x}/{y}.png"
        val hiddenUrl = "https://tiles.example.com/hidden-only/{z}/{x}/{y}.png"
        val otherHiddenUrl = "https://tiles.example.com/b-hidden/{z}/{x}/{y}.png"
        assertThat(refs).containsExactly(
            OfflineCachePlanner.OverlaySourceRef(exampleAuth, yearlyUrl),
            OfflineCachePlanner.OverlaySourceRef(exampleAuth, monthlyUrl),
            OfflineCachePlanner.OverlaySourceRef(hiddenAuth, hiddenUrl),
            OfflineCachePlanner.OverlaySourceRef(otherAuth, yearlyUrl),
            OfflineCachePlanner.OverlaySourceRef(hiddenAuth, otherHiddenUrl),
        ).inOrder()
        assertThat(refs.map { it.cacheKey }).containsExactly(
            TileCatalog.overlaySource(exampleAuth, yearlyUrl),
            TileCatalog.overlaySource(exampleAuth, monthlyUrl),
            TileCatalog.overlaySource(hiddenAuth, hiddenUrl),
            TileCatalog.overlaySource(otherAuth, yearlyUrl),
            TileCatalog.overlaySource(hiddenAuth, otherHiddenUrl),
        ).inOrder()
    }

    @Test
    fun `trail core source is planned even when the trail layer is disabled`() {
        val catalog = SportProfileCatalog.parseYaml(
            """
            profiles:
              - key: a
                title: A
                offline:
                  trails_min_zoom: 9
                  trails_max_zoom: 14
                layers:
                  - id: trails
                    kind: trails
                    enabled: false
                    settings:
                      style_asset: map_style/profile_mtb.json
                legends: []
            """.trimIndent(),
        )
        val ranges = OfflineCachePlanner.coreZoomRanges(catalog)
        assertThat(ranges[TileCatalog.SOURCE_TRAILS]).isEqualTo(9..14)
        val spec = CorridorCalculator.spec(
            routeBounds = com.rpbritton.mapapp.core.model.GeoBounds(47.0, 9.5, 47.2, 9.7),
            bufferKm = 1,
            coreZoomRanges = ranges,
        )
        assertThat(spec.ranges.map { it.source }).contains(TileCatalog.SOURCE_TRAILS)
    }

    @Test
    fun `profile offline defaults and raster layer ranges drive offline planning`() {
        val yaml = """
            key: a
            title: A
            offline:
              buffer_min_km: 1
              buffer_max_km: 8
              buffer_default_km: 4
              base_min_zoom: 8
              base_max_zoom: 14
              terrain_min_zoom: 7
              terrain_max_zoom: 12
              estimated_overlay_bytes: 33000
            layers:
              - id: tiles
                kind: raster
                settings:
                  tile_url: "https://tiles.example.com/yearly/{z}/{x}/{y}.png"
                  offline_min_zoom: 9
                  offline_max_zoom: 16
            legends: []
        """.trimIndent()
        val catalog = SportProfileCatalog.parseYaml(yaml)
        val settings = AppSettings()
        assertThat(OfflineCachePlanner.bufferKm(settings, catalog)).isEqualTo(4)
        assertThat(OfflineCachePlanner.coreZoomRanges(catalog)[TileCatalog.SOURCE_BASEMAP]).isEqualTo(8..14)
        assertThat(OfflineCachePlanner.coreZoomRanges(catalog)[TileCatalog.SOURCE_TRAILS]).isEqualTo(10..15)
        assertThat(OfflineCachePlanner.coreZoomRanges(catalog)[TileCatalog.SOURCE_TERRAIN]).isEqualTo(7..12)
        assertThat(OfflineCachePlanner.estimatedOverlayBytes(catalog)).isEqualTo(33_000)
        val ref = OfflineCachePlanner.overlaySources(settings, catalog).single()
        assertThat(ref.zoomRange).isEqualTo(9..16)
    }
}
