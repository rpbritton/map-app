package com.rpbritton.mapapp.core.data.offline

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.data.tiles.InMemoryTileStore
import com.rpbritton.mapapp.core.data.tiles.TileUpstream
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.OfflineDownloadResult
import com.rpbritton.mapapp.core.model.OfflineProgress
import com.rpbritton.mapapp.core.model.OfflineSourceRange
import com.rpbritton.mapapp.core.model.OfflineSpec
import com.rpbritton.mapapp.core.model.SlippyTiles
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.TileKey
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Test

class OfflineDownloaderTest {
    private val tile = SlippyTiles.tileBounds(TileCoord(14, 8625, 10625))
    private val routeBounds = GeoBounds(
        south = tile.south,
        west = tile.west,
        north = tile.north,
        east = SlippyTiles.tileBounds(TileCoord(14, 8626, 10625)).east,
    )
    private val spec = OfflineSpec(
        bounds = routeBounds,
        bufferKm = 1.0,
        ranges = listOf(OfflineSourceRange("base", 13, 14), OfflineSourceRange("dem", 14, 14)),
    )
    private val keys = CorridorCalculator.keys(spec)

    private fun data(key: TileKey, size: Int = 100) =
        TileFetch.Data(TileData(ByteArray(size) { key.x.toByte() }, TileFormat.MVT, gzip = true))

    @Test
    fun `spec covers both sources and adjacent tiles`() {
        val baseExpected = SlippyTiles.tileCount(routeBounds, 13) + SlippyTiles.tileCount(routeBounds, 14)
        assertThat(keys.count { it.source == "base" }).isEqualTo(baseExpected)
        assertThat(keys.count { it.source == "dem" }).isEqualTo(SlippyTiles.tileCount(routeBounds, 14))
        assertThat(keys).hasSize(keys.toSet().size)
    }

    @Test
    fun `downloads all missing tiles, pins them and reports progress`() = runTest {
        val store = InMemoryTileStore()
        val calls = CopyOnWriteArrayList<TileKey>()
        val upstream = TileUpstream { source, coord ->
            val k = TileKey(source, coord)
            calls += k
            data(k, size = 10)
        }
        val progress = ArrayList<OfflineProgress>()
        val result = OfflineDownloader(store, upstream).download("route-1", spec, onProgress = { progress += it })

        assertThat(result).isInstanceOf(OfflineDownloadResult.Completed::class.java)
        val completed = result as OfflineDownloadResult.Completed
        assertThat(completed.downloaded).isEqualTo(keys.size)
        assertThat(completed.skipped).isEqualTo(0)
        assertThat(completed.totalTiles).isEqualTo(keys.size)
        assertThat(completed.bytes).isEqualTo(keys.size * 10L)
        assertThat(calls).containsExactlyElementsIn(keys)
        assertThat(store.routeTileCount("route-1")).isEqualTo(keys.size)
        assertThat(store.routeBytes("route-1")).isEqualTo(keys.size * 10L)
        for (k in keys) assertThat(store.isPinned("route-1", k)).isTrue()

        // Progress starts at zero, is monotonic and ends at total.
        assertThat(progress.first().completedTiles).isEqualTo(0)
        assertThat(progress.first().totalTiles).isEqualTo(keys.size)
        assertThat(progress.last().completedTiles).isEqualTo(keys.size)
        assertThat(progress.last().fraction).isEqualTo(1f)
        val completedCounts = progress.map { it.completedTiles }
        assertThat(completedCounts).isEqualTo(completedCounts.sorted())
    }

    @Test
    fun `tiles already in the cache are reused and pinned without upstream traffic`() = runTest {
        val store = InMemoryTileStore()
        val cached = keys.first()
        store.put(cached, TileData(ByteArray(50), TileFormat.MVT, gzip = true))
        val calls = CopyOnWriteArrayList<TileKey>()
        val upstream = TileUpstream { source, coord ->
            val k = TileKey(source, coord)
            calls += k
            data(k, size = 10)
        }
        val result = OfflineDownloader(store, upstream).download("route-1", spec) as OfflineDownloadResult.Completed
        assertThat(result.skipped).isEqualTo(1)
        assertThat(result.downloaded).isEqualTo(keys.size - 1)
        assertThat(calls).doesNotContain(cached)
        assertThat(calls).hasSize(keys.size - 1)
        assertThat(store.isPinned("route-1", cached)).isTrue()
        assertThat(store.routeBytes("route-1")).isEqualTo(50L + (keys.size - 1) * 10L)
    }

    @Test
    fun `tiles shared with another route survive when one route releases`() = runTest {
        val store = InMemoryTileStore()
        val upstream = TileUpstream { source, coord -> data(TileKey(source, coord), size = 10) }
        val downloader = OfflineDownloader(store, upstream)
        downloader.download("route-a", spec)
        // Second route finds everything cached and pins the same keys.
        val second = downloader.download("route-b", spec) as OfflineDownloadResult.Completed
        assertThat(second.downloaded).isEqualTo(0)
        assertThat(second.skipped).isEqualTo(keys.size)
        assertThat(store.stats().totalTiles).isEqualTo(keys.size)
        assertThat(store.stats().pinnedTiles).isEqualTo(keys.size)

        store.releaseRoute("route-a")
        assertThat(store.stats().totalTiles).isEqualTo(keys.size) // still pinned by route-b
        assertThat(store.stats().pinnedTiles).isEqualTo(keys.size)

        store.releaseRoute("route-b")
        assertThat(store.stats().totalTiles).isEqualTo(0)
    }

    @Test
    fun `overlapping routes reuse cached tiles from an earlier route`() = runTest {
        val store = InMemoryTileStore()
        val calls = CopyOnWriteArrayList<TileKey>()
        val upstream = TileUpstream { source, coord ->
            val k = TileKey(source, coord)
            calls += k
            data(k, size = 10)
        }
        val downloader = OfflineDownloader(store, upstream)
        val first = downloader.download("route-a", spec) as OfflineDownloadResult.Completed
        assertThat(first.downloaded).isEqualTo(keys.size)

        val narrowerSpec = OfflineSpec(bounds = routeBounds, bufferKm = 0.0, ranges = spec.ranges)
        val narrowerKeys = CorridorCalculator.keys(narrowerSpec)
        assertThat(narrowerKeys).isNotEmpty()
        assertThat(narrowerKeys.all { it in keys }).isTrue()
        calls.clear()

        val second = downloader.download("route-b", narrowerSpec) as OfflineDownloadResult.Completed
        assertThat(second.downloaded).isEqualTo(0)
        assertThat(second.skipped).isEqualTo(narrowerKeys.size)
        assertThat(calls).isEmpty()
        assertThat(store.stats().totalTiles).isEqualTo(keys.size)
        assertThat(store.routeTileCount("route-b")).isEqualTo(narrowerKeys.size)
    }

    @Test
    fun `upstream failure rolls back pins and newly downloaded tiles`() = runTest {
        val store = InMemoryTileStore()
        val served = AtomicInteger(0)
        val upstream = TileUpstream { source, coord ->
            val k = TileKey(source, coord)
            if (served.incrementAndGet() == 3) TileFetch.Failure("network down") else data(k, size = 10)
        }
        val result = OfflineDownloader(store, upstream).download("route-1", spec)
        assertThat(result).isInstanceOf(OfflineDownloadResult.Failed::class.java)
        assertThat((result as OfflineDownloadResult.Failed).message).contains("network down")
        assertThat(store.routeTileCount("route-1")).isEqualTo(0)
        assertThat(store.stats().totalTiles).isEqualTo(0)
    }

    @Test
    fun `failure keeps tiles still referenced by another route`() = runTest {
        val store = InMemoryTileStore()
        val shared = keys.first()
        store.put(shared, TileData(ByteArray(10), TileFormat.MVT, true))
        store.pin("other-route", listOf(shared))
        val served = AtomicInteger(0)
        val upstream = TileUpstream { source, coord ->
            if (served.incrementAndGet() == 2) TileFetch.Failure("boom") else data(TileKey(source, coord), size = 10)
        }
        val result = OfflineDownloader(store, upstream).download("route-1", spec)
        assertThat(result).isInstanceOf(OfflineDownloadResult.Failed::class.java)
        assertThat(store.routeTileCount("route-1")).isEqualTo(0)
        assertThat(store.isPinned("other-route", shared)).isTrue()
        assertThat(store.get(shared)).isNotNull()
        assertThat(store.stats().totalTiles).isEqualTo(1)
    }

    @Test
    fun `auth required aborts with source information and rolls back`() = runTest {
        val store = InMemoryTileStore()
        val served = AtomicInteger(0)
        val upstream = TileUpstream { _, _ ->
            if (served.incrementAndGet() == 2) TileFetch.AuthRequired("sign in") else TileFetch.Data(TileData(ByteArray(5), TileFormat.PNG, false))
        }
        val result = OfflineDownloader(store, upstream).download("route-1", spec)
        assertThat(result).isInstanceOf(OfflineDownloadResult.AuthRequired::class.java)
        assertThat(store.routeTileCount("route-1")).isEqualTo(0)
        assertThat(store.stats().totalTiles).isEqualTo(0)
    }

    @Test
    fun `stopping when no longer wanted releases everything`() = runTest {
        val store = InMemoryTileStore()
        val count = AtomicInteger(0)
        val upstream = TileUpstream { source, coord -> data(TileKey(source, coord), size = 10) }
        val result = OfflineDownloader(store, upstream).download(
            routeId = "route-1",
            spec = spec,
            isStillWanted = { count.getAndIncrement() == 0 },
        )
        assertThat(result).isInstanceOf(OfflineDownloadResult.Failed::class.java)
        assertThat((result as OfflineDownloadResult.Failed).message).isEqualTo("Cancelled")
        assertThat(store.routeTileCount("route-1")).isEqualTo(0)
        assertThat(store.stats().totalTiles).isEqualTo(0)
    }

    @Test
    fun `cancellation mid-download rolls back pins and tiles`() = runBlocking {
        val store = InMemoryTileStore()
        val firstStored = CompletableDeferred<Unit>()
        var served = 0
        val upstream = TileUpstream { source, coord ->
            val k = TileKey(source, coord)
            served++
            if (served == 1) {
                firstStored.complete(Unit)
                data(k, size = 10)
            } else {
                CompletableDeferred<TileFetch>().await()
            }
        }
        val job = launch {
            OfflineDownloader(store, upstream, parallelism = 1).download("route-1", spec)
        }
        firstStored.await()
        // Give the downloader a moment to pin the first tile and enter the second fetch.
        while (served < 2) kotlinx.coroutines.yield()
        assertThat(store.routeTileCount("route-1")).isAtLeast(1)
        job.cancel()
        job.join()
        assertThat(store.routeTileCount("route-1")).isEqualTo(0)
        assertThat(store.stats().totalTiles).isEqualTo(0)
    }
}
