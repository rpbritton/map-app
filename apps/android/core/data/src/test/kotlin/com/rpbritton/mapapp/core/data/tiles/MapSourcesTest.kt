package com.rpbritton.mapapp.core.data.tiles

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.MapThemeConfig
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MapSourcesTest {
    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var repository: MapSourceRepository
    private lateinit var resolver: MapSourceResolver

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        java.io.File(context.filesDir, "maps/basemap.mbtiles").delete()
        java.io.File(context.filesDir, "maps/osm.mbtiles").delete()
        java.io.File(context.filesDir, "maps/base.mbtiles").delete()
        server = MockWebServer().apply { start() }
        repository = MapSourceRepository(context)
        resolver = MapSourceResolver(repository, OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
        java.io.File(context.filesDir, "maps/basemap.mbtiles").delete()
        java.io.File(context.filesDir, "maps/osm.mbtiles").delete()
        java.io.File(context.filesDir, "maps/base.mbtiles").delete()
    }

    @Test
    fun `remote profile URL templates are fetched with expected format`() = runTest {
        val theme = MapThemeConfig(
            basemapUrl = "http://127.0.0.1:${server.port}/basemap/{z}/{x}/{y}.pbf",
            overlayUrl = "http://127.0.0.1:${server.port}/osm/{z}/{x}/{y}.pbf",
            terrainUrl = "http://127.0.0.1:${server.port}/dem/{z}/{x}/{y}.png",
        )
        resolver.update(theme, emptyMap())
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/x-protobuf").setBody(Buffer().write(byteArrayOf(1, 2, 3))))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/x-protobuf").setBody(Buffer().write(byteArrayOf(6, 7, 8))))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "image/png").setBody(Buffer().write(byteArrayOf(4, 5))))

        val basemap = resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(3, 1, 2))
        assertThat(basemap).isInstanceOf(TileFetch.Data::class.java)
        val basemapData = (basemap as TileFetch.Data).tile
        assertThat(basemapData.format).isEqualTo(TileFormat.MVT)
        assertThat(basemapData.bytes).isEqualTo(byteArrayOf(1, 2, 3))
        assertThat(server.takeRequest().path).isEqualTo("/basemap/3/1/2.pbf")

        val overlay = resolver.fetch(TileCatalog.SOURCE_OSM, TileCoord(14, 2, 3))
        assertThat(overlay).isInstanceOf(TileFetch.Data::class.java)
        assertThat((overlay as TileFetch.Data).tile.bytes).isEqualTo(byteArrayOf(6, 7, 8))
        assertThat(server.takeRequest().path).isEqualTo("/osm/14/2/3.pbf")

        val terrain = resolver.fetch(TileCatalog.SOURCE_TERRAIN, TileCoord(2, 3, 3))
        assertThat(terrain).isInstanceOf(TileFetch.Data::class.java)
        assertThat((terrain as TileFetch.Data).tile.format).isEqualTo(TileFormat.PNG)
        assertThat(server.takeRequest().path).isEqualTo("/dem/2/3/3.png")
        assertThat(resolver.fetch(TileCatalog.SOURCE_CONTOURS, TileCoord(1, 0, 0))).isNull()
    }

    @Test
    fun `imported mbtiles replaces the bundled core source`() = runTest {
        val sourceFile = java.io.File(context.cacheDir, "region-base.mbtiles").apply { delete() }
        val db = SQLiteDatabase.openOrCreateDatabase(sourceFile, null)
        db.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)")
        db.execSQL("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
        db.execSQL("INSERT INTO metadata VALUES ('format', 'pbf')")
        db.execSQL("INSERT INTO tiles VALUES (1, 0, 1, ?)", arrayOf<Any>(byteArrayOf(9, 8, 7)))
        db.close()

        val imported = repository.importMbtiles(TileCatalog.SOURCE_OSM, Uri.fromFile(sourceFile)).getOrThrow()
        assertThat(imported.file.isFile).isTrue()
        resolver.update(MapThemeConfig(), repository.imported.value)
        val fetched = resolver.fetch(TileCatalog.SOURCE_OSM, TileCoord(1, 0, 0))
        assertThat(fetched).isInstanceOf(TileFetch.Data::class.java)
        val tile = (fetched as TileFetch.Data).tile
        assertThat(tile.format).isEqualTo(TileFormat.MVT)
        assertThat(tile.bytes).isEqualTo(byteArrayOf(9, 8, 7))
    }

    @Test
    fun `TileJSON basemap URL resolves and caches the tile template`() = runTest {
        val tileJsonUrl = "http://127.0.0.1:${server.port}/planet.json"
        val tileUrl = "http://127.0.0.1:${server.port}/planet/{z}/{x}/{y}.pbf"
        resolver.update(MapThemeConfig(basemapUrl = tileJsonUrl), emptyMap())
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
    fun `imported basemap MBTiles overrides the profile basemap URL`() = runTest {
        val sourceFile = java.io.File(context.cacheDir, "region-basemap.mbtiles").apply { delete() }
        val db = SQLiteDatabase.openOrCreateDatabase(sourceFile, null)
        db.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)")
        db.execSQL("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
        db.execSQL("INSERT INTO metadata VALUES ('format', 'pbf')")
        db.execSQL("INSERT INTO tiles VALUES (1, 0, 1, ?)", arrayOf<Any>(byteArrayOf(9, 8, 7)))
        db.close()

        repository.importMbtiles(TileCatalog.SOURCE_BASEMAP, Uri.fromFile(sourceFile)).getOrThrow()
        resolver.update(MapThemeConfig(basemapUrl = "http://127.0.0.1:${server.port}/never"), repository.imported.value)
        val fetched = resolver.fetch(TileCatalog.SOURCE_BASEMAP, TileCoord(1, 0, 0))
        assertThat(fetched).isInstanceOf(TileFetch.Data::class.java)
        assertThat((fetched as TileFetch.Data).tile.bytes).isEqualTo(byteArrayOf(9, 8, 7))
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `source revision changes with remote URLs and imported files`() {
        val theme = MapThemeConfig(basemapUrl = "https://a.example/{z}/{x}/{y}.pbf")
        val revision = MapSourceResolver.computeRevision(theme, emptyMap())
        val changedUrl = MapSourceResolver.computeRevision(theme.copy(basemapUrl = "https://b.example/{z}/{x}/{y}.pbf"), emptyMap())
        assertThat(changedUrl).isNotEqualTo(revision)
        val changedOverlay = MapSourceResolver.computeRevision(theme.copy(overlayUrl = "https://b.example/osm/{z}/{x}/{y}.pbf"), emptyMap())
        assertThat(changedOverlay).isNotEqualTo(revision)

        val imported = mapOf(
            TileCatalog.SOURCE_BASEMAP to ImportedMapFile(TileCatalog.SOURCE_BASEMAP, java.io.File("basemap.mbtiles"), 100, 1),
        )
        val changedImport = MapSourceResolver.computeRevision(theme, imported)
        assertThat(changedImport).isNotEqualTo(revision)
    }
}
