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
    fun `offline plan covers every profile and uses the largest buffer`() {
        val profileA = profile(
            "a",
            layer("a-yearly", true, "yearly", "example.com") +
                layer("a-monthly", false, "monthly", "example.com"),
        )
        val profileB = profile(
            "b",
            layer("b-monthly", true, "monthly", "example.com") +
                layer("b-yearly", true, "yearly", "other.com"),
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
        val yearlyUrl = "https://tiles.example.com/yearly/{z}/{x}/{y}.png"
        val monthlyUrl = "https://tiles.example.com/monthly/{z}/{x}/{y}.png"
        assertThat(refs).containsExactly(
            OfflineCachePlanner.OverlaySourceRef(exampleAuth, yearlyUrl),
            OfflineCachePlanner.OverlaySourceRef(exampleAuth, monthlyUrl),
            OfflineCachePlanner.OverlaySourceRef(otherAuth, yearlyUrl),
        ).inOrder()
        assertThat(refs.map { it.cacheKey }).containsExactly(
            TileCatalog.overlaySource(exampleAuth, yearlyUrl),
            TileCatalog.overlaySource(exampleAuth, monthlyUrl),
            TileCatalog.overlaySource(otherAuth, yearlyUrl),
        ).inOrder()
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
              contours_min_zoom: 10
              contours_max_zoom: 13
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
        assertThat(OfflineCachePlanner.coreZoomRanges(catalog)[TileCatalog.SOURCE_TERRAIN]).isEqualTo(7..12)
        assertThat(OfflineCachePlanner.estimatedOverlayBytes(catalog)).isEqualTo(33_000)
        val ref = OfflineCachePlanner.overlaySources(settings, catalog).single()
        assertThat(ref.zoomRange).isEqualTo(9..16)
    }
}
