package com.rpbritton.mapapp.core.data.offline

import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.data.tiles.TileUpstream
import com.rpbritton.mapapp.core.model.OfflineDownloadResult
import com.rpbritton.mapapp.core.model.OfflineProgress
import com.rpbritton.mapapp.core.model.OfflineSpec
import com.rpbritton.mapapp.core.model.TileFetch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Downloads every tile in an [OfflineSpec] into the shared [TileStore] and pins it to a route.
 *
 * Design:
 *  - Tiles already in the cache are reused and pinned (shared between routes for free).
 *  - Up to [parallelism] tiles are fetched concurrently so network latency overlaps; SQLite
 *    writes stay serialized by the store.
 *  - Tiles are pinned as they are stored so another concurrent route download benefits immediately.
 *  - On failure or cancellation every pin for the route is released; orphaned tiles are deleted,
 *    tiles still referenced by other routes remain.
 */
class OfflineDownloader(
    private val tileStore: TileStore,
    private val upstream: TileUpstream,
    private val parallelism: Int = DEFAULT_PARALLELISM,
) {
    /**
     * @param onProgress invoked after every tile (callers throttle DB writes).
     * @param isStillWanted polled per tile so a user toggling offline off stops the job promptly.
     */
    suspend fun download(
        routeId: String,
        spec: OfflineSpec,
        onProgress: suspend (OfflineProgress) -> Unit = {},
        isStillWanted: suspend () -> Boolean = { true },
    ): OfflineDownloadResult {
        val keys = CorridorCalculator.keys(spec)
        val total = keys.size
        val progressLock = Mutex()
        var completed = 0
        var downloaded = 0
        var skipped = 0
        var bytes = 0L
        val nextIndex = AtomicInteger(0)
        val failure = AtomicReference<OfflineDownloadResult?>(null)
        val workers = parallelism.coerceAtLeast(1).coerceAtMost(total.coerceAtLeast(1))

        suspend fun rollback() {
            withContext(NonCancellable) { tileStore.releaseRoute(routeId) }
        }

        suspend fun report() {
            onProgress(OfflineProgress(routeId, completed, total, bytes))
        }

        suspend fun handle(key: com.rpbritton.mapapp.core.model.TileKey): Boolean {
            currentCoroutineContext().ensureActive()
            if (failure.get() != null) return false
            if (!isStillWanted()) {
                failure.compareAndSet(null, OfflineDownloadResult.Failed("Cancelled"))
                return false
            }
            val cached = tileStore.get(key)
            if (cached != null) {
                tileStore.pin(routeId, listOf(key))
                progressLock.withLock {
                    skipped++
                    completed++
                    report()
                }
                return true
            }
            when (val fetched = upstream.fetch(key.source, key.coord)) {
                is TileFetch.Data -> {
                    if (failure.get() != null) return false
                    tileStore.put(key, fetched.tile)
                    tileStore.pin(routeId, listOf(key))
                    progressLock.withLock {
                        downloaded++
                        completed++
                        bytes += fetched.tile.bytes.size
                        report()
                    }
                }
                TileFetch.NotFound -> {
                    // Missing upstream tiles are normal at map edges/zoom limits.
                    progressLock.withLock {
                        skipped++
                        completed++
                        report()
                    }
                }
                is TileFetch.AuthRequired -> {
                    failure.compareAndSet(null, OfflineDownloadResult.AuthRequired(key.source, fetched.detail))
                    return false
                }
                is TileFetch.Failure -> {
                    failure.compareAndSet(null, OfflineDownloadResult.Failed(fetched.message))
                    return false
                }
            }
            return failure.get() == null
        }

        try {
            progressLock.withLock { report() }
            coroutineScope {
                repeat(workers) {
                    launch(Dispatchers.IO) {
                        while (true) {
                            if (failure.get() != null) break
                            val index = nextIndex.getAndIncrement()
                            if (index >= keys.size) break
                            if (!handle(keys[index])) break
                        }
                    }
                }
            }
            failure.get()?.let { result ->
                rollback()
                return result
            }
            return OfflineDownloadResult.Completed(
                downloaded = downloaded,
                skipped = skipped,
                bytes = bytes,
                totalTiles = total,
            )
        } catch (e: CancellationException) {
            rollback()
            throw e
        } catch (e: Throwable) {
            rollback()
            return OfflineDownloadResult.Failed(e.message ?: "Download failed", cause = e)
        }
    }

    companion object {
        const val DEFAULT_PARALLELISM = 4
    }
}
