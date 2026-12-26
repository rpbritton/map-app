package com.rpbritton.mapapp.core.data.offline

import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.data.tiles.TileUpstream
import com.rpbritton.mapapp.core.model.OfflineDownloadResult
import com.rpbritton.mapapp.core.model.OfflineProgress
import com.rpbritton.mapapp.core.model.OfflineSpec
import com.rpbritton.mapapp.core.model.TileFetch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Downloads every tile in an [OfflineSpec] into the shared [TileStore] and pins it to a route.
 *
 * Design:
 *  - Tiles already in the cache are reused and pinned (shared between routes for free).
 *  - Tiles are pinned as they are stored so another concurrent route download benefits immediately.
 *  - On failure or cancellation every pin for the route is released; orphaned tiles are deleted,
 *    tiles still referenced by other routes remain.
 */
class OfflineDownloader(
    private val tileStore: TileStore,
    private val upstream: TileUpstream,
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
        var completed = 0
        var downloaded = 0
        var skipped = 0
        var bytes = 0L

        suspend fun rollback() {
            withContext(NonCancellable) { tileStore.releaseRoute(routeId) }
        }

        try {
            onProgress(OfflineProgress(routeId, 0, total, 0))
            for (key in keys) {
                currentCoroutineContext().ensureActive()
                if (!isStillWanted()) {
                    rollback()
                    return OfflineDownloadResult.Failed("Cancelled")
                }
                if (tileStore.get(key) != null) {
                    tileStore.pin(routeId, listOf(key))
                    skipped++
                } else {
                    when (val fetched = upstream.fetch(key.source, key.coord)) {
                        is TileFetch.Data -> {
                            tileStore.put(key, fetched.tile)
                            tileStore.pin(routeId, listOf(key))
                            downloaded++
                            bytes += fetched.tile.bytes.size
                        }
                        TileFetch.NotFound -> {
                            // Missing upstream tiles are normal at map edges/zoom limits.
                            skipped++
                        }
                        is TileFetch.AuthRequired -> {
                            rollback()
                            return OfflineDownloadResult.AuthRequired(key.source, fetched.detail)
                        }
                        is TileFetch.Failure -> {
                            rollback()
                            return OfflineDownloadResult.Failed(fetched.message)
                        }
                    }
                }
                completed++
                onProgress(OfflineProgress(routeId, completed, total, bytes))
            }
            val result = OfflineDownloadResult.Completed(
                downloaded = downloaded,
                skipped = skipped,
                bytes = bytes,
                totalTiles = total,
            )
            return result
        } catch (e: CancellationException) {
            rollback()
            throw e
        } catch (e: Throwable) {
            rollback()
            return OfflineDownloadResult.Failed(e.message ?: "Download failed", cause = e)
        }
    }
}
