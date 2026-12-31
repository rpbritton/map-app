package com.rpbritton.mapapp.core.data.route

import android.util.LruCache
import com.rpbritton.mapapp.core.data.db.RouteDao
import com.rpbritton.mapapp.core.data.db.RouteMapper
import com.rpbritton.mapapp.core.data.db.RouteMapper.toDomain
import com.rpbritton.mapapp.core.data.gpx.GpxCodec
import com.rpbritton.mapapp.core.data.offline.OfflineScheduler
import com.rpbritton.mapapp.core.data.overlay.OverlayRepository
import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.OfflineState
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.RouteSourceKind
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Single entry point for route files and their offline state.
 *
 * Route bytes are cached as plain `.gpx` files under `filesDir/gpx` (so "Share GPX" can hand the
 * real file to another app); metadata lives in Room; offline pins live in [TileStore].
 */
class RouteRepository(
    private val dao: RouteDao,
    private val gpxDir: File,
    private val tileStore: TileStore,
    private val overlayRepository: OverlayRepository,
    private val scheduler: OfflineScheduler,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val trackCache = LruCache<String, GpxTrack>(MAX_CACHED_TRACKS)

    val routes: Flow<List<Route>> = dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    /**
     * Imports a GPX file received through "Open with", Share or the system file picker. Identical
     * bytes deduplicate to one route so reopening the same file keeps its offline state and id.
     */
    suspend fun importLocalFile(
        fileName: String,
        bytes: ByteArray,
        name: String? = null,
        description: String? = null,
        createdAtEpochMs: Long? = null,
    ): Route {
        val id = "local-${sha256(bytes).take(16)}"
        return importBytes(
            id = id,
            fileName = fileName,
            bytes = bytes,
            kind = RouteSourceKind.LOCAL_FILE,
            name = name,
            description = description,
            createdAtEpochMs = createdAtEpochMs,
        )
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private suspend fun importBytes(
        id: String,
        fileName: String,
        bytes: ByteArray,
        kind: RouteSourceKind,
        name: String? = null,
        description: String? = null,
        createdAtEpochMs: Long? = null,
    ): Route = withContext(io) {
        dao.get(id)?.let { return@withContext it.toDomain() }
        val fallbackName = fileName.substringBeforeLast('.').ifBlank { "Route" }
        val parsed = GpxCodec.parse(bytes, fallbackName)
        gpxDir.mkdirs()
        val target = File(gpxDir, "$id.gpx")
        target.writeBytes(bytes)
        val entity = RouteMapper.entity(
            id = id,
            name = name?.trim()?.takeIf { it.isNotEmpty() } ?: parsed.track.name ?: fallbackName,
            description = description ?: parsed.track.description,
            source = kind,
            localPath = target.path,
            bounds = parsed.bounds,
            stats = parsed.stats,
            profile = parsed.elevationProfile,
            createdAtEpochMs = createdAtEpochMs ?: System.currentTimeMillis(),
        )
        dao.upsert(entity)
        trackCache.put(id, parsed.track)
        entity.toDomain()
    }

    /** Parsed track points for map rendering, parsed once and cached in memory. */
    suspend fun loadTrack(routeId: String): GpxTrack? = withContext(io) {
        trackCache.get(routeId)?.let { return@withContext it }
        val entity = dao.get(routeId) ?: return@withContext null
        val file = File(entity.localPath)
        if (!file.exists()) return@withContext null
        val parsed = runCatching { GpxCodec.parse(file.readBytes(), entity.name) }.getOrNull() ?: return@withContext null
        trackCache.put(routeId, parsed.track)
        parsed.track
    }

    /** File handed to other apps via ACTION_SEND. */
    suspend fun gpxFile(routeId: String): File? = withContext(io) {
        val entity = dao.get(routeId) ?: return@withContext null
        File(entity.localPath).takeIf { it.exists() } ?: run {
            val track = loadTrack(routeId) ?: return@withContext null
            File(entity.localPath).apply {
                parentFile?.mkdirs()
                writeBytes(GpxCodec.normalizeForShare(track))
            }
        }
    }

    /**
     * Turns offline caching on/off for a route.
     *
     * Enabling queues a WorkManager job and marks the route QUEUED. Disabling stops the job and
     * immediately releases the route's tile pins (orphaned tiles are deleted, shared tiles remain)
     * and cached hints; the worker's own cancellation cleanup is idempotent with this.
     */
    suspend fun setOffline(routeId: String, enabled: Boolean) = withContext(io) {
        val entity = dao.get(routeId) ?: return@withContext
        if (enabled) {
            dao.setOffline(
                id = routeId,
                requested = true,
                state = OfflineState.QUEUED.name,
                progress = 0f,
                bytes = 0,
                tiles = 0,
                error = null,
            )
            scheduler.enqueue(routeId)
        } else {
            dao.setOffline(
                id = routeId,
                requested = false,
                state = OfflineState.NONE.name,
                progress = null,
                bytes = 0,
                tiles = 0,
                error = null,
            )
            scheduler.cancel(routeId)
            val released = tileStore.releaseRoute(routeId)
            overlayRepository.deleteSegments(routeId)
            dao.setHintsCached(routeId, false)
            if (released.tilesDeleted > 0) tileStore.compact()
        }
    }

    /** Renames a route in the library and refreshes its cached metadata. */
    suspend fun rename(routeId: String, name: String): Boolean = withContext(io) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext false
        dao.rename(routeId, trimmed) > 0
    }

    /** Deletes a route and releases its GPX file, offline pins and cached offline data. */
    suspend fun delete(routeId: String): Boolean = withContext(io) {
        val entity = dao.get(routeId) ?: return@withContext false
        scheduler.cancel(routeId)
        val released = tileStore.releaseRoute(routeId)
        overlayRepository.deleteSegments(routeId)
        trackCache.remove(routeId)
        File(entity.localPath).delete()
        val deleted = dao.delete(routeId) > 0
        if (released.tilesDeleted > 0) tileStore.compact()
        deleted
    }

    /** Cancels and clears offline caching for every route; returns how many were cleared. */
    suspend fun clearAllOffline(): Int = withContext(io) {
        var cleared = 0
        for (entity in dao.getAll()) {
            val state = OfflineState.entries.firstOrNull { it.name == entity.offlineState } ?: OfflineState.NONE
            if (!entity.offlineRequested && state == OfflineState.NONE) continue
            scheduler.cancel(entity.id)
            tileStore.releaseRoute(entity.id)
            overlayRepository.deleteSegments(entity.id)
            dao.setOffline(
                id = entity.id,
                requested = false,
                state = OfflineState.NONE.name,
                progress = null,
                bytes = 0,
                tiles = 0,
                error = null,
            )
            if (entity.hintsCached) dao.setHintsCached(entity.id, false)
            cleared++
        }
        if (cleared > 0) tileStore.compact()
        cleared
    }

    /** Drops all offline caches and unpinned browse tiles (used when map data sources change). */
    suspend fun resetMapCaches() = withContext(io) {
        clearAllOffline()
        tileStore.clearUnpinned()
        tileStore.compact()
    }

    /**
     * Rebuilds offline corridors after the map source URLs change. Routes stay offline-enabled:
     * their old pins are released and each is queued again for the new sources instead of being
     * silently turned off. Unpinned browse tiles are dropped because they belong to old sources.
     */
    suspend fun refreshOfflineCaches(): Int = withContext(io) {
        var requeued = 0
        for (entity in dao.getAll()) {
            val state = OfflineState.entries.firstOrNull { it.name == entity.offlineState } ?: OfflineState.NONE
            val wasOffline = entity.offlineRequested || state == OfflineState.READY ||
                state == OfflineState.QUEUED || state == OfflineState.DOWNLOADING
            if (!wasOffline) {
                if (state != OfflineState.NONE) {
                    tileStore.releaseRoute(entity.id)
                    overlayRepository.deleteSegments(entity.id)
                    if (entity.hintsCached) dao.setHintsCached(entity.id, false)
                }
                continue
            }
            scheduler.cancel(entity.id)
            tileStore.releaseRoute(entity.id)
            overlayRepository.deleteSegments(entity.id)
            dao.setOffline(
                id = entity.id,
                requested = true,
                state = OfflineState.QUEUED.name,
                progress = 0f,
                bytes = 0,
                tiles = 0,
                error = null,
            )
            if (entity.hintsCached) dao.setHintsCached(entity.id, false)
            scheduler.enqueue(entity.id)
            requeued++
        }
        tileStore.clearUnpinned()
        requeued
    }

    /**
     * Cleans up pins left behind by routes that are not offline (crash/process death recovery).
     * Call once at startup.
     */
    suspend fun reconcile() = withContext(io) {
        for (entity in dao.getAll()) {
            val state = OfflineState.entries.firstOrNull { it.name == entity.offlineState } ?: OfflineState.NONE
            if (state == OfflineState.NONE || state == OfflineState.FAILED) {
                tileStore.releaseRoute(entity.id)
                overlayRepository.deleteSegments(entity.id)
                if (entity.hintsCached) dao.setHintsCached(entity.id, false)
            }
        }
    }

    private companion object {
        const val MAX_CACHED_TRACKS = 12
    }
}
