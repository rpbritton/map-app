package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig
import com.rpbritton.mapapp.core.model.layer.HeatmapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import com.rpbritton.mapapp.core.model.layer.TopoLayerConfig
import com.rpbritton.mapapp.core.model.layer.TrailsLayerConfig
import org.junit.Test

class SportProfileCatalogTest {
    private val catalog: SportProfileCatalog by lazy { loadSpecCatalog() }

    @Test
    fun `bundled YAML defines the shipped profiles`() {
        assertThat(catalog.defaultKey).isEqualTo("mtb")
        assertThat(catalog.profiles.map { it.key }).containsExactly("mtb", "hiking", "gravel").inOrder()

        val mtb = catalog.profile("mtb")
        assertThat(mtb.title).isEqualTo("Mountain bike")
        assertThat(mtb.icon).isEqualTo("bike")
        assertThat(mtb.legends.map { it.attribute }).containsExactly("mtb_scale", "imba", "sac").inOrder()
        assertThat(mtb.legends[0].grades.map { it.level }).containsExactly(0, 1, 2, 3, 4, 5, 6).inOrder()
        assertThat(mtb.legends[1].grades.map { it.level }).containsExactly(0, 1, 2, 3, 4).inOrder()
        assertThat(mtb.legends[2].grades.map { it.level }).containsExactly(1, 2, 3, 4, 5, 6).inOrder()

        val hiking = catalog.profile("hiking")
        assertThat(hiking.legends.single().attribute).isEqualTo("sac")
        val gravel = catalog.profile("gravel")
        assertThat(gravel.legends.single().attribute).isEqualTo("class")
    }

    @Test
    fun `mtb profile is a complete layer stack with inline heatmap configuration`() {
        val mtb = catalog.profile("mtb")
        assertThat(mtb.layers.map { it.id }).containsExactly(
            "topo", "heatmap-yearly", "heatmap-monthly", "heatmap-strava", "route", "trails",
            "segments", "osm-direction-arrows", "water-sources",
        ).inOrder()
        assertThat(mtb.layers.map { it.kindKey }).containsExactly(
            "topo", "heatmap", "heatmap", "heatmap", "route", "trails", "segments", "arrows", "pois",
        ).inOrder()
        assertThat(mtb.layers.first { it.id == "route" }.config).isEqualTo(
            RouteLayerConfig(opacity = 0.82, showArrows = true),
        )
        assertThat(mtb.layers.first { it.id == "trails" }.config).isEqualTo(
            TrailsLayerConfig(styleAsset = "map_style/profile_mtb.json", showLabels = true),
        )
        assertThat(mtb.layers.first { it.id == "water-sources" }.config).isEqualTo(
            PoiLayerConfig(categories = listOf("water"), showLabels = true),
        )
        assertThat(mtb.layers.first { it.id == "heatmap-yearly" }.config).isEqualTo(
            HeatmapLayerConfig(
                tileUrl = "demo://heatmap/yearly/{z}/{x}/{y}.png",
                urlKey = "yearly",
                opacity = 0.62,
                colorPreset = "orange",
            ),
        )
        assertThat(mtb.layers.first { it.id == "heatmap-monthly" }.config).isEqualTo(
            HeatmapLayerConfig(
                tileUrl = "demo://heatmap/monthly/{z}/{x}/{y}.png",
                urlKey = "monthly",
                opacity = 0.62,
                colorPreset = "blue",
            ),
        )
        assertThat(mtb.layers.first { it.id == "segments" }.config).isEqualTo(
            SegmentsLayerConfig(
                source = SegmentsLayerConfig.SOURCE_DEMO,
                opacity = 0.62,
                spacingPx = 65,
                cleanup = true,
                dedupe = true,
            ),
        )
        val strava = mtb.layers.first { it.id == "heatmap-strava" }.config as HeatmapLayerConfig
        assertThat(strava.tileUrl).isEqualTo(
            "https://content-a.strava.com/identified/globalheat/sport_MountainBikeRide/hot/{z}/{x}/{y}.png?v=19",
        )
        assertThat(strava.loginUrl).isEqualTo("https://www.strava.com/maps/global-heatmap")
        assertThat(strava.cookieDomain).isEqualTo("strava.com")
        assertThat(strava.colorPreset).isEqualTo("orange")
        assertThat(mtb.layers.filter { !it.enabled }.map { it.id })
            .containsExactly("heatmap-yearly", "heatmap-monthly", "heatmap-strava")
        val yearly = mtb.layers.first { it.id == "heatmap-yearly" }.config as HeatmapLayerConfig
        assertThat(yearly.loginUrl).isNull()
        assertThat(yearly.cookieDomain).isNull()
        assertThat(yearly.tileFormat).isEqualTo(TileFormat.PNG)
        val sharedAuth = catalog.profiles.flatMap { profile ->
            profile.layers.mapNotNull { (it.config as? HeatmapLayerConfig)?.takeIf { config -> config.cookieDomain == "strava.com" } }
        }
        assertThat(sharedAuth).hasSize(3)
        assertThat(sharedAuth.map { heatmapAuthProviderId(it.loginUrl, it.cookieDomain) }.distinct()).hasSize(1)
        assertThat(mtb.heatmapPresets.map { it.key })
            .containsExactly("orange", "blue", "purple", "sunset", "pink", "contrast").inOrder()
        assertThat(mtb.heatmapPresets.first().colors).hasSize(3)
        assertThat(mtb.heatmapPresets.first().hueRotate).isEqualTo(0.0)
    }

    @Test
    fun `every profile has valid metadata, legends, layers and real style assets`() {
        val assets = findRepoFile("apps/android/core/map/src/main/assets")
        val color = Regex("^#[0-9A-Fa-f]{6}$")
        for (profile in catalog.profiles) {
            assertThat(profile.title).isNotEmpty()
            assertThat(profile.tagline).isNotEmpty()
            assertThat(profile.mapHint).isNotEmpty()
            assertThat(profile.icon).isNotEmpty()
            assertThat(profile.layers).isNotEmpty()
            assertThat(profile.legends).isNotEmpty()
            val layerIds = profile.layers.map { it.id }
            assertThat(layerIds.toSet()).hasSize(layerIds.size)
            for (layer in profile.layers) {
                when (val config = layer.config) {
                    is TrailsLayerConfig -> assertThat(java.io.File(assets, config.styleAsset).isFile).isTrue()
                    is HeatmapLayerConfig -> {
                        assertThat(config.opacity).isIn(com.google.common.collect.Range.closed(0.0, 1.0))
                        assertThat(isValidTileUrlTemplate(config.tileUrl)).isTrue()
                        config.colorPreset?.let { key ->
                            assertThat(profile.heatmapPresets.any { it.key == key }).isTrue()
                        }
                    }
                    is SegmentsLayerConfig -> {
                        assertThat(config.opacity).isIn(com.google.common.collect.Range.closed(0.0, 1.0))
                        config.spacingPx?.let { assertThat(it).isGreaterThan(0) }
                    }
                    is ArrowsLayerConfig -> assertThat(config.opacity).isIn(com.google.common.collect.Range.closed(0.0, 1.0))
                    is RouteLayerConfig -> assertThat(config.opacity).isIn(com.google.common.collect.Range.closed(0.0, 1.0))
                    is PoiLayerConfig -> {
                        assertThat(config.categories).isNotEmpty()
                        config.colors.forEach { (category, hex) ->
                            assertThat(category).isIn(config.categories)
                            assertThat(color.matches(hex)).isTrue()
                        }
                    }
                    is TopoLayerConfig -> Unit
                }
            }
            for (legend in profile.legends) {
                assertThat(legend.grades).isNotEmpty()
                for (grade in legend.grades) assertThat(color.matches(grade.colorHex)).isTrue()
            }
        }
    }

    @Test
    fun `resolution falls back to default and cycling wraps in YAML order`() {
        assertThat(catalog.profileOrNull("gravel")?.key).isEqualTo("gravel")
        assertThat(catalog.profileOrNull("unknown")).isNull()
        assertThat(catalog.profile("unknown").key).isEqualTo("mtb")
        assertThat(catalog.profile(null).key).isEqualTo("mtb")
        assertThat(catalog.indexOf("unknown")).isEqualTo(catalog.indexOf("mtb"))

        var key = "mtb"
        val visited = List(catalog.profiles.size) {
            key = catalog.next(key).key
            key
        }
        assertThat(visited).containsExactly("hiking", "gravel", "mtb").inOrder()
    }

    @Test
    fun `a new profile needs only YAML documents in profiles yaml`() {
        val profilesYaml = """
            version: 1
            default: bike
            profiles:
              - key: bike
                title: Bike
                tagline: Quick
                icon: bike
                layers:
                  - id: topo
                    kind: topo
                  - id: route
                    kind: route
                  - id: trails
                    kind: trails
                    settings:
                      style_asset: map_style/profile_mtb.json
                legends:
                  - title: L
                    attribute: class
                    grades:
                      - { level: 0, label: A, color_hex: "#112233", description: d }
              - key: road
                title: Road cycling
                tagline: Smooth and fast
                icon: road
                layers:
                  - id: topo
                    kind: topo
                  - id: trails
                    kind: trails
                    settings:
                      style_asset: map_style/profile_gravel.json
                legends:
                  - title: Roads
                    attribute: class
                    grades:
                      - { level: 0, label: Road, color_hex: "#445566", description: Paved. }
        """.trimIndent()
        val custom = SportProfileCatalog.parseYaml(profilesYaml)
        assertThat(custom.profiles.map { it.key }).containsExactly("bike", "road").inOrder()
        assertThat(custom.defaultKey).isEqualTo("bike")
        assertThat(custom.next("bike").key).isEqualTo("road")
        assertThat(custom.profile("road").legends.single().grades.single().colorHex).isEqualTo("#445566")
        assertThat(custom.profile("bike").layers.map { it.kind }).containsExactly(
            MapLayerKind.TOPO, MapLayerKind.ROUTE, MapLayerKind.TRAILS,
        ).inOrder()
    }

    @Test
    fun `heatmap layers carry inline URLs and shared auth with YAML anchors`() {
        val yaml = """
            key: a
            title: A
            layers:
              - id: weekly
                kind: heatmap
                title: weekly
                settings: &heatmap_auth
                  tile_url: "https://example.com/weekly/{z}/{x}/{y}.png"
                  url_key: weekly
                  login_url: "https://www.example.com/login"
                  cookie_domain: example.com
                  tile_format: mvt
                  color_preset: blue
              - id: monthly
                kind: heatmap
                title: monthly
                settings:
                  <<: *heatmap_auth
                  tile_url: "https://example.com/monthly/{z}/{x}/{y}.png"
                  url_key: monthly
            legends:
              - title: L
                attribute: class
                grades:
                  - { level: 0, label: A, color_hex: "#112233", description: d }
        """.trimIndent()
        val profile = SportProfileCatalog.parseYaml(yaml).profile("a")
        val weekly = profile.layers.first { it.id == "weekly" }.config as HeatmapLayerConfig
        val monthly = profile.layers.first { it.id == "monthly" }.config as HeatmapLayerConfig
        assertThat(profile.layers.first { it.id == "weekly" }.title).isEqualTo("weekly")
        assertThat(weekly.tileUrl).isEqualTo("https://example.com/weekly/{z}/{x}/{y}.png")
        assertThat(weekly.urlKey).isEqualTo("weekly")
        assertThat(weekly.loginUrl).isEqualTo("https://www.example.com/login")
        assertThat(weekly.cookieDomain).isEqualTo("example.com")
        assertThat(weekly.tileFormat).isEqualTo(TileFormat.MVT)
        assertThat(weekly.colorPreset).isEqualTo("blue")
        assertThat(monthly.tileUrl).isEqualTo("https://example.com/monthly/{z}/{x}/{y}.png")
        assertThat(monthly.urlKey).isEqualTo("monthly")
        assertThat(monthly.loginUrl).isEqualTo("https://www.example.com/login")
        assertThat(monthly.cookieDomain).isEqualTo("example.com")
        assertThat(heatmapAuthProviderId(weekly.loginUrl, weekly.cookieDomain))
            .isEqualTo(heatmapAuthProviderId(monthly.loginUrl, monthly.cookieDomain))
        assertThat(normalizedCookieDomain(monthly.loginUrl, monthly.cookieDomain)).isEqualTo("example.com")
    }

    @Test
    fun `auth provider ids deduplicate by normalized cookie domain`() {
        val byLogin = heatmapAuthProviderId("https://Example.com/login", null)
        val byDomain = heatmapAuthProviderId(null, ".example.com")
        assertThat(byLogin).isNotNull()
        assertThat(byLogin).isEqualTo(byDomain)
        assertThat(heatmapAuthProviderId("https://other.com/login", null)).isNotEqualTo(byLogin)
        assertThat(heatmapAuthProviderId(null, null)).isNull()
        assertThat(normalizedCookieDomain("https://www.example.com/login", null)).isEqualTo("www.example.com")
        assertThat(normalizedCookieDomain("https://www.example.com/login", " strava.com ")).isEqualTo("strava.com")
    }

    @Test
    fun `malformed YAML is rejected`() {
        fun fails(yaml: String) = runCatching {
            SportProfileCatalog.parseYaml(yaml, """default: global
mappings: []
""")
        }.isFailure

        val minimal = """
            key: a
            title: A
            layers: []
            legends: []
        """.trimIndent()
        assertThat(fails(minimal)).isFalse()

        val duplicate = "profiles:\n" + listOf(minimal, minimal).joinToString("\n") { doc ->
            doc.lines().mapIndexed { index, line ->
                if (index == 0) "  - $line" else "    $line"
            }.joinToString("\n")
        }
        assertThat(runCatching { SportProfileCatalog.parseYaml(duplicate) }.isFailure).isTrue()
        assertThat(fails("key: a\ntitle: A\nlayers:\n  - id: x\n    kind: unknown\n")).isTrue()
        assertThat(
            fails(
                """
                key: a
                title: A
                layers:
                  - id: h
                    kind: heatmap
                    settings:
                      tile_url: "https://example.com/{z}/{x}/{y}.png"
                      url_key: h
                      color_preset: missing
                """.trimIndent(),
            ),
        ).isTrue()
        assertThat(
            fails(
                """
                key: a
                title: A
                layers:
                  - id: h
                    kind: heatmap
                    settings:
                      tile_url: "ftp://example.com/{z}/{x}/{y}.png"
                      url_key: never
                """.trimIndent(),
            ),
        ).isTrue()
        assertThat(fails("key: a\ntitle: A\nlayers:\n  - id: d\n    kind: topo\n  - id: d\n    kind: topo\n")).isTrue()
        assertThat(fails("key: a\ntitle: A\nlegends:\n  - title: L\n    attribute: class\n    grades:\n      - { level: 0, label: A, color_hex: blue }\n")).isTrue()
        assertThat(runCatching { SportProfileCatalog.parseYaml("") }.isFailure).isTrue()
    }

    @Test
    fun `segments layer supports a live endpoint with shared auth fields`() {
        val yaml = """
            key: a
            title: A
            layers:
              - id: segments
                kind: segments
                enabled: true
                settings:
                  segments_url: "https://example.com/segments.geojson?bbox={bbox}"
                  login_url: "https://example.com/login"
                  cookie_domain: example.com
                  cleanup: true
                  dedupe: false
            legends: []
        """.trimIndent()
        val profile = SportProfileCatalog.parseYaml(yaml).profiles.single()
        val config = profile.layers.single().config as SegmentsLayerConfig
        assertThat(config.segmentsUrl).isEqualTo("https://example.com/segments.geojson?bbox={bbox}")
        assertThat(config.loginUrl).isEqualTo("https://example.com/login")
        assertThat(config.cookieDomain).isEqualTo("example.com")
        assertThat(config.usesLiveSource).isTrue()
        assertThat(config.dedupe).isFalse()

        val invalid = yaml.replace("https://example.com/segments.geojson?bbox={bbox}", "ftp://example.com/segments.geojson")
        assertThat(runCatching { SportProfileCatalog.parseYaml(invalid) }.isFailure).isTrue()
    }

    @Test
    fun `profiles yaml round trips through writer`() {
        val encoded = ProfilesYaml.encode(catalog.profiles, defaultKey = catalog.defaultKey)
        val decoded = SportProfileCatalog.parseYaml(encoded)
        assertThat(decoded.profiles).isEqualTo(catalog.profiles)
        assertThat(decoded.defaultKey).isEqualTo("mtb")
    }
}
