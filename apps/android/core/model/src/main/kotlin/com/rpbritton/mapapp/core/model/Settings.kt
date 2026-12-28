package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import kotlinx.serialization.Serializable

/** Settings that belong to one map profile (selected in Map → Layer settings). */
@Serializable
data class ProfileSettings(
    /** User override; null uses the profile's `offline.buffer_default_km`. */
    val offlineBufferKm: Int? = null,
    /** User override; null uses the profile YAML's `units`. */
    val units: DistanceUnits? = null,
    /** User-edited stack for the profile; null means "use the profile YAML's layers". */
    val layerStack: List<MapLayerInstance>? = null,
) {
    fun normalized(): ProfileSettings = copy(
        offlineBufferKm = offlineBufferKm?.coerceIn(0, 50),
    )
}

/** Last map camera position, restored when the app starts on the Map tab. */
@Serializable
data class MapCameraState(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val bearing: Float = 0f,
    val tilt: Float = 0f,
)

/**
 * App-wide settings. Profile switching, per-profile options, the last selected route/camera and
 * the last tab live here. Shared overlay auth sessions are derived from layer login/cookie
 * settings and deduplicated at runtime.
 */
@Serializable
data class AppSettings(
    /** Empty/unknown keys resolve to the catalog's YAML `default:` profile. */
    val activeProfileKey: String = "",
    /** Profile key -> profile-scoped settings. Profiles without an entry use defaults. */
    val profileSettings: Map<String, ProfileSettings> = emptyMap(),
    val lastRouteId: String? = null,
    val mapCamera: MapCameraState? = null,
    val lastTab: String? = null,
    /** Maximum size of the unpinned browse tile cache in megabytes. */
    val browseCacheLimitMb: Int = 120,
    /** Last map source revision whose tiles are cached; changing sources invalidates caches. */
    val mapSourceRevision: String? = null,
    /** One-way data migrations applied to persisted layer stacks. */
    val layerMigrationVersion: Int = 0,
) {
    fun settingsFor(profileKey: String): ProfileSettings =
        (profileSettings[profileKey] ?: ProfileSettings()).normalized()

    /** Effective corridor buffer for [profile], clamped to its YAML offline range. */
    fun offlineBufferKmFor(profile: SportProfile): Int =
        (settingsFor(profile.key).offlineBufferKm ?: profile.offline.bufferDefaultKm)
            .coerceIn(profile.offline.bufferMinKm, profile.offline.bufferMaxKm)

    /** Effective display units for [profile]: device override, else the profile YAML. */
    fun unitsFor(profile: SportProfile): DistanceUnits = settingsFor(profile.key).units ?: profile.units

    /** The active stack for [profile]: the user's saved stack, or the profile YAML's layers. */
    fun layersFor(profile: SportProfile): List<MapLayerInstance> =
        settingsFor(profile.key).layerStack ?: profile.layers

    fun updateProfile(profileKey: String, transform: (ProfileSettings) -> ProfileSettings): AppSettings =
        copy(
            profileSettings = profileSettings + (
                profileKey to transform(settingsFor(profileKey)).normalized()
                ),
        )

    fun normalized(): AppSettings = copy(
        profileSettings = profileSettings.mapValues { (_, value) -> value.normalized() },
        browseCacheLimitMb = browseCacheLimitMb.coerceIn(32, 2048),
        layerMigrationVersion = maxOf(layerMigrationVersion, LAYER_MIGRATION_VERSION),
    )

    companion object {
        const val LAYER_MIGRATION_VERSION = 3
    }
}

/** Live progress snapshot produced by the offline worker, read via WorkManager. */
data class OfflineProgress(
    val routeId: String,
    val completedTiles: Int,
    val totalTiles: Int,
    val bytesDownloaded: Long,
) {
    val fraction: Float get() = if (totalTiles <= 0) 0f else completedTiles.toFloat() / totalTiles
}

/** Estimate shown before/while caching a corridor. */
data class OfflineEstimate(
    val bufferKm: Int,
    val tileCount: Int,
    val estimatedBytes: Long,
    val bounds: GeoBounds,
)
