package com.rpbritton.mapapp.core.data.route

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.data.db.RoutesDatabase
import com.rpbritton.mapapp.core.data.offline.OfflineScheduler
import com.rpbritton.mapapp.core.data.overlay.InMemoryCookieStore
import com.rpbritton.mapapp.core.data.overlay.OverlayRepository
import com.rpbritton.mapapp.core.data.tiles.InMemoryTileStore
import com.rpbritton.mapapp.core.model.GpxPoint
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.OfflineState
import com.rpbritton.mapapp.core.model.RouteSourceKind
import com.rpbritton.mapapp.core.model.TrailSegment
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class FakeScheduler : OfflineScheduler {
    val enqueued = ArrayList<String>()
    val cancelled = ArrayList<String>()
    override fun enqueue(routeId: String) {
        enqueued += routeId
    }
    override fun cancel(routeId: String) {
        cancelled += routeId
    }
}

@RunWith(RobolectricTestRunner::class)
class RouteRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: RoutesDatabase
    private lateinit var store: InMemoryTileStore
    private lateinit var scheduler: FakeScheduler
    private lateinit var overlayRepository: OverlayRepository
    private lateinit var repository: RouteRepository
    private lateinit var workDir: File

    private val gpxBytes = GpxCodecTestSupport.gpx("Fake Route")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, RoutesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workDir = File(context.cacheDir, "route-repo-${System.nanoTime()}").apply { mkdirs() }
        store = InMemoryTileStore()
        scheduler = FakeScheduler()
        overlayRepository = OverlayRepository(context, InMemoryCookieStore(), OkHttpClient(), File(workDir, "hints"))
        repository = RouteRepository(
            dao = database.routeDao(),
            gpxDir = File(workDir, "gpx"),
            tileStore = store,
            overlayRepository = overlayRepository,
            scheduler = scheduler,
        )
    }

    @After
    fun tearDown() {
        database.close()
        workDir.deleteRecursively()
    }

    @Test
    fun `importLocalFile caches the gpx file and parses stats`() = runTest {
        val route = repository.importLocalFile("file-1.gpx", gpxBytes)
        assertThat(route.id).startsWith("local-")
        assertThat(route.name).isEqualTo("Fake Route")
        assertThat(route.source).isEqualTo(RouteSourceKind.LOCAL_FILE)
        assertThat(route.offlineState).isEqualTo(OfflineState.NONE)
        assertThat(route.stats.distanceM).isGreaterThan(200.0)
        assertThat(route.elevationProfile).hasSize(3)
        assertThat(File(route.localPath).exists()).isTrue()
        assertThat(File(route.localPath).readBytes()).isEqualTo(gpxBytes)

        val track = repository.loadTrack(route.id)!!
        assertThat(track.points).hasSize(3)
        assertThat(repository.loadTrack(route.id)).isSameInstanceAs(track) // cached

        assertThat(repository.routes.first().map { it.id }).containsExactly(route.id)
    }

    @Test
    fun `importing the same file twice is deduplicated by content hash`() = runTest {
        val first = repository.importLocalFile("a.gpx", gpxBytes)
        val second = repository.importLocalFile("b.gpx", gpxBytes)
        assertThat(second.id).isEqualTo(first.id)
        assertThat(database.routeDao().getAll()).hasSize(1)
    }

    @Test
    fun `importLocalFile rejects invalid gpx`() = runTest {
        var failed = false
        try {
            repository.importLocalFile("broken.gpx", "<gpx><trk/></gpx>".toByteArray())
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertThat(failed).isTrue()
        assertThat(database.routeDao().getAll()).isEmpty()
    }

    @Test
    fun `gpxFile regenerates a missing cached file from the loaded track`() = runTest {
        val route = repository.importLocalFile("file-1.gpx", gpxBytes)
        val file = repository.gpxFile(route.id)!!
        assertThat(file.readBytes()).isEqualTo(gpxBytes)
        file.delete()
        val regenerated = repository.gpxFile(route.id)!!
        assertThat(regenerated.exists()).isTrue()
        assertThat(regenerated.readText()).contains("Fake Route")
        assertThat(regenerated.readText()).contains("<trkpt")
    }

    @Test
    fun `setOffline true queues work and false releases tiles, hints and work`() = runTest {
        val route = repository.importLocalFile("file-1.gpx", gpxBytes)

        repository.setOffline(route.id, enabled = true)
        val queued = database.routeDao().get(route.id)!!
        assertThat(queued.offlineRequested).isTrue()
        assertThat(queued.offlineState).isEqualTo(OfflineState.QUEUED.name)
        assertThat(queued.offlineProgress).isEqualTo(0f)
        assertThat(scheduler.enqueued).containsExactly(route.id)

        // Simulate the worker pinning a tile and caching hints, then the user toggling off.
        val key = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 1, 1))
        store.put(key, com.rpbritton.mapapp.core.model.TileData(byteArrayOf(1, 2), com.rpbritton.mapapp.core.model.TileFormat.MVT))
        store.pin(route.id, listOf(key))
        overlayRepository.saveSegments(route.id, listOf(TrailSegment("h", listOf(LatLng(47.0, 9.0), LatLng(47.0, 9.1)))))
        database.routeDao().setHintsCached(route.id, true)

        repository.setOffline(route.id, enabled = false)
        val cleared = database.routeDao().get(route.id)!!
        assertThat(cleared.offlineRequested).isFalse()
        assertThat(cleared.offlineState).isEqualTo(OfflineState.NONE.name)
        assertThat(cleared.offlineBytes).isEqualTo(0)
        assertThat(cleared.offlineTileCount).isEqualTo(0)
        assertThat(cleared.hintsCached).isFalse()
        assertThat(scheduler.cancelled).containsExactly(route.id)
        assertThat(store.stats().totalTiles).isEqualTo(0)
        assertThat(overlayRepository.loadSegments(route.id)).isEmpty()
    }

    @Test
    fun `rename and delete route update metadata and release files and pins`() = runTest {
        val route = repository.importLocalFile("file-1.gpx", gpxBytes)
        assertThat(repository.rename(route.id, "  Renamed ride  ")).isTrue()
        assertThat(database.routeDao().get(route.id)!!.name).isEqualTo("Renamed ride")
        assertThat(repository.rename(route.id, "   ")).isFalse()

        repository.setOffline(route.id, enabled = true)
        val key = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 1, 1))
        store.put(key, com.rpbritton.mapapp.core.model.TileData(byteArrayOf(1, 2), com.rpbritton.mapapp.core.model.TileFormat.MVT))
        store.pin(route.id, listOf(key))
        overlayRepository.saveSegments(route.id, listOf(TrailSegment("h", listOf(LatLng(47.0, 9.0), LatLng(47.0, 9.1)))))

        assertThat(repository.delete(route.id)).isTrue()
        assertThat(database.routeDao().get(route.id)).isNull()
        assertThat(File(route.localPath).exists()).isFalse()
        assertThat(store.stats().totalTiles).isEqualTo(0)
        assertThat(overlayRepository.loadSegments(route.id)).isEmpty()
        assertThat(scheduler.cancelled).contains(route.id)
        assertThat(repository.delete("missing")).isFalse()
    }

    @Test
    fun `clearAllOffline and resetMapCaches release routes and browse cache`() = runTest {
        val route = repository.importLocalFile("file-1.gpx", gpxBytes)
        repository.setOffline(route.id, enabled = true)
        val pinned = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 1, 1))
        val browse = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 2, 2))
        val data = com.rpbritton.mapapp.core.model.TileData(byteArrayOf(1, 2), com.rpbritton.mapapp.core.model.TileFormat.MVT)
        store.put(pinned, data)
        store.put(browse, data)
        store.pin(route.id, listOf(pinned))
        database.routeDao().setOffline(route.id, requested = true, state = OfflineState.READY.name, progress = 1f, bytes = 2, tiles = 1, error = null)

        repository.resetMapCaches()

        val routeRow = database.routeDao().get(route.id)!!
        assertThat(routeRow.offlineRequested).isFalse()
        assertThat(routeRow.offlineState).isEqualTo(OfflineState.NONE.name)
        assertThat(store.stats().totalTiles).isEqualTo(0)
        assertThat(scheduler.cancelled).contains(route.id)
    }

    @Test
    fun `backup restore preserves route name description and creation time`() = runTest {
        val route = repository.importLocalFile(
            fileName = "local-test.gpx",
            bytes = gpxBytes,
            name = "Friendly name",
            description = "Restored description",
            createdAtEpochMs = 123456L,
        )
        assertThat(route.name).isEqualTo("Friendly name")
        assertThat(route.description).isEqualTo("Restored description")
        assertThat(route.createdAtEpochMs).isEqualTo(123456L)
        assertThat(route.localPath).endsWith("${route.id}.gpx")
    }

    @Test
    fun `refreshOfflineCaches keeps routes enabled and requeues them for new sources`() = runTest {
        val route = repository.importLocalFile("file-1.gpx", gpxBytes)
        repository.setOffline(route.id, enabled = true)
        val pinned = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 1, 1))
        val browse = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 2, 2))
        val data = com.rpbritton.mapapp.core.model.TileData(byteArrayOf(1, 2), com.rpbritton.mapapp.core.model.TileFormat.MVT)
        store.put(pinned, data)
        store.put(browse, data)
        store.pin(route.id, listOf(pinned))
        database.routeDao().setOffline(route.id, requested = true, state = OfflineState.READY.name, progress = 1f, bytes = 2, tiles = 1, error = null)

        val requeued = repository.refreshOfflineCaches()

        assertThat(requeued).isEqualTo(1)
        val row = database.routeDao().get(route.id)!!
        assertThat(row.offlineRequested).isTrue()
        assertThat(row.offlineState).isEqualTo(OfflineState.QUEUED.name)
        assertThat(row.offlineBytes).isEqualTo(0)
        assertThat(scheduler.cancelled).contains(route.id)
        assertThat(scheduler.enqueued).contains(route.id)
        assertThat(store.stats().totalTiles).isEqualTo(0)
    }

    @Test
    fun `reconcile frees pins of non-offline routes but keeps ready routes intact`() = runTest {
        val a = repository.importLocalFile("a.gpx", GpxCodecTestSupport.gpx("Route A"))
        val b = repository.importLocalFile("b.gpx", GpxCodecTestSupport.gpx("Route B"))

        val keyA = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 1, 1))
        val keyB = com.rpbritton.mapapp.core.model.TileKey("base", com.rpbritton.mapapp.core.model.TileCoord(14, 2, 2))
        val data = com.rpbritton.mapapp.core.model.TileData(byteArrayOf(1), com.rpbritton.mapapp.core.model.TileFormat.MVT)
        store.put(keyA, data)
        store.put(keyB, data)
        store.pin(a.id, listOf(keyA))
        store.pin(b.id, listOf(keyB))
        database.routeDao().setOffline(b.id, requested = true, state = OfflineState.READY.name, progress = 1f, bytes = 1, tiles = 1, error = null)

        repository.reconcile()

        assertThat(store.get(keyA)).isNull()
        assertThat(store.get(keyB)).isNotNull()
        assertThat(store.isPinned(b.id, keyB)).isTrue()
    }

}

/** Small fixture builder so repository tests don't depend on asset files. */
internal object GpxCodecTestSupport {
    fun gpx(name: String): ByteArray = com.rpbritton.mapapp.core.data.gpx.GpxCodec.write(
        GpxTrack(
            name = name,
            description = "Unit test track",
            points = listOf(
                GpxPoint(47.100, 9.600, 1000.0),
                GpxPoint(47.101, 9.601, 1010.0),
                GpxPoint(47.102, 9.602, 1005.0),
            ),
        ),
    ).toByteArray()
}

