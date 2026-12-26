package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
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
    fun `mtb profile is a complete layer stack with live raster and POI configuration`() {
        val mtb = catalog.profile("mtb")
        assertThat(mtb.layers.map { it.id }).containsExactly(
            "topo", "strava-yearly", "strava-weekly", "route", "trails",
            "segments", "osm-direction-arrows", "water-sources",
        ).inOrder()
        assertThat(mtb.layers.map { it.kindKey }).containsExactly(
            "topo", "raster", "raster", "route", "trails", "segments", "arrows", "pois",
        ).inOrder()
        assertThat(mtb.layers.first { it.id == "route" }.config).isEqualTo(
            RouteLayerConfig(opacity = 0.82, showArrows = true),
        )
        assertThat(mtb.layers.first { it.id == "trails" }.config).isEqualTo(
            TrailsLayerConfig(styleAsset = "map_style/profile_mtb.json", showLabels = true),
        )
        assertThat(mtb.layers.first { it.id == "water-sources" }.config).isEqualTo(
            PoiLayerConfig(
                categories = listOf("water"),
                icon = "water",
                color = "#0F7FA8",
                showLabels = true,
            ),
        )
        assertThat(mtb.layers.first { it.id == "segments" }.config).isEqualTo(
            SegmentsLayerConfig(
                source = SegmentsLayerConfig.SOURCE_DEMO,
                opacity = 0.62,
                spacingPx = 65,
                cleanup = true,
                dedupe = true,
                defaultBounds = listOf(-70.38, 43.70, -70.24, 43.81),
            ),
        )
        val yearly = mtb.layers.first { it.id == "strava-yearly" }.config as RasterLayerConfig
        assertThat(yearly.tileUrl).isEqualTo(
            "https://content-a.strava.com/identified/globalheat/sport_MountainBikeRide/hot/{z}/{x}/{y}.png?v=19",
        )
        assertThat(yearly.loginUrl).isEqualTo("https://www.strava.com/maps/global-heatmap")
        assertThat(yearly.cookieDomain).isEqualTo("strava.com")
        assertThat(yearly.colorPreset).isEqualTo("orange")
        assertThat(yearly.tileFormat).isEqualTo(TileFormat.PNG)
        val weekly = mtb.layers.first { it.id == "strava-weekly" }.config as RasterLayerConfig
        assertThat(weekly.tileUrl).isEqualTo(
            "https://content-a.strava.com/weeklyheat/{z}/{x}/{y}?sport_types=sport_MountainBikeRide&format=png&colormap=grayscale&missing=empty",
        )
        assertThat(weekly.colorPreset).isEqualTo("weekly")
        assertThat(mtb.layers.filter { !it.enabled }.map { it.id })
            .containsExactly("strava-yearly", "strava-weekly")
        assertThat(mtb.layers.none { (it.config as? RasterLayerConfig)?.tileUrl?.startsWith("demo://") == true }).isTrue()
        val sharedAuth = catalog.profiles.flatMap { profile ->
            profile.layers.mapNotNull { (it.config as? RasterLayerConfig)?.takeIf { config -> config.cookieDomain == "strava.com" } }
        }
        assertThat(sharedAuth).hasSize(6)
        assertThat(sharedAuth.map { heatmapAuthProviderId(it.loginUrl, it.cookieDomain) }.distinct()).hasSize(1)
        assertThat(mtb.rasterPresets.map { it.key })
            .containsExactly("orange", "blue", "purple", "sunset", "pink", "contrast", "weekly").inOrder()
        assertThat(mtb.rasterPresets.first().colors).hasSize(3)
        assertThat(mtb.rasterPresets.first().hueRotate).isEqualTo(0.0)
        val weeklyPreset = mtb.rasterPresets.first { it.key == "weekly" }
        assertThat(weeklyPreset.gradient).hasSize(10)
        assertThat(weeklyPreset.gradient.first().alpha).isEqualTo(0.0)
        assertThat(weeklyPreset.gradient.last().alpha).isWithin(0.002).of(0.63)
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
                    is RasterLayerConfig -> {
                        assertThat(config.opacity).isIn(com.google.common.collect.Range.closed(0.0, 1.0))
                        assertThat(isValidTileUrlTemplate(config.tileUrl)).isTrue()
                        config.colorPreset?.let { key ->
                            assertThat(profile.rasterPresets.any { it.key == key }).isTrue()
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
                        val categoryKeys = profile.poiCategories.map { it.key }
                        config.categories.forEach { category -> assertThat(category).isIn(categoryKeys) }
                        assertThat(config.icon).isIn(PoiLayerConfig.ICON_KEYS)
                        assertThat(color.matches(config.color)).isTrue()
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
    fun `raster layers carry inline URLs and shared auth with YAML anchors`() {
        val yaml = """
            raster_presets:
              - { key: blue, title: Blue, colors: ["#112233", "#445566"] }
            key: a
            title: A
            layers:
              - id: weekly
                kind: raster
                title: weekly
                settings: &raster_auth
                  tile_url: "https://example.com/weekly/{z}/{x}/{y}.png"
                  login_url: "https://www.example.com/login"
                  cookie_domain: example.com
                  tile_format: mvt
                  color_preset: blue
              - id: monthly
                kind: raster
                title: monthly
                settings:
                  <<: *raster_auth
                  tile_url: "https://example.com/monthly/{z}/{x}/{y}.png"
            legends:
              - title: L
                attribute: class
                grades:
                  - { level: 0, label: A, color_hex: "#112233", description: d }
        """.trimIndent()
        val profile = SportProfileCatalog.parseYaml(yaml).profile("a")
        val weekly = profile.layers.first { it.id == "weekly" }.config as RasterLayerConfig
        val monthly = profile.layers.first { it.id == "monthly" }.config as RasterLayerConfig
        assertThat(profile.layers.first { it.id == "weekly" }.title).isEqualTo("weekly")
        assertThat(profile.rasterPresets.first().gradient).isEmpty()
        assertThat(weekly.tileUrl).isEqualTo("https://example.com/weekly/{z}/{x}/{y}.png")
        assertThat(weekly.loginUrl).isEqualTo("https://www.example.com/login")
        assertThat(weekly.cookieDomain).isEqualTo("example.com")
        assertThat(weekly.tileFormat).isEqualTo(TileFormat.MVT)
        assertThat(weekly.colorPreset).isEqualTo("blue")
        assertThat(monthly.tileUrl).isEqualTo("https://example.com/monthly/{z}/{x}/{y}.png")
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

    @Test
    fun `profile map offline and custom POI categories configure all layer defaults`() {
        val yaml = """
            key: a
            title: Custom
            map:
              base_style: map_style/custom.json
              sprite: custom-sprite
              selected_trail_opacity: 0.5
              selected_trail_width_scale: 1.5
              waypoint_icons: { summit: parking, "*": shelter }
              user_location_color: "#112233"
              trail_neutral_color: "#223344"
            offline:
              buffer_min_km: 1
              buffer_max_km: 8
              buffer_default_km: 4
              base_min_zoom: 8
              base_max_zoom: 16
              terrain_min_zoom: 8
              terrain_max_zoom: 14
              contours_min_zoom: 10
              contours_max_zoom: 15
              estimated_overlay_bytes: 33000
            poi_categories:
              - { key: cafe, title: Cafe, kinds: [cafe, bakery], icon: parking, color: "#123456" }
            layers:
              - id: cafe
                kind: pois
                settings: { categories: [cafe], icon: parking, color: "#654321", show_labels: false }
              - id: raster
                kind: raster
                settings:
                  tile_url: "https://tiles.example.com/{z}/{x}/{y}.png"
                  min_zoom: 5
                  max_zoom: 18
                  tile_size: 512
                  offline_min_zoom: 9
                  offline_max_zoom: 16
                  request_interval_ms: 120
              - id: route
                kind: route
                settings:
                  color: "#112233"
                  width_scale: 1.5
                  arrow_spacing_px: 90
                  arrow_color: "#223344"
                  arrow_outline_color: "#334455"
                  casing_width: 10
                  preview_width: 6
              - id: segments
                kind: segments
                settings:
                  source: custom
                  line_color: "#445566"
                  chevron_color: "#556677"
                  chevron_outline_color: "#667788"
                  line_opacity: 0.3
                  min_zoom: 9
                  demo_asset: demo/other.geojson
                  default_bounds: [-1, -2, 3, 4]
                  match_tolerance_m: 25
                  overlap_threshold: 0.7
                  min_segment_length_m: 20
              - id: arrows
                kind: arrows
                settings:
                  vector_layer: custom
                  attribute: oneway_custom
                  color: "#123123"
                  outline_color: "#321321"
                  icon_size_scale: 1.2
            legends: []
        """.trimIndent()
        val profile = SportProfileCatalog.parseYaml(yaml).profiles.single()
        assertThat(profile.mapTheme.baseStyleAsset).isEqualTo("map_style/custom.json")
        assertThat(profile.mapTheme.spriteName).isEqualTo("custom-sprite")
        assertThat(profile.mapTheme.selectedTrailOpacity).isEqualTo(0.5)
        assertThat(profile.mapTheme.waypointIconOverrides["summit"]).isEqualTo("parking")
        assertThat(profile.mapTheme.waypointIconOverrides["*"]).isEqualTo("shelter")
        assertThat(profile.offline.bufferDefaultKm).isEqualTo(4)
        assertThat(profile.offline.coreZoomRanges[TileCatalog.SOURCE_BASE]).isEqualTo(8..16)
        assertThat(profile.offline.estimatedOverlayBytes).isEqualTo(33_000)
        assertThat(profile.poiCategories.single().kinds).containsExactly("cafe", "bakery")

        val raster = profile.layers.first { it.id == "raster" }.config as RasterLayerConfig
        assertThat(raster.minZoom).isEqualTo(5)
        assertThat(raster.maxZoom).isEqualTo(18)
        assertThat(raster.tileSize).isEqualTo(512)
        assertThat(raster.offlineMinZoom).isEqualTo(9)
        assertThat(raster.offlineMaxZoom).isEqualTo(16)
        assertThat(raster.requestIntervalMs).isEqualTo(120L)

        val route = profile.layers.first { it.id == "route" }.config as RouteLayerConfig
        assertThat(route.color).isEqualTo("#112233")
        assertThat(route.widthScale).isEqualTo(1.5)
        assertThat(route.arrowSpacingPx).isEqualTo(90)
        assertThat(route.casingWidth).isEqualTo(10.0)

        val segments = profile.layers.first { it.id == "segments" }.config as SegmentsLayerConfig
        assertThat(segments.source).isEqualTo("custom")
        assertThat(segments.lineColor).isEqualTo("#445566")
        assertThat(segments.minZoom).isEqualTo(9)
        assertThat(segments.demoAsset).isEqualTo("demo/other.geojson")
        assertThat(segments.defaultBoundsGeo?.south).isEqualTo(-2.0)
        assertThat(segments.matchToleranceMeters).isEqualTo(25.0)

        val arrows = profile.layers.first { it.id == "arrows" }.config as ArrowsLayerConfig
        assertThat(arrows.vectorLayer).isEqualTo("custom")
        assertThat(arrows.attribute).isEqualTo("oneway_custom")
        assertThat(arrows.iconSizeScale).isEqualTo(1.2)

        val roundTrip = SportProfileCatalog.parseYaml(ProfilesYaml.encode(listOf(profile)))
        assertThat(roundTrip.profiles.single()).isEqualTo(profile)
    }

    @Test
    fun `unknown POI category is rejected against profile definitions`() {
        val yaml = """
            key: a
            title: A
            poi_categories:
              - { key: cafe, title: Cafe, kinds: [cafe], icon: parking, color: "#123456" }
            layers:
              - id: p
                kind: pois
                settings: { categories: [missing], icon: parking, color: "#123456" }
            legends: []
        """.trimIndent()
        assertThat(runCatching { SportProfileCatalog.parseYaml(yaml) }.isFailure).isTrue()
    }
}
