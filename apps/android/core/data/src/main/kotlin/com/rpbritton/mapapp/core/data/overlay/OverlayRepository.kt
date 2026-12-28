package com.rpbritton.mapapp.core.data.overlay

import android.content.Context
import android.webkit.WebSettings
import com.rpbritton.mapapp.core.data.tiles.OverlayTileSource
import com.rpbritton.mapapp.core.data.tiles.OverlayTileSourceProvider
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.OverlayProviderConfig
import com.rpbritton.mapapp.core.model.RasterColorStop
import com.rpbritton.mapapp.core.model.RasterTileSourceSpec
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TrailSegment
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.rasterPresetFor
import com.rpbritton.mapapp.core.model.layer.resolvedTileUrl
import com.rpbritton.mapapp.core.model.normalizedCookieDomain
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Owns internal overlay auth configs, inline raster tile sources keyed by provider + URL hash,
 * and cached trail segments.
 *
 * Auth configs are derived from inline layer login/cookie settings: layers that normalize to the
 * same cookie domain share one login/WebView session. Cache identity is derived from each
 * layer's `tile_url`, so arbitrary tile sources need no provider catalog or URL key.
 */
class OverlayRepository(
    context: Context,
    private val cookies: CookieStore,
    private val http: OkHttpClient,
    private val segmentsDir: File,
) {
    private val appContext = context.applicationContext
    private val browserUserAgent: String? by lazy {
        runCatching { WebSettings.getDefaultUserAgent(appContext) }.getOrNull()
    }

    @Volatile private var sources: Map<String, OverlayTileSource> = emptyMap()
    @Volatile private var gradients: Map<String, List<RasterColorStop>> = emptyMap()

    private val _configs = MutableStateFlow<Map<String, OverlayProviderConfig>>(emptyMap())
    val configs: StateFlow<Map<String, OverlayProviderConfig>> = _configs.asStateFlow()

    private val _authStates = MutableStateFlow<Map<String, OverlayAuthState>>(emptyMap())
    val authStates: StateFlow<Map<String, OverlayAuthState>> = _authStates.asStateFlow()

    /** Rebuilds auth configs and raster tile sources from all profiles' inline layer settings. */
    @Synchronized
    fun updateFrom(settings: AppSettings, catalog: SportProfileCatalog) {
        val providers = LinkedHashMap<String, OverlayProviderConfig>()
        val rasters = LinkedHashMap<String, RasterTileSourceSpec>()
        for (profile in catalog.profiles) {
            for (layer in settings.layersFor(profile)) {
                val config = layer.config as? RasterLayerConfig ?: continue
                if (config.tileUrl.isBlank()) continue
                val providerId = heatmapAuthProviderId(config.loginUrl, config.cookieDomain)
                val domain = normalizedCookieDomain(config.loginUrl, config.cookieDomain)
                if (providerId != null && domain != null) {
                    val existing = providers[providerId]
                    providers[providerId] = OverlayProviderConfig(
                        id = providerId,
                        name = domain,
                        loginUrl = existing?.loginUrl ?: config.loginUrl,
                        cookieDomain = domain,
                        minRequestIntervalMs = maxOf(existing?.minRequestIntervalMs ?: 0L, config.requestIntervalMs),
                        requestHeaders = existing?.requestHeaders.orEmpty() + config.requestHeaders,
                    )
                }
                val resolvedTileUrl = config.resolvedTileUrl()
                val spec = RasterTileSourceSpec(
                    providerId = providerId,
                    tileUrl = resolvedTileUrl,
                    tileFormat = config.tileFormat,
                    minRequestIntervalMs = config.requestIntervalMs,
                    requestHeaders = config.requestHeaders,
                    gradient = profile.rasterPresetFor(config)?.gradient.orEmpty(),
                )
                rasters[TileCatalog.overlaySource(providerId, resolvedTileUrl)] = spec
            }
        }
        updateOverlay(providers.values.toList(), rasters.values.toList())
    }

    /** Replaces the provider auth configs and registers every configured inline tile source. */
    @Synchronized
    fun updateOverlay(
        newConfigs: List<OverlayProviderConfig>,
        heatmaps: List<RasterTileSourceSpec>,
    ) {
        val uniqueConfigs = LinkedHashMap<String, OverlayProviderConfig>()
        for (config in newConfigs) uniqueConfigs[config.id] = config

        val previous = _configs.value
        val previousAuth = _authStates.value
        val nextAuth = LinkedHashMap<String, OverlayAuthState>()
        for ((id, config) in uniqueConfigs) {
            nextAuth[id] = authStateFor(config, previous[id], previousAuth[id])
        }

        val nextSources = LinkedHashMap<String, OverlayTileSource>()
        val nextGradients = LinkedHashMap<String, List<RasterColorStop>>()
        for (spec in heatmaps) {
            val tileUrl = spec.tileUrl.trim()
            if (tileUrl.isEmpty()) continue
            val config = spec.providerId?.let { uniqueConfigs[it] }
            val providerId = config?.id ?: spec.providerId
            val authConfig = config ?: OverlayProviderConfig(
                id = providerId ?: TileCatalog.DIRECT_PROVIDER,
                name = "Direct URL",
                minRequestIntervalMs = spec.minRequestIntervalMs,
                requestHeaders = spec.requestHeaders,
            )
            val provider = GenericOverlayProvider(
                config = authConfig,
                cookies = cookies,
                http = http,
                userAgent = browserUserAgent,
                minRequestIntervalMs = maxOf(authConfig.minRequestIntervalMs, spec.minRequestIntervalMs),
            )
            val format = spec.tileFormat
            val sourceKey = TileCatalog.overlaySource(providerId, tileUrl)
            val authProviderId = config?.id
            if (spec.gradient.isNotEmpty()) nextGradients[sourceKey] = spec.gradient
            nextSources[sourceKey] = ProviderBackedOverlayTileSource(
                sourceKey = sourceKey,
                provider = provider,
                tileUrl = tileUrl,
                format = format,
                onAuthRequired = { authProviderId?.let(::markReconnectNeeded) },
            )
        }

        sources = nextSources
        gradients = nextGradients
        _configs.value = uniqueConfigs
        _authStates.value = nextAuth
    }

    private fun authStateFor(
        config: OverlayProviderConfig,
        previousConfig: OverlayProviderConfig?,
        previousState: OverlayAuthState?,
    ): OverlayAuthState {
        if (config.loginUrl == null) return OverlayAuthState.READY
        if (previousConfig == config && previousState != null) {
            if (previousState == OverlayAuthState.NEEDS_RECONNECT || previousState == OverlayAuthState.READY) {
                return previousState
            }
        }
        val hasCookie = !cookies.cookieFor(config.resolvedCookieDomain()).isNullOrBlank()
        return if (hasCookie) OverlayAuthState.READY else OverlayAuthState.UNCONFIGURED
    }

    fun markReconnectNeeded(providerId: String) {
        val config = _configs.value[providerId] ?: return
        if (config.loginUrl == null) return
        _authStates.update { it + (providerId to OverlayAuthState.NEEDS_RECONNECT) }
    }

    /** Called after the WebView login captured fresh cookies for [providerId]. */
    fun onSessionCaptured(providerId: String) {
        if (providerId in _configs.value) {
            _authStates.update { it + (providerId to OverlayAuthState.READY) }
        }
    }

    /** Called after stored session cookies for [providerId] were cleared. */
    fun onSessionCleared(providerId: String) {
        val config = _configs.value[providerId] ?: return
        val next = if (config.loginUrl == null) OverlayAuthState.READY else OverlayAuthState.UNCONFIGURED
        _authStates.update { it + (providerId to next) }
    }

    /** Resolves a tile-server overlay request to the registered cache key, or null if unknown. */
    fun overlaySourceKey(providerId: String, urlHash: String): String? {
        val key = TileCatalog.overlaySourceKey(providerId, urlHash)
        return key.takeIf { it in sources }
    }

    /** Optional grayscale-to-color ramp registered for a raster tile source. */
    fun overlayGradient(source: String): List<RasterColorStop>? = gradients[source]

    val tileSources: OverlayTileSourceProvider = OverlayTileSourceProvider { source -> sources[source] }

    /**
     * Fetches trail segments for [bounds] from an HTTP endpoint using the inline auth settings
     * (deduplicated with heatmap layers by cookie domain). Template placeholders
     * `{west}/{south}/{east}/{north}/{bbox}` are expanded.
     */
    suspend fun fetchSegments(
        bounds: GeoBounds,
        segmentsUrl: String? = null,
        loginUrl: String? = null,
        cookieDomain: String? = null,
        requestIntervalMs: Long = 80L,
        requestHeaders: Map<String, String> = emptyMap(),
    ): List<TrailSegment> {
        val url = segmentsUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val providerId = heatmapAuthProviderId(loginUrl, cookieDomain)
        val domain = normalizedCookieDomain(loginUrl, cookieDomain)
        val authConfig = providerId?.let { _configs.value[it] } ?: OverlayProviderConfig(
            id = providerId ?: TileCatalog.DIRECT_PROVIDER,
            name = domain ?: "Direct URL",
            loginUrl = loginUrl,
            segmentsUrl = url,
            cookieDomain = domain,
            minRequestIntervalMs = requestIntervalMs,
            requestHeaders = requestHeaders,
        )
        val provider = GenericOverlayProvider(
            config = authConfig.copy(
                segmentsUrl = url,
                requestHeaders = authConfig.requestHeaders + requestHeaders,
            ),
            cookies = cookies,
            http = http,
            userAgent = browserUserAgent,
            minRequestIntervalMs = maxOf(authConfig.minRequestIntervalMs, requestIntervalMs),
        )
        return try {
            provider.fetchSegments(bounds)
        } catch (e: OverlayAuthException) {
            if (provider.id in _configs.value) markReconnectNeeded(provider.id)
            emptyList()
        } catch (e: OverlayRequestException) {
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            emptyList()
        }
    }

    suspend fun saveSegments(routeId: String, segments: List<TrailSegment>) = withContext(Dispatchers.IO) {
        segmentsDir.mkdirs()
        segmentsFile(routeId).writeText(TrailSegmentsCodec.encode(segments))
    }

    suspend fun loadSegments(routeId: String): List<TrailSegment> = withContext(Dispatchers.IO) {
        val file = segmentsFile(routeId)
        if (!file.exists()) return@withContext emptyList()
        runCatching { TrailSegmentsCodec.parse(file.readText()) }.getOrDefault(emptyList())
    }

    suspend fun deleteSegments(routeId: String) = withContext(Dispatchers.IO) {
        segmentsFile(routeId).delete()
        Unit
    }

    private fun segmentsFile(routeId: String): File = File(segmentsDir, "$routeId.geojson")
}
