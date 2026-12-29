package com.rpbritton.mapapp.core.data.tiles

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test

class MapSourcesTest {
    private lateinit var server: MockWebServer
    private lateinit var resolver: MapSourceResolver

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        resolver = MapSourceResolver(OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `remote profile URL templates are fetched with expected format`() = runTest {
        resolver.update(
            basemapUrl = "http://127.0.0.1:${server.port}/basemap/{z}/{x}/{y}.pbf",
            trailsUrl = "http://127.0.0.1:${server.port}/trails/{z}/{x}/{y}.mvt",
            terrainUrl = "http://127.0.0.1:${server.port}/dem/{z}/{x}/{y}.png",
        )
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/x-protobuf").setBody(Buffer().write(byteArrayOf(1, 2, 3))))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/vnd.mapbox-vector-tile").setBody(Buffer().write(byteArrayOf(6, 7))))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "image/png").setBody(Buffer().write(byteArrayOf(4, 5))))

        val basemap = resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(3, 1, 2))
        assertThat(basemap).isInstanceOf(TileFetch.Data::class.java)
        val basemapData = (basemap as TileFetch.Data).tile
        assertThat(basemapData.format).isEqualTo(TileFormat.MVT)
        assertThat(basemapData.bytes).isEqualTo(byteArrayOf(1, 2, 3))
        assertThat(server.takeRequest().path).isEqualTo("/basemap/3/1/2.pbf")

        val trails = resolver.fetch(TileCatalog.SOURCE_TRAILS, TileCoord(4, 5, 6))
        assertThat(trails).isInstanceOf(TileFetch.Data::class.java)
        val trailsData = (trails as TileFetch.Data).tile
        assertThat(trailsData.format).isEqualTo(TileFormat.MVT)
        assertThat(trailsData.bytes).isEqualTo(byteArrayOf(6, 7))
        assertThat(server.takeRequest().path).isEqualTo("/trails/4/5/6.mvt")

        val terrain = resolver.fetch(TileCatalog.SOURCE_TERRAIN, TileCoord(2, 3, 3))
        assertThat(terrain).isInstanceOf(TileFetch.Data::class.java)
        assertThat((terrain as TileFetch.Data).tile.format).isEqualTo(TileFormat.PNG)
        assertThat(server.takeRequest().path).isEqualTo("/dem/2/3/3.png")
        assertThat(resolver.fetch("unknown", TileCoord(1, 0, 0))).isEqualTo(TileFetch.NotFound)
    }

    @Test
    fun `TileJSON basemap URL resolves and caches the tile template`() = runTest {
        val tileJsonUrl = "http://127.0.0.1:${server.port}/planet.json"
        val tileUrl = "http://127.0.0.1:${server.port}/planet/{z}/{x}/{y}.pbf"
        resolver.update(basemapUrl = tileJsonUrl, trailsUrl = null, terrainUrl = null)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"tiles":["$tileUrl"]}"""),
        )
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/x-protobuf").setBody(Buffer().write(byteArrayOf(1))))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/x-protobuf").setBody(Buffer().write(byteArrayOf(2))))

        val first = resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(3, 1, 2))
        assertThat(first).isInstanceOf(TileFetch.Data::class.java)
        assertThat(server.takeRequest().path).isEqualTo("/planet.json")
        assertThat(server.takeRequest().path).isEqualTo("/planet/3/1/2.pbf")

        val second = resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(3, 2, 2))
        assertThat(second).isInstanceOf(TileFetch.Data::class.java)
        assertThat(server.takeRequest().path).isEqualTo("/planet/3/2/2.pbf")
    }

    @Test
    fun `404 and 204 tile responses are normal not found`() = runTest {
        resolver.update(
            basemapUrl = "http://127.0.0.1:${server.port}/basemap/{z}/{x}/{y}.pbf",
            trailsUrl = null,
            terrainUrl = null,
        )
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(204))
        assertThat(resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(3, 1, 2))).isEqualTo(TileFetch.NotFound)
        assertThat(resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(3, 1, 3))).isEqualTo(TileFetch.NotFound)
    }

    @Test
    fun `updateFrom uses the active profile layer URLs`() {
        val catalog = SportProfileCatalog.parseYaml(
            """
            profiles:
              - key: a
                title: A
                layers:
                  - id: basemap
                    kind: basemap
                    settings:
                      tile_url: "https://basemap.example/{z}/{x}/{y}.pbf"
                  - id: trails
                    kind: trails
                    enabled: false
                    settings:
                      tile_url: "https://trails.example/{z}/{x}/{y}.mvt"
                      style_asset: map_style/profile_mtb.json
                legends: []
            """.trimIndent(),
        )
        resolver.updateFrom(AppSettings(activeProfileKey = "a"), catalog)
        assertThat(resolver.revision).isEqualTo(
            MapSourceResolver.computeRevision(
                "https://basemap.example/{z}/{x}/{y}.pbf",
                "https://trails.example/{z}/{x}/{y}.mvt",
                null,
            ),
        )
    }

    @Test
    fun `basemap returns not found when no URL is configured`() = runTest {
        resolver.update(basemapUrl = null, trailsUrl = null, terrainUrl = null)
        assertThat(resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(3, 1, 2))).isEqualTo(TileFetch.NotFound)
    }

    @Test
    fun `source revision changes with remote URLs`() {
        val revision = MapSourceResolver.computeRevision("https://a.example/{z}/{x}/{y}.pbf", null, null)
        val changedUrl = MapSourceResolver.computeRevision("https://b.example/{z}/{x}/{y}.pbf", null, null)
        assertThat(changedUrl).isNotEqualTo(revision)
        val changedTrails = MapSourceResolver.computeRevision(
            "https://a.example/{z}/{x}/{y}.pbf",
            "https://trails.example/{z}/{x}/{y}.mvt",
            null,
        )
        assertThat(changedTrails).isNotEqualTo(revision)
        val changedTerrain = MapSourceResolver.computeRevision(
            "https://a.example/{z}/{x}/{y}.pbf",
            null,
            "https://terrain.example/{z}/{x}/{y}.png",
        )
        assertThat(changedTerrain).isNotEqualTo(revision)
    }
}
