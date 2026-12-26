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
        urlKey: String,
        domain: String? = null,
    ): String = buildString {
        appendLine("- id: $id")
        appendLine("  kind: heatmap")
        appendLine("  title: $id")
        appendLine("  enabled: $enabled")
        appendLine("  settings:")
        appendLine("    tile_url: \"https://tiles.example.com/$urlKey/{z}/{x}/{y}.png\"")
        appendLine("    url_key: $urlKey")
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
            OfflineCachePlanner.OverlaySourceRef(exampleAuth, "yearly", yearlyUrl),
            OfflineCachePlanner.OverlaySourceRef(exampleAuth, "monthly", monthlyUrl),
            OfflineCachePlanner.OverlaySourceRef(otherAuth, "yearly", yearlyUrl),
        ).inOrder()
        assertThat(refs.map { it.cacheKey }).containsExactly(
            TileCatalog.overlaySource(exampleAuth, "yearly", yearlyUrl),
            TileCatalog.overlaySource(exampleAuth, "monthly", monthlyUrl),
            TileCatalog.overlaySource(otherAuth, "yearly", yearlyUrl),
        ).inOrder()
    }
}
