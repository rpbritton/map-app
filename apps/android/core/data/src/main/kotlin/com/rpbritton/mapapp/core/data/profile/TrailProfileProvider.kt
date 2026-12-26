package com.rpbritton.mapapp.core.data.profile

import com.rpbritton.mapapp.core.data.tiles.ElevationSource
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.TrailProfile
import com.rpbritton.mapapp.core.model.TrailProfileBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Builds distance/ascent/descent + elevation profile for a tapped map trail from its tile
 * geometry and the local DEM. Sampling is spaced so the profile stays smooth without hammering
 * the DEM for every vector vertex.
 */
class TrailProfileProvider(
    private val elevationSource: ElevationSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun profile(points: List<LatLng>): TrailProfile? = withContext(io) {
        val sampled = TrailProfileBuilder.sampleLine(points)
        if (sampled.size < 2) return@withContext null
        val elevations = ArrayList<Double?>(sampled.size)
        for (point in sampled) {
            elevations += elevationSource.elevationM(point.latLng.lat, point.latLng.lon)
        }
        TrailProfileBuilder.build(sampled, elevations)
    }
}
