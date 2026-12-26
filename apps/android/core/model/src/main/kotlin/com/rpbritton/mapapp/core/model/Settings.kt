package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import kotlinx.serialization.Serializable

/** Settings that belong to one map profile (selected in Map → Layer settings). */
@Serializable
data class ProfileSettings(
    val offlineBufferKm: Int = DEFAULT_BUFFER_KM,
    /** User-edited stack for the profile; null means "use the profile YAML's layers". */
    val layerStack: List<MapLayerInstance>? = null,
) {
    fun normalized(): ProfileSettings = copy(
        offlineBufferKm = offlineBufferKm.coerceIn(MIN_BUFFER_KM, MAX_BUFFER_KM),
    )

    companion object {
        const val MIN_BUFFER_KM = 2
        const val MAX_BUFFER_KM = 5
        const val DEFAULT_BUFFER_KM = 3
    }
}

/**
 * App-wide settings. Profile switching and per-profile options live here. Shared overlay auth
 * sessions are derived from heatmap layer login/cookie settings and deduplicated at runtime.
 */
@Serializable
data class AppSettings(
    val activeProfileKey: String = SportProfileCatalog.DEFAULT_KEY,
    /** Profile key -> profile-scoped settings. Profiles without an entry use defaults. */
    val profileSettings: Map<String, ProfileSettings> = emptyMap(),
) {
    fun settingsFor(profileKey: String): ProfileSettings =
        (profileSettings[profileKey] ?: ProfileSettings()).normalized()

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
    )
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
