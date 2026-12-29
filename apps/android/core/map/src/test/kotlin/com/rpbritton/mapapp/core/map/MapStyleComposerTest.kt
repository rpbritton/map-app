package com.rpbritton.mapapp.core.map

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.DifficultyMapping
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig
import com.rpbritton.mapapp.core.model.layer.resolvedTileUrl
import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import com.rpbritton.mapapp.core.model.layer.TrailsLayerConfig
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class MapStyleComposerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val tiles = "http://127.0.0.1:43210/tiles"
    private val glyphs = "http://127.0.0.1:43210/fonts"

    private val catalog: SportProfileCatalog by lazy { loadSpecCatalog() }
    private val source: StyleSource by lazy { MapStyleSource(mapAssets()) }

    private fun globalMapping(): DifficultyMapping = catalog.difficultyMappingOrNull("global")!!

    private fun compose(
        profile: SportProfile,
        layers: List<MapLayerInstance> = profile.layers,
        mapping: DifficultyMapping = globalMapping(),
        mapSourceRevision: String = "",
    ): JsonObject = composeRaw(profile, layers, mapping, mapSourceRevision).let {
        json.parseToJsonElement(it).jsonObject
    }

    private fun composeRaw(
        profile: SportProfile,
        layers: List<MapLayerInstance> = profile.layers,
        mapping: DifficultyMapping = globalMapping(),
        mapSourceRevision: String = "",
    ): String = MapStyleComposer.compose(
        source = source,
        profile = profile,
        layers = layers,
        tileBaseUrl = tiles,
        glyphBaseUrl = glyphs,
        mapping = mapping,
        mapSourceRevision = mapSourceRevision,
    )

    private fun layers(style: JsonObject): List<JsonObject> =
        style["layers"]!!.jsonArray.map { it.jsonObject }

    private fun layerById(style: JsonObject, id: String): JsonObject =
        layers(style).first { it["id"]!!.jsonPrimitive.content == id }

    private fun layerIds(style: JsonObject): List<String> =
        layers(style).map { it["id"]!!.jsonPrimitive.content }

    @Test
    fun `mtb profile compiles its YAML layer stack into the trailforks-inspired style`() {
        val raw = composeRaw(catalog.profile("mtb"))
        assertThat(raw).doesNotContain("__TILES__")
        assertThat(raw).doesNotContain("__GLYPHS__")
        assertThat(raw).doesNotContain("__TRAIL_COLOR__")
        assertThat(raw).doesNotContain("__TRAIL_LABEL_COLOR__")

        val style = json.parseToJsonElement(raw).jsonObject
        assertThat(style["name"]!!.jsonPrimitive.content).isEqualTo("map-app mtb")
        assertThat(style["glyphs"]!!.jsonPrimitive.content).isEqualTo("$glyphs/{fontstack}/{range}.pbf")

        val sources = style["sources"]!!.jsonObject
        assertThat(sources.keys).containsExactly(
            "basemap", "trails", "terrain", "routes", "segments", "selected-trail",
            "scrub-marker", "waypoints", "user-location",
        )
        assertThat(sources["basemap"]!!.jsonObject["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/basemap/{z}/{x}/{y}.pbf")
        assertThat(sources["trails"]!!.jsonObject["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/trails/{z}/{x}/{y}.mvt")

        val ids = layerIds(style)
        assertThat(ids).containsExactly(
            "background",
            "basemap-hillshade", "basemap-land-wood", "basemap-land-open", "basemap-land-urban",
            "basemap-water-poly", "basemap-waterway-line", "basemap-building-fill", "basemap-building-3d", "basemap-road-casing", "basemap-road-line",
            "selected-trail-highlight", "route-line", "trails-trail-casing", "trails-trail-line",
            "basemap-road-labels", "basemap-place-labels", "basemap-place-labels-minor", "basemap-peak-dots", "basemap-peak-labels",
            "trails-trail-labels",
            "route-arrows", "osm-direction-arrows-trail-direction-arrows",
            "water-sources-water-markers", "water-sources-water-labels",
            "waypoint-marker", "user-location-halo", "user-location-dot", "scrub-marker-halo", "scrub-marker-dot",
        ).inOrder()
        assertThat(ids.toSet()).hasSize(ids.size)

        assertThat(layerById(style, "background")["paint"]!!.jsonObject["background-color"]!!.jsonPrimitive.content)
            .isEqualTo("#F5F4EF")
        assertThat(layerById(style, "basemap-water-poly")["paint"]!!.jsonObject["fill-color"]!!.jsonPrimitive.content)
            .isEqualTo("#97A8B8")
        assertThat(layerById(style, "basemap-water-poly")["source"]!!.jsonPrimitive.content).isEqualTo("basemap")
        assertThat(layerById(style, "basemap-water-poly")["source-layer"]!!.jsonPrimitive.content).isEqualTo("water")
        assertThat(layerById(style, "trails-trail-line")["source"]!!.jsonPrimitive.content).isEqualTo("trails")
        val trailLine = layerById(style, "trails-trail-line")
        assertThat(trailLine["source-layer"]!!.jsonPrimitive.content).isEqualTo("highways")
        val trailPaint = trailLine["paint"]!!.jsonObject["line-color"].toString()
        assertThat(trailPaint).contains("mtb:scale")
        assertThat(trailPaint).contains("mtb:scale:imba")
        assertThat(trailPaint).contains("sac_scale")
        assertThat(trailPaint).contains("highway")
        assertThat(layerById(style, "trails-trail-labels")["source"]!!.jsonPrimitive.content).isEqualTo("trails")
        assertThat(layerById(style, "trails-trail-labels")["source-layer"]!!.jsonPrimitive.content).isEqualTo("highways")
        assertThat(layerById(style, "water-sources-water-markers")["source"]!!.jsonPrimitive.content).isEqualTo("basemap")
        assertThat(layerById(style, "osm-direction-arrows-trail-direction-arrows")["source"]!!.jsonPrimitive.content)
            .isEqualTo("basemap")
        assertThat(layerById(style, "trails-trail-casing")["paint"]!!.jsonObject["line-color"]!!.jsonPrimitive.content)
            .isEqualTo("#FFFFFF")
        assertThat(layerById(style, "trails-trail-line")["type"]!!.jsonPrimitive.content).isEqualTo("line")
        assertThat(ids).doesNotContain("segments-line")
        assertThat(ids).doesNotContain("segments-chevrons")
        assertThat(layerById(style, "trails-trail-labels")["layout"]!!.jsonObject["symbol-placement"]!!.jsonPrimitive.content)
            .isEqualTo("line")
        val selectedPaint = layerById(style, "selected-trail-highlight")["paint"]!!.jsonObject
        assertThat(selectedPaint["line-opacity"]!!.jsonPrimitive.double).isWithin(0.001).of(0.38)
        val routePaint = layerById(style, "route-line")["paint"]!!.jsonObject
        assertThat(routePaint["line-color"]!!.jsonPrimitive.content).isEqualTo("#FFB300")
        assertThat(routePaint["line-opacity"].toString()).contains("0.82")
        assertThat(layerById(style, "scrub-marker-dot")["paint"]!!.jsonObject["circle-color"]!!.jsonPrimitive.content)
            .isEqualTo("#FFB300")
        assertThat(layerById(style, "user-location-dot")["paint"]!!.jsonObject["circle-color"]!!.jsonPrimitive.content)
            .isEqualTo("#1E6C88")

        val waypointPin = layerById(style, "waypoint-marker")
        val iconImage = waypointPin["layout"]!!.jsonObject["icon-image"]!!.jsonArray
        assertThat(iconImage[0].jsonPrimitive.content).isEqualTo("get")
        assertThat(iconImage[1].jsonPrimitive.content).isEqualTo("sprite")
        assertThat(ids).doesNotContain("waypoint-label")

        val trailArrows = layerById(style, "osm-direction-arrows-trail-direction-arrows")
        assertThat(trailArrows["source-layer"]!!.jsonPrimitive.content).isEqualTo("transportation")
        assertThat(trailArrows["layout"]!!.jsonObject["symbol-spacing"]!!.jsonArray[4].jsonPrimitive.int).isEqualTo(70)
        assertThat(trailArrows["paint"]!!.jsonObject["icon-opacity"]!!.jsonPrimitive.double).isWithin(0.001).of(0.62)
        assertThat(ids.indexOf("route-arrows")).isLessThan(ids.indexOf("osm-direction-arrows-trail-direction-arrows"))
        assertThat(ids.indexOf("selected-trail-highlight")).isLessThan(ids.indexOf("trails-trail-casing"))
        assertThat(ids.indexOf("route-line")).isLessThan(ids.indexOf("trails-trail-casing"))
    }

    @Test
    fun `route layer settings and stack position control the route highlight`() {
        val mtb = catalog.profile("mtb")
        val route = mtb.layers.first { it.id == "route" }.copy(
            config = RouteLayerConfig(opacity = 0.5, showArrows = false),
        )
        val layers = mtb.layers.map { if (it.id == "route") route else it }
        val style = compose(mtb, layers)
        val routePaint = layerById(style, "route-line")["paint"]!!.jsonObject
        assertThat(routePaint["line-opacity"].toString()).contains("0.5")
        assertThat(layerIds(style)).doesNotContain("route-arrows")
        assertThat(layerIds(style).indexOf("route-line")).isLessThan(layerIds(style).indexOf("trails-trail-line"))

        val moved = mtb.layers.filterNot { it.id == "route" } + route
        val movedIds = layerIds(compose(mtb, moved))
        assertThat(movedIds.indexOf("route-line")).isGreaterThan(movedIds.indexOf("trails-trail-line"))
    }

    @Test
    fun `poi layer uses one configured icon and colour for its selected categories`() {
        val mtb = catalog.profile("mtb")
        val layers = mtb.layers.map {
            if (it.id == "water-sources") {
                it.copy(
                    config = PoiLayerConfig(
                        categories = listOf("water", "parking"),
                        icon = "parking",
                        color = "#00FF00",
                        showLabels = true,
                    ),
                )
            } else {
                it
            }
        }
        val style = compose(mtb, layers)
        val waterMarkers = layerById(style, "water-sources-water-markers")
        assertThat(waterMarkers["layout"]!!.jsonObject["icon-image"]!!.jsonPrimitive.content)
            .isEqualTo("marker-parking-00ff00")
        val poiMarkers = layerById(style, "water-sources-poi-markers")
        assertThat(poiMarkers["layout"]!!.jsonObject["icon-image"]!!.jsonPrimitive.content)
            .isEqualTo("marker-parking-00ff00")
        val icons = style["metadata"]!!.jsonObject["map-app:icons"]!!.jsonObject
        assertThat(icons["marker-parking-00ff00"]!!.jsonPrimitive.content).isEqualTo("parking:#00FF00")
    }

    @Test
    fun `enabled raster layers derive cache paths from tile URLs at their stack position`() {
        val mtb = catalog.profile("mtb")
        val layers = mtb.layers.map {
            if (it.config is RasterLayerConfig) it.copy(enabled = true) else it
        }
        val style = compose(mtb, layers)
        val sources = style["sources"]!!.jsonObject
        val yearlyConfig = mtb.layers.first { it.id == "strava-yearly" }.config as RasterLayerConfig
        val weeklyConfig = mtb.layers.first { it.id == "strava-weekly" }.config as RasterLayerConfig
        val yearlyPath = TileCatalog.overlayTilePath(
            heatmapAuthProviderId(yearlyConfig.loginUrl, yearlyConfig.cookieDomain),
            yearlyConfig.tileUrl,
        )
        val weeklyPath = TileCatalog.overlayTilePath(
            heatmapAuthProviderId(weeklyConfig.loginUrl, weeklyConfig.cookieDomain),
            weeklyConfig.tileUrl,
        )
        assertThat(sources["raster-strava-yearly"]!!.jsonObject["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/overlay/$yearlyPath/{z}/{x}/{y}.png")
        assertThat(sources["raster-strava-weekly"]!!.jsonObject["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/overlay/$weeklyPath/{z}/{x}/{y}.png")
        assertThat(yearlyPath).isNotEqualTo(weeklyPath)
        val ids = layerIds(style)
        assertThat(ids.indexOf("strava-yearly-raster")).isLessThan(ids.indexOf("selected-trail-highlight"))
        assertThat(ids.indexOf("strava-weekly-raster")).isLessThan(ids.indexOf("selected-trail-highlight"))
        val yearlyPaint = layerById(style, "strava-yearly-raster")["paint"]!!.jsonObject
        assertThat(yearlyPaint["raster-opacity"]!!.jsonPrimitive.double).isWithin(0.001).of(0.62)
        assertThat(yearlyPaint["raster-hue-rotate"]!!.jsonPrimitive.double).isWithin(0.001).of(0.0)
        assertThat(yearlyPaint["raster-saturation"]!!.jsonPrimitive.double).isWithin(0.001).of(0.10)
        val weeklyPaint = layerById(style, "strava-weekly-raster")["paint"]!!.jsonObject
        assertThat(weeklyPaint["raster-opacity"]!!.jsonPrimitive.double).isWithin(0.001).of(1.0)
        assertThat(weeklyPaint["raster-hue-rotate"]!!.jsonPrimitive.double).isWithin(0.001).of(0.0)
        assertThat(weeklyPaint["raster-saturation"]!!.jsonPrimitive.double).isWithin(0.001).of(0.0)
        assertThat(weeklyPaint["raster-contrast"]!!.jsonPrimitive.double).isWithin(0.001).of(0.0)

        val purpleLayers = layers.map {
            if (it.id == "strava-yearly") {
                it.copy(config = (it.config as RasterLayerConfig).copy(colorPreset = "purple"))
            } else {
                it
            }
        }
        val purple = compose(mtb, purpleLayers)
        assertThat(layerById(purple, "strava-yearly-raster")["paint"]!!.jsonObject["raster-hue-rotate"]!!.jsonPrimitive.double)
            .isWithin(0.001).of(270.0)

        val blank = layers.map {
            if (it.id == "strava-weekly") it.copy(config = (it.config as RasterLayerConfig).copy(tileUrl = "")) else it
        }
        val filtered = compose(mtb, blank)
        assertThat(layerIds(filtered)).contains("strava-yearly-raster")
        assertThat(layerIds(filtered)).doesNotContain("strava-weekly-raster")
    }

    @Test
    fun `raster layer with missing URL variables stays hidden until configured`() {
        val mtb = catalog.profile("mtb")
        val enabled = mtb.layers.map {
            if (it.id == "strava-personal") it.copy(enabled = true) else it
        }
        val unresolved = compose(mtb, enabled)
        assertThat(layerIds(unresolved)).doesNotContain("strava-personal-raster")

        val personal = mtb.layers.first { it.id == "strava-personal" }
        val config = personal.config as RasterLayerConfig
        val resolvedConfig = config.copy(urlVariables = mapOf("athlete_id" to "12345"))
        val resolvedLayers = enabled.map {
            if (it.id == "strava-personal") it.copy(config = resolvedConfig) else it
        }
        val resolved = compose(mtb, resolvedLayers)
        val path = TileCatalog.overlayTilePath(
            heatmapAuthProviderId(resolvedConfig.loginUrl, resolvedConfig.cookieDomain),
            resolvedConfig.resolvedTileUrl(),
        )
        assertThat(resolved["sources"]!!.jsonObject["raster-strava-personal"]!!.jsonObject["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/overlay/$path/{z}/{x}/{y}.png")
    }

    @Test
    fun `basemap settings hide terrain and labels`() {
        val mtb = catalog.profile("mtb")
        val layers = mtb.layers.map {
            if (it.config is BasemapLayerConfig) {
                it.copy(config = BasemapLayerConfig(hillshade = false, labels = false))
            } else it
        }
        val ids = layerIds(compose(mtb, layers))
        assertThat(ids).doesNotContain("basemap-hillshade")
        assertThat(ids).doesNotContain("basemap-place-labels")
        assertThat(ids).contains("basemap-land-open")
    }

    @Test
    fun `layer stack order duplication and toggles drive the compiled style`() {
        val mtb = catalog.profile("mtb")
        val trails = mtb.layers.first { it.id == "trails" }
        val water = mtb.layers.first { it.id == "water-sources" }
        val layers = mtb.layers.map { layer ->
            when (layer.id) {
                "trails" -> layer.copy(enabled = false)
                "water-sources" -> water.copy(id = "parking", title = "Parking", config = PoiLayerConfig(categories = listOf("parking"), showLabels = false))
                else -> layer
            }
        } + trails.copy(id = "trails-copy", title = "Trails copy", config = TrailsLayerConfig("map_style/profile_hiking.json", showLabels = false))
        val style = compose(mtb, layers)
        val ids = layerIds(style)
        assertThat(ids).contains("trails-copy-trail-line")
        assertThat(ids).contains("parking-poi-markers")
        assertThat(ids).doesNotContain("parking-poi-labels")
        assertThat(ids).doesNotContain("trails-trail-line")
        assertThat(ids).doesNotContain("trails-copy-trail-labels")
        assertThat(ids).doesNotContain("water-sources-water-markers")
        assertThat(ids).doesNotContain("water-sources-spring-markers")
        val poiFilter = layerById(style, "parking-poi-markers")["filter"].toString()
        assertThat(poiFilter).contains("parking")
        assertThat(layerIds(style).indexOf("selected-trail-highlight")).isLessThan(layerIds(style).indexOf("trails-copy-trail-casing"))
    }

    @Test
    fun `local difficulty mappings swap trail colours and labels without changing the template`() {
        val mtb = catalog.profile("mtb")
        val global = composeRaw(mtb, mapping = catalog.difficultyMappingOrNull("global")!!)
        val us = composeRaw(mtb, mapping = catalog.difficultyMappingOrNull("us")!!)
        val nz = composeRaw(mtb, mapping = catalog.difficultyMappingOrNull("nz")!!)

        assertThat(global).contains("#7A3E8F")
        assertThat(us).doesNotContain("#7A3E8F")
        assertThat(us).contains("#46B414")
        assertThat(us).contains("#148CF0")
        assertThat(us).contains("#15171A")
        assertThat(nz).doesNotContain("#8A3A82")
        assertThat(nz).contains("#1B5FA8")
        assertThat(us).contains("#854E85")

        assertThat(catalog.resolvedDifficultyMapping("auto", com.rpbritton.mapapp.core.model.LatLng(43.76, -70.32)).key).isEqualTo("us")
        assertThat(catalog.resolvedDifficultyMapping("auto", com.rpbritton.mapapp.core.model.LatLng(-41.3, 174.8)).key).isEqualTo("nz")
        assertThat(catalog.resolvedDifficultyMapping("auto", com.rpbritton.mapapp.core.model.LatLng(47.1, 9.6)).key).isEqualTo("global")
    }

    @Test
    fun `a new profile composes from its YAML layer definitions without code changes`() {
        val base = catalog.profile("hiking")
        val road = base.copy(
            key = "road",
            title = "Road cycling",
            icon = "road",
            layers = listOf(
                MapLayerInstance("basemap", "OpenFreeMap", config = BasemapLayerConfig()),
                MapLayerInstance("trails", "Road trails", config = TrailsLayerConfig("map_style/profile_gravel.json")),
            ),
        )
        val raw = composeRaw(road)
        assertThat(raw).contains("\"name\":\"map-app road\"")
        assertThat(raw).contains("\"id\":\"trails-trail-line\"")
        assertThat(raw).contains("\"id\":\"trails-trail-labels\"")
    }

    @Test
    fun `custom profile and layer settings drive raster route segments arrows and POI styling`() {
        val base = catalog.profile("mtb")
        val customCategory = com.rpbritton.mapapp.core.model.PoiCategoryDef(
            key = "cafe",
            title = "Cafe",
            kinds = listOf("cafe", "bakery"),
            icon = "parking",
            color = "#123456",
        )
        val profile = base.copy(
            mapTheme = base.mapTheme.copy(
                spriteName = "custom",
                userLocationColor = "#112233",
                scrubMarkerColor = "#445566",
                selectedTrailOpacity = 0.2,
                selectedTrailWidthScale = 2.0,
                trailAccessColor = "#111111",
            ),
            poiCategories = base.poiCategories + customCategory,
        )
        val layers = profile.layers.map { layer ->
            when (layer.id) {
                "strava-yearly" -> layer.copy(
                    enabled = true,
                    config = (layer.config as RasterLayerConfig).copy(
                        minZoom = 5,
                        maxZoom = 18,
                        tileSize = 512,
                    ),
                )
                "route" -> layer.copy(
                    config = (layer.config as RouteLayerConfig).copy(
                        color = "#AABBCC",
                        widthScale = 2.0,
                        arrowSpacingPx = 90,
                        arrowColor = "#102030",
                        arrowOutlineColor = "#304050",
                    ),
                )
                "osm-direction-arrows" -> layer.copy(
                    config = com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig(
                        attribute = "dir",
                        color = "#123123",
                        outlineColor = "#321321",
                        iconSizeScale = 1.2,
                    ),
                )
                "water-sources" -> layer.copy(
                    config = PoiLayerConfig(
                        categories = listOf("cafe"),
                        icon = "parking",
                        color = "#00FF00",
                        showLabels = false,
                    ),
                )
                else -> layer
            }
        }
        val style = compose(profile, layers)
        assertThat(style["sprite"]!!.jsonPrimitive.content).endsWith("/sprites/custom")
        assertThat(layerById(style, "user-location-dot")["paint"]!!.jsonObject["circle-color"]!!.jsonPrimitive.content)
            .isEqualTo("#112233")
        assertThat(layerById(style, "scrub-marker-dot")["paint"]!!.jsonObject["circle-color"]!!.jsonPrimitive.content)
            .isEqualTo("#445566")
        val selected = layerById(style, "selected-trail-highlight")["paint"]!!.jsonObject
        assertThat(selected["line-opacity"]!!.jsonPrimitive.double).isWithin(0.001).of(0.2)
        assertThat(selected["line-width"].toString()).contains("18.0")

        val rasterSource = style["sources"]!!.jsonObject["raster-strava-yearly"]!!.jsonObject
        assertThat(rasterSource["minzoom"]!!.jsonPrimitive.int).isEqualTo(5)
        assertThat(rasterSource["maxzoom"]!!.jsonPrimitive.int).isEqualTo(18)
        assertThat(rasterSource["tileSize"]!!.jsonPrimitive.int).isEqualTo(512)

        val routePaint = layerById(style, "route-line")["paint"]!!.jsonObject
        assertThat(routePaint["line-color"]!!.jsonPrimitive.content).isEqualTo("#AABBCC")
        assertThat(routePaint["line-width"].toString()).contains("13.6")
        val routeArrows = layerById(style, "route-arrows")
        assertThat(routeArrows["layout"]!!.jsonObject["symbol-spacing"]!!.jsonPrimitive.int).isEqualTo(90)
        assertThat(routeArrows["layout"]!!.jsonObject["icon-image"]!!.jsonPrimitive.content)
            .isEqualTo("chevron-102030-304050")

        val arrows = layerById(style, "osm-direction-arrows-trail-direction-arrows")
        assertThat(arrows["source"]!!.jsonPrimitive.content).isEqualTo("basemap")
        assertThat(arrows["source-layer"]!!.jsonPrimitive.content).isEqualTo("transportation")
        assertThat(arrows["filter"].toString()).contains("dir")
        assertThat(arrows["filter"].toString()).contains("track")
        assertThat(arrows["layout"]!!.jsonObject["icon-image"]!!.jsonPrimitive.content)
            .isEqualTo("chevron-123123-321321")

        val cafeMarkers = layerById(style, "water-sources-poi-markers")
        assertThat(cafeMarkers["filter"].toString()).contains("cafe")
        assertThat(cafeMarkers["filter"].toString()).contains("bakery")
        assertThat(cafeMarkers["layout"]!!.jsonObject["icon-image"]!!.jsonPrimitive.content)
            .isEqualTo("marker-parking-00ff00")
    }

    @Test
    fun `profile map source attribution and revision customize core tile URLs`() {
        val mtb = catalog.profile("mtb")
        val profile = mtb.copy(
            mapTheme = mtb.mapTheme.copy(
                basemapAttribution = "© Custom basemap",
                trailsAttribution = "© Custom trails",
                terrainUrl = "https://tiles.example.com/dem/{z}/{x}/{y}.png",
            ),
        )
        val style = compose(profile, mapSourceRevision = "rev123")
        val base = style["sources"]!!.jsonObject["basemap"]!!.jsonObject
        assertThat(base["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/basemap/{z}/{x}/{y}.pbf?v=rev123")
        assertThat(base["attribution"]!!.jsonPrimitive.content).isEqualTo("© Custom basemap")
        val trails = style["sources"]!!.jsonObject["trails"]!!.jsonObject
        assertThat(trails["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/trails/{z}/{x}/{y}.mvt?v=rev123")
        assertThat(trails["attribution"]!!.jsonPrimitive.content).isEqualTo("© Custom trails")
        val terrain = style["sources"]!!.jsonObject["terrain"]!!.jsonObject
        assertThat(terrain["tiles"]!!.jsonArray.first().jsonPrimitive.content)
            .isEqualTo("$tiles/dem/{z}/{x}/{y}.png?v=rev123")
    }

    @Test
    fun `style expressions obey MapLibre parsing rules`() {
        for (profile in catalog.profiles) {
            val style = compose(profile)
            for (layer in layers(style)) {
                val id = layer["id"]!!.jsonPrimitive.content
                for (prop in listOf("filter", "layout", "paint")) {
                    val value = layer[prop] ?: continue
                    val problems = ArrayList<String>()
                    validateExpression(value, "$id.$prop", problems, allowZoom = true)
                    assertThat(problems).isEmpty()
                }
            }
        }
    }

    @Test
    fun `text fonts and icons used by the style are bundled`() {
        val assetsRoot = findRepoFile("apps/android/core/map/src/main/assets")
        val usedFonts = HashSet<String>()
        val usedIcons = HashSet<String>()
        fun collect(element: JsonElement) {
            when (element) {
                is JsonObject -> element.forEach { (key, value) ->
                    if (key == "text-font" && value is JsonArray) {
                        value.forEach { usedFonts += it.jsonPrimitive.content }
                    } else {
                        collect(value)
                    }
                    if (key == "icon-image") usedIcons += iconNames(value)
                }
                is JsonArray -> element.forEach { collect(it) }
                else -> Unit
            }
        }
        for (profile in catalog.profiles) collect(compose(profile))
        assertThat(usedFonts).containsAtLeast("Noto Sans Regular", "Noto Sans Bold")
        for (font in usedFonts) {
            val dir = File(assetsRoot, "fonts/$font")
            assertThat(dir.isDirectory).isTrue()
            assertThat(File(dir, "0-255.pbf").exists()).isTrue()
        }
        assertThat(usedIcons).isNotEmpty()
        val bundledIcons = usedIcons.filter { it in MapIconNames.all }
        assertThat(MapIconNames.all).containsAtLeastElementsIn(bundledIcons)
        val customIcons = usedIcons - MapIconNames.all
        customIcons.forEach { icon ->
            assertThat(icon).matches("(marker-[a-z-]+-[0-9a-f]{6}|chevron(-both)?-[0-9a-f]{6}-[0-9a-f]{6})")
        }
    }

    private fun iconNames(value: JsonElement): Set<String> = when (value) {
        is JsonPrimitive -> if (value.isString && (value.content.startsWith("marker-") || value.content.startsWith("chevron"))) setOf(value.content) else emptySet()
        is JsonArray -> {
            val op = (value.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content
            val out = HashSet<String>()
            when (op) {
                "match" -> {
                    var i = 2
                    while (i < value.size - 1) {
                        out += iconNames(value[i + 1])
                        i += 2
                    }
                    out += iconNames(value.last())
                }
                "case" -> {
                    var i = 2
                    while (i < value.size - 1) {
                        out += iconNames(value[i])
                        i += 2
                    }
                    out += iconNames(value.last())
                }
                else -> value.forEach { out += iconNames(it) }
            }
            out
        }
        is JsonObject -> value.values.flatMapTo(HashSet()) { iconNames(it) }
    }

    private fun validateExpression(element: JsonElement, path: String, problems: MutableList<String>, allowZoom: Boolean) {
        when (element) {
            is JsonObject -> element.forEach { (k, v) -> validateExpression(v, "$path.$k", problems, allowZoom = true) }
            is JsonArray -> {
                val op = (element.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (op == null) {
                    element.forEachIndexed { i, e -> validateExpression(e, "$path[$i]", problems, allowZoom) }
                    return
                }
                val size = element.size
                when (op) {
                    "zoom" -> if (!allowZoom) problems += "$path: zoom used outside top-level interpolate/step input"
                    "interpolate" -> {
                        if (size < 5 || (size - 1) % 2 != 0) problems += "$path: interpolate bad arity $size"
                        val zoomInput = size >= 3 && (element[2] as? JsonArray)?.let { it.size == 1 && (it[0] as? JsonPrimitive)?.content == "zoom" } == true
                        if (zoomInput) {
                            validateExpression(element[1], "$path[1]", problems, allowZoom = false)
                            for (i in 3 until size) validateExpression(element[i], "$path[$i]", problems, allowZoom = false)
                        } else {
                            problems += "$path: zoom interpolate must be top-level"
                        }
                    }
                    "step" -> {
                        if (size < 5 || (size - 2) % 2 != 0) problems += "$path: step bad arity $size"
                        val zoomInput = size > 1 && (element[1] as? JsonArray)?.let { it.size == 1 && (it[0] as? JsonPrimitive)?.content == "zoom" } == true
                        for (i in 1 until size) validateExpression(element[i], "$path[$i]", problems, allowZoom = zoomInput && i == 1)
                    }
                    "case" -> {
                        if (size < 4 || size % 2 != 0) problems += "$path: case bad arity $size"
                        for (i in 1 until size) validateExpression(element[i], "$path[$i]", problems, allowZoom = false)
                    }
                    "match" -> {
                        if (size < 5 || size % 2 != 1) problems += "$path: match bad arity $size"
                        for (i in 1 until size) validateExpression(element[i], "$path[$i]", problems, allowZoom = false)
                    }
                    "literal" -> if (size != 2) problems += "$path: literal bad arity $size"
                    else -> element.drop(1).forEachIndexed { i, e -> validateExpression(e, "$path[${i + 1}]", problems, allowZoom = false) }
                }
            }
            else -> Unit
        }
    }
}
