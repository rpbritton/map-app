package com.rpbritton.mapapp.core.data.tiles

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileData
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.TileKey
import com.rpbritton.mapapp.core.model.TileStoreStats
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TileStoreTest {
    private lateinit var store: SqliteTileStore
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("tiles-test.db")
        store = SqliteTileStore(context, "tiles-test.db")
    }

    @After
    fun tearDown() {
        store.close()
        context.deleteDatabase("tiles-test.db")
    }

    private fun key(x: Int, source: String = "base", z: Int = 14, y: Int = 100) = TileKey(source, TileCoord(z, x, y))

    private fun tile(bytes: Int = 100, gzip: Boolean = true) =
        TileData(ByteArray(bytes) { it.toByte() }, if (gzip) TileFormat.MVT else TileFormat.PNG, gzip)

    @Test
    fun `put and get preserve bytes format and gzip flag`() {
        val k = key(1)
        assertThat(store.get(k)).isNull()
        val t = tile(64, gzip = true)
        store.put(k, t)
        val got = store.get(k)!!
        assertThat(got.bytes).isEqualTo(t.bytes)
        assertThat(got.format).isEqualTo(TileFormat.MVT)
        assertThat(got.gzip).isTrue()

        val png = TileKey("dem", TileCoord(12, 5, 6))
        store.put(png, TileData(byteArrayOf(1, 2, 3), TileFormat.PNG, gzip = false))
        assertThat(store.get(png)!!.format).isEqualTo(TileFormat.PNG)
        assertThat(store.get(png)!!.gzip).isFalse()
    }

    @Test
    fun `shared tiles are ref-counted and only deleted after the last route releases`() {
        val shared = key(1)
        val onlyA = key(2)
        val onlyB = key(3, source = "dem")
        store.put(shared, tile(1000))
        store.put(onlyA, tile(200))
        store.put(onlyB, tile(300))
        store.pin("route-a", listOf(shared, onlyA))
        store.pin("route-b", listOf(shared, onlyB))
        // Pinning twice is idempotent.
        store.pin("route-a", listOf(shared, onlyA))

        assertThat(store.routeTileCount("route-a")).isEqualTo(2)
        assertThat(store.routeBytes("route-a")).isEqualTo(1200)
        assertThat(store.routeTileCount("route-b")).isEqualTo(2)
        assertThat(store.isPinned("route-a", shared)).isTrue()
        assertThat(store.isPinned("route-a", onlyB)).isFalse()

        val stats = store.stats()
        assertThat(stats.totalTiles).isEqualTo(3)
        assertThat(stats.pinnedTiles).isEqualTo(3)
        assertThat(stats.pinnedBytes).isEqualTo(1500)

        val releaseA = store.releaseRoute("route-a")
        assertThat(releaseA.refsRemoved).isEqualTo(2)
        assertThat(releaseA.tilesDeleted).isEqualTo(1)
        assertThat(releaseA.bytesFreed).isEqualTo(200)
        assertThat(store.get(onlyA)).isNull()
        assertThat(store.get(shared)).isNotNull() // still pinned by route-b
        assertThat(store.get(onlyB)).isNotNull()
        assertThat(store.routeTileCount("route-b")).isEqualTo(2)

        val releaseB = store.releaseRoute("route-b")
        assertThat(releaseB.tilesDeleted).isEqualTo(2)
        assertThat(releaseB.bytesFreed).isEqualTo(1300)
        assertThat(store.stats()).isEqualTo(TileStoreStats(0, 0, 0, 0))

        // Releasing an unknown route is a no-op.
        assertThat(store.releaseRoute("ghost")).isEqualTo(ReleaseResult(0, 0, 0))
    }

    @Test
    fun `already cached tiles can be pinned without being stored again`() {
        val k = key(5)
        store.put(k, tile(50)) // unpinned browse cache
        store.pin("route", listOf(k))
        assertThat(store.isPinned("route", k)).isTrue()
        assertThat(store.stats().pinnedTiles).isEqualTo(1)
        store.releaseRoute("route")
        assertThat(store.get(k)).isNull()
    }

    @Test
    fun `evictUnpinned removes oldest unpinned tiles first and never touches pinned`() {
        val pinned = key(1)
        val oldest = key(2)
        val middle = key(3)
        val newest = key(4)
        store.put(pinned, tile(100))
        store.put(oldest, tile(100))
        store.put(middle, tile(100))
        store.put(newest, tile(100))
        store.pin("route", listOf(pinned))

        // Put order gives last_used: pinned < oldest < middle < newest. 300 unpinned bytes -> 100 over.
        val deleted = store.evictUnpinned(maxBytes = 200)
        assertThat(deleted).isEqualTo(1)
        assertThat(store.get(pinned)).isNotNull()
        assertThat(store.get(oldest)).isNull() // oldest unpinned evicted first
        assertThat(store.get(middle)).isNotNull()
        assertThat(store.get(newest)).isNotNull()

        // Already under the limit: nothing to do.
        assertThat(store.evictUnpinned(maxBytes = 10_000)).isEqualTo(0)
        // Tightening further evicts the next-oldest, never the pinned tile.
        assertThat(store.evictUnpinned(maxBytes = 100)).isEqualTo(1)
        assertThat(store.get(middle)).isNull()
        assertThat(store.get(pinned)).isNotNull()
        // Zero limit clears only unpinned.
        assertThat(store.evictUnpinned(maxBytes = 0)).isEqualTo(1)
        assertThat(store.stats().totalTiles).isEqualTo(1)
        assertThat(store.stats().pinnedTiles).isEqualTo(1)
    }

    @Test
    fun `clearUnpinned keeps pinned tiles and their stats`() {
        val pinned = key(1)
        val ephemeral = key(2)
        store.put(pinned, tile(400))
        store.put(ephemeral, tile(400))
        store.pin("route", listOf(pinned))

        assertThat(store.clearUnpinned()).isEqualTo(1)
        assertThat(store.get(pinned)).isNotNull()
        assertThat(store.get(ephemeral)).isNull()
        val stats = store.stats()
        assertThat(stats.totalTiles).isEqualTo(1)
        assertThat(stats.unpinnedTiles).isEqualTo(0)
        assertThat(stats.pinnedBytes).isEqualTo(400)
    }

     @Test
     fun `compact reclaims sqlite space after bulk deletes and keeps remaining tiles`() {
        val dbFile = context.getDatabasePath("tiles-test.db")
        fun dirSize(): Long = listOf(
            dbFile,
            File("${dbFile.path}-wal"),
            File("${dbFile.path}-shm"),
        ).sumOf { if (it.exists()) it.length() else 0L }

        val keep = key(900)
        store.put(keep, tile(64))
        store.pin("route", listOf(keep))
        for (i in 0 until 64) {
            store.put(key(i), TileData(ByteArray(64 * 1024), TileFormat.PNG, gzip = false))
        }
        assertThat(store.clearUnpinned()).isEqualTo(64)
        val beforeCompact = dirSize()
        store.compact()
        val afterCompact = dirSize()

        assertThat(afterCompact).isLessThan(beforeCompact)
        assertThat(store.get(keep)).isNotNull()
    }

    @Test
    fun `put replaces existing tile contents`() {
        val k = key(9)
        store.put(k, tile(10))
        store.put(k, tile(20))
        val got = store.get(k)!!
        assertThat(got.bytes).hasLength(20)
        assertThat(store.stats().totalTiles).isEqualTo(1)
    }
}
