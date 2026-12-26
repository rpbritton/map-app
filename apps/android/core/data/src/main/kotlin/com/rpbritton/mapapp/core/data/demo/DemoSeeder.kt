package com.rpbritton.mapapp.core.data.demo

import android.content.Context
import com.rpbritton.mapapp.core.data.db.RouteDao
import com.rpbritton.mapapp.core.data.db.RouteMapper
import com.rpbritton.mapapp.core.data.gpx.GpxCodec
import com.rpbritton.mapapp.core.model.RouteSourceKind
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Seeds the library with the bundled Blackstrap Hill (Falmouth, Maine) and Highland Mountain Bike
 * Park (Northfield, New Hampshire) sample routes on first launch so the app is useful without
 * network or a route source. Updraft and Highland carry three demo waypoints each. Idempotent:
 * existing rows (and their offline state) are never overwritten.
 */
class DemoSeeder(
    context: Context,
    private val dao: RouteDao,
    private val gpxDir: File,
) {
    private val assets = context.applicationContext.assets

    suspend fun seedIfNeeded() = withContext(Dispatchers.IO) {
        gpxDir.mkdirs()
        val baseTime = System.currentTimeMillis()
        SEEDED_ROUTE_IDS.forEachIndexed { index, id ->
            if (dao.get(id) != null) return@forEachIndexed
            val bytes = runCatching { assets.open("demo/gpx/$id.gpx").use { it.readBytes() } }.getOrNull()
                ?: return@forEachIndexed
            val parsed = runCatching { GpxCodec.parse(bytes, id) }.getOrNull() ?: return@forEachIndexed
            val file = File(gpxDir, "$id.gpx")
            if (!file.exists()) file.writeBytes(bytes)
            val name = parsed.track.name?.takeIf { it.isNotBlank() } ?: id
            dao.insertIgnore(
                RouteMapper.entity(
                    id = id,
                    name = name,
                    description = parsed.track.description,
                    source = RouteSourceKind.SAMPLE,
                    localPath = file.path,
                    bounds = parsed.bounds,
                    stats = parsed.stats,
                    profile = parsed.elevationProfile,
                    createdAtEpochMs = baseTime - index * 60_000L,
                ),
            )
        }
    }

    private companion object {
        val SEEDED_ROUTE_IDS = listOf(
            "demo-blackstrap-updraft",
            "demo-greenline-flow",
            "demo-happy-cats-ridge",
            "demo-highland-park-loop",
        )
    }
}
