package com.rpbritton.mapapp.core.data.offline

import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.ProfileSettings
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.HeatmapLayerConfig

/**
 * Decides the corridor buffer and optional overlay sources for an offline route.
 *
 * Offline routes are saved for every profile: the largest configured profile buffer wins, and
 * heatmap sources include every profile's enabled heatmap layers (deduplicated by auth/url key).
 */
object OfflineCachePlanner {
    data class OverlaySourceRef(
        val providerId: String?,
        val urlKey: String,
        val tileUrl: String,
    ) {
        val providerKey: String get() = providerId ?: TileCatalog.DIRECT_PROVIDER
        val urlHash: String get() = TileCatalog.overlayUrlHash(tileUrl)
        val cacheKey: String get() = TileCatalog.overlaySource(providerId, urlKey, tileUrl)
    }

    fun bufferKm(settings: AppSettings, catalog: SportProfileCatalog): Int =
        catalog.profiles.maxOfOrNull { settings.settingsFor(it.key).offlineBufferKm }
            ?: ProfileSettings.DEFAULT_BUFFER_KM

    fun overlaySources(settings: AppSettings, catalog: SportProfileCatalog): List<OverlaySourceRef> =
        catalog.profiles.flatMap { profile ->
            settings.layersFor(profile)
                .filter { it.enabled && it.config is HeatmapLayerConfig }
                .mapNotNull { layer ->
                    val config = layer.config as HeatmapLayerConfig
                    if (config.tileUrl.isBlank()) return@mapNotNull null
                    OverlaySourceRef(
                        providerId = heatmapAuthProviderId(config.loginUrl, config.cookieDomain),
                        urlKey = config.urlKey,
                        tileUrl = config.tileUrl,
                    )
                }
        }.distinct()
}
