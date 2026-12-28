package com.rpbritton.mapapp.core.data.offline

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.rpbritton.mapapp.core.data.db.RouteDao
import com.rpbritton.mapapp.core.data.overlay.OverlayRepository
import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.settings.SettingsRepository
import com.rpbritton.mapapp.core.data.tiles.MapSourceResolver
import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.OfflineDownloadResult
import com.rpbritton.mapapp.core.model.OfflineState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Schedules/cancels per-route offline corridor work. */
interface OfflineScheduler {
    fun enqueue(routeId: String)

    fun cancel(routeId: String)

    companion object {
        fun workName(routeId: String): String = "offline-$routeId"
        const val TAG_OFFLINE = "offline-corridor"
    }
}

class WorkManagerOfflineScheduler(private val context: Context) : OfflineScheduler {
    override fun enqueue(routeId: String) {
        val request = OneTimeWorkRequestBuilder<OfflineDownloadWorker>()
            .setInputData(workDataOf(OfflineDownloadWorker.KEY_ROUTE_ID to routeId))
            .addTag(OfflineScheduler.TAG_OFFLINE)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(OfflineScheduler.workName(routeId), ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancel(routeId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(OfflineScheduler.workName(routeId))
    }
}

/** Dependencies injected into [OfflineDownloadWorker] by [OfflineWorkerFactory]. */
data class OfflineWorkerDependencies(
    val routeDao: RouteDao,
    val tileStore: TileStore,
    val downloader: OfflineDownloader,
    val overlayRepository: OverlayRepository,
    val settingsRepository: SettingsRepository,
    val profileRepository: ProfileRepository,
    val mapSourceResolver: MapSourceResolver,
)

class OfflineWorkerFactory(private val deps: OfflineWorkerDependencies) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): androidx.work.ListenableWorker? =
        if (workerClassName == OfflineDownloadWorker::class.java.name) {
            OfflineDownloadWorker(
                appContext = appContext,
                params = workerParameters,
                dao = deps.routeDao,
                tileStore = deps.tileStore,
                downloader = deps.downloader,
                overlayRepository = deps.overlayRepository,
                settingsRepository = deps.settingsRepository,
                profileRepository = deps.profileRepository,
                mapSourceResolver = deps.mapSourceResolver,
            )
        } else {
            null
        }
}

/**
 * Caches one route's corridor (vector tiles, terrain rasters, contours, optional overlay tiles and
 * directional hints) into the shared [TileStore], pinning every tile to the route.
 *
 * Progress and state are written to the route row so the UI observes a single source of truth via
 * Room; every write is conditioned on `offlineRequested = 1` so a toggle-off always wins.
 */
class OfflineDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dao: RouteDao,
    private val tileStore: TileStore,
    private val downloader: OfflineDownloader,
    private val overlayRepository: OverlayRepository,
    private val settingsRepository: SettingsRepository,
    private val profileRepository: ProfileRepository,
    private val mapSourceResolver: MapSourceResolver,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val routeId = inputData.getString(KEY_ROUTE_ID) ?: return Result.failure()
        val entity = dao.get(routeId) ?: return Result.failure()
        if (!entity.offlineRequested) {
            cleanup(routeId)
            return Result.success()
        }

        return try {
            val settings = settingsRepository.settings.first()
            val catalog = profileRepository.catalog.value
            // WorkManager can start this worker before DataGraph's settings collector runs.
            // Configure map sources here so a cold-start download never sees empty URLs.
            mapSourceResolver.updateFrom(settings, catalog)
            overlayRepository.updateFrom(settings, catalog)
            val bufferKm = OfflineCachePlanner.bufferKm(settings, catalog)
            val overlayRefs = OfflineCachePlanner.overlaySources(settings, catalog)
                .mapNotNull { ref ->
                    overlayRepository.overlaySourceKey(ref.providerKey, ref.urlHash)?.let { key -> key to ref.zoomRange }
                }
            val spec = CorridorCalculator.spec(
                routeBounds = GeoBounds(entity.south, entity.west, entity.north, entity.east),
                bufferKm = bufferKm,
                extraOverlaySources = overlayRefs.map { it.first },
                overlayZoomRanges = overlayRefs.toMap(),
                coreZoomRanges = OfflineCachePlanner.coreZoomRanges(catalog),
            )

            dao.updateProgressIfRequested(routeId, OfflineState.DOWNLOADING.name, 0f, 0, 0)

            var lastDbWrite = 0L
            val result = downloader.download(
                routeId = routeId,
                spec = spec,
                onProgress = { progress ->
                    val now = System.currentTimeMillis()
                    val done = progress.completedTiles >= progress.totalTiles
                    if (done || now - lastDbWrite >= 120) {
                        lastDbWrite = now
                        dao.updateProgressIfRequested(
                            routeId,
                            OfflineState.DOWNLOADING.name,
                            progress.fraction,
                            progress.bytesDownloaded,
                            progress.completedTiles,
                        )
                    }
                },
                isStillWanted = { dao.isOfflineRequested(routeId) == true },
            )

            when (result) {
                is OfflineDownloadResult.Completed -> {
                    val pinnedTiles = tileStore.routeTileCount(routeId)
                    val pinnedBytes = tileStore.routeBytes(routeId)
                    val rows = dao.finishOfflineIfRequested(
                        routeId,
                        OfflineState.READY.name,
                        progress = 1f,
                        bytes = pinnedBytes,
                        tiles = pinnedTiles,
                        error = null,
                    )
                    if (rows == 0) {
                        // User toggled offline off while the last tile was downloading.
                        cleanup(routeId)
                    }
                    Result.success()
                }
                is OfflineDownloadResult.AuthRequired -> fail(routeId, "Layer sign-in required — reconnect in Layer settings")
                is OfflineDownloadResult.Failed -> {
                    if (result.message == CANCELLED_MESSAGE) {
                        cleanup(routeId)
                        Result.success()
                    } else {
                        fail(routeId, result.message)
                    }
                }
            }
        } catch (e: CancellationException) {
            cleanup(routeId)
            throw e
        } catch (e: Throwable) {
            fail(routeId, e.message ?: "Offline download failed")
        }
    }

    private suspend fun fail(routeId: String, message: String): Result {
        cleanup(routeId)
        val rows = dao.finishOfflineIfRequested(
            routeId,
            OfflineState.FAILED.name,
            progress = null,
            bytes = 0,
            tiles = 0,
            error = message,
        )
        return if (rows == 0) Result.success() else Result.failure(workDataOf(KEY_ERROR to message))
    }

    /** Drops pins, orphaned tiles and cached segments for a route; safe to call repeatedly. */
    private suspend fun cleanup(routeId: String) = withContext(NonCancellable) {
        tileStore.releaseRoute(routeId)
        overlayRepository.deleteSegments(routeId)
        dao.setHintsCached(routeId, false)
    }

    companion object {
        const val KEY_ROUTE_ID = "route_id"
        const val KEY_ERROR = "error"
        private const val CANCELLED_MESSAGE = "Cancelled"
    }
}
