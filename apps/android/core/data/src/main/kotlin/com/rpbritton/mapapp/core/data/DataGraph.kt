package com.rpbritton.mapapp.core.data

import android.content.Context
import com.rpbritton.mapapp.core.data.backup.BackupRepository
import com.rpbritton.mapapp.core.data.db.RoutesDatabase
import com.rpbritton.mapapp.core.data.location.LocationRepository
import com.rpbritton.mapapp.core.data.offline.OfflineDownloader
import com.rpbritton.mapapp.core.data.offline.OfflineWorkerDependencies
import com.rpbritton.mapapp.core.data.offline.OfflineWorkerFactory
import com.rpbritton.mapapp.core.data.offline.WorkManagerOfflineScheduler
import com.rpbritton.mapapp.core.data.overlay.CookieStore
import com.rpbritton.mapapp.core.data.overlay.KeystoreCookieStore
import com.rpbritton.mapapp.core.data.overlay.OverlayRepository
import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.profile.TrailProfileProvider
import com.rpbritton.mapapp.core.data.route.RouteRepository
import com.rpbritton.mapapp.core.data.settings.SettingsRepository
import com.rpbritton.mapapp.core.data.tiles.AppTileUpstream
import com.rpbritton.mapapp.core.data.tiles.AssetGlyphSource
import com.rpbritton.mapapp.core.data.tiles.AssetSpriteSource
import com.rpbritton.mapapp.core.data.tiles.MapSourceResolver
import com.rpbritton.mapapp.core.data.tiles.MbtilesElevationSource
import com.rpbritton.mapapp.core.data.tiles.SqliteTileStore
import com.rpbritton.mapapp.core.data.tiles.TileHttpServer
import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.model.MapThemeConfig
import com.rpbritton.mapapp.core.model.OverlayProviderConfig
import com.rpbritton.mapapp.core.model.RasterTileSourceSpec
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.TrailsLayerConfig
import com.rpbritton.mapapp.core.model.layer.rasterPresetFor
import com.rpbritton.mapapp.core.model.normalizedCookieDomain
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Manual dependency graph (composition root) for the data layer. The app module only sees this
 * object and the feature ViewModel factories, never Room/NanoHTTPD/OkHttp directly.
 *
 * Map data comes from URLs configured in the active profile's layer settings and `map:` block.
 */
class DataGraph(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val gpxDir = File(appContext.filesDir, "gpx")
    private val segmentsDir = File(appContext.filesDir, "segments")

    private val httpClient: OkHttpClient = OkHttpClient.Builder().followRedirects(true).build()
    val cookieStore: CookieStore = KeystoreCookieStore(appContext)
    val overlayRepository = OverlayRepository(appContext, cookieStore, httpClient, segmentsDir)
    val settingsRepository = SettingsRepository(appContext)
    val locationRepository = LocationRepository(appContext)

    /**
     * Profiles live in the single packages/spec/profiles.yaml file; imported profiles are stored
     * in one app-private profiles.yaml. Each declares its layer stack (including inline heatmap
     * auth settings); adding a profile needs no Kotlin change.
     */
    val profileRepository = ProfileRepository(appContext)

    private val database = RoutesDatabase.build(appContext)
    private val routeDao = database.routeDao()
    val tileStore: TileStore = SqliteTileStore(appContext)

    private val mapSourceResolver = MapSourceResolver(httpClient)
    private val _mapSourceRevision = MutableStateFlow(mapSourceResolver.revision)
    val mapSourceRevision: StateFlow<String> = _mapSourceRevision.asStateFlow()

    private val tileUpstream = AppTileUpstream(mapSourceResolver, overlayRepository.tileSources)
    private val glyphSource = AssetGlyphSource(appContext)
    private val spriteSource = AssetSpriteSource(appContext)

    private val tileServer = TileHttpServer(
        tileStore = tileStore,
        upstream = tileUpstream,
        glyphs = glyphSource,
        sprites = spriteSource,
        overlaySourceKey = overlayRepository::overlaySourceKey,
        rasterGradient = overlayRepository::overlayGradient,
    ).also { it.start() }

    val tileBaseUrl: String = "http://127.0.0.1:${tileServer.port}/tiles"
    val glyphBaseUrl: String = "http://127.0.0.1:${tileServer.port}/fonts"

    val downloader = OfflineDownloader(tileStore, tileUpstream)
    private val scheduler = WorkManagerOfflineScheduler(appContext)
    val routeRepository = RouteRepository(
        dao = routeDao,
        gpxDir = gpxDir,
        tileStore = tileStore,
        overlayRepository = overlayRepository,
        scheduler = scheduler,
    )
    val backupRepository = BackupRepository(routeRepository, profileRepository)

    val trailProfileProvider = TrailProfileProvider(MbtilesElevationSource(tileUpstream))

    val workerFactory = OfflineWorkerFactory(
        OfflineWorkerDependencies(
            routeDao = routeDao,
            tileStore = tileStore,
            downloader = downloader,
            overlayRepository = overlayRepository,
            settingsRepository = settingsRepository,
            profileRepository = profileRepository,
        ),
    )

    /** Request to select + focus a route on the Map tab (route library tap or Open-with import). */
    val mapFocus = MutableStateFlow<String?>(null)

    /** Set after an external Open-with/Share import so navigation can jump to the map. */
    val pendingRouteOpen = MutableStateFlow<String?>(null)

    private data class LayerAuth(
        val loginUrl: String?,
        val cookieDomain: String?,
        val requestIntervalMs: Long,
        val requestHeaders: Map<String, String>,
    )

    fun init() {
        appScope.launch {
            combine(
                settingsRepository.settings,
                profileRepository.catalog,
            ) { settings, catalog -> settings to catalog }
                .collect { (settings, catalog) ->
                val activeProfile = catalog.profile(settings.activeProfileKey)
                val activeLayers = settings.layersFor(activeProfile)
                val basemap = activeLayers.firstNotNullOfOrNull { it.config as? BasemapLayerConfig }
                val defaultBasemap = activeProfile.layers.firstNotNullOfOrNull { it.config as? BasemapLayerConfig }
                val basemapUrl = basemap?.tileUrl?.takeIf { it.isNotBlank() }
                    ?: defaultBasemap?.tileUrl?.takeIf { it.isNotBlank() }
                    ?: MapThemeConfig.DEFAULT_BASEMAP_URL
                val trails = activeLayers.firstNotNullOfOrNull { it.config as? TrailsLayerConfig }
                val defaultTrails = activeProfile.layers.firstNotNullOfOrNull { it.config as? TrailsLayerConfig }
                val trailsUrl = trails?.tileUrl?.takeIf { it.isNotBlank() }
                    ?: defaultTrails?.tileUrl?.takeIf { it.isNotBlank() }
                    ?: MapThemeConfig.DEFAULT_TRAILS_URL
                mapSourceResolver.update(basemapUrl, trailsUrl, activeProfile.mapTheme.terrainUrl)
                val revision = mapSourceResolver.revision
                val previousRevision = settings.mapSourceRevision
                if (previousRevision != null && previousRevision != revision) {
                    runCatching { routeRepository.refreshOfflineCaches() }
                        .onFailure { android.util.Log.w(TAG, "Map source cache refresh failed", it) }
                }
                if (previousRevision != revision) {
                    settingsRepository.setMapSourceRevision(revision)
                }
                _mapSourceRevision.value = revision
                // YAML has no provider objects: each raster layer carries its own inline auth
                // fields. Deduplicate equal cookie domains into one internal auth session so
                // every layer sharing a domain uses one WebView sign-in and auth state.
                val providers = LinkedHashMap<String, OverlayProviderConfig>()
                val rasters = LinkedHashMap<String, RasterTileSourceSpec>()
                for (profile in catalog.profiles) {
                    for (layer in settings.layersFor(profile)) {
                        val config = layer.config as? RasterLayerConfig ?: continue
                        if (config.tileUrl.isBlank()) continue
                        val auth = LayerAuth(
                            config.loginUrl, config.cookieDomain, config.requestIntervalMs, config.requestHeaders,
                        )
                        val providerId = heatmapAuthProviderId(auth.loginUrl, auth.cookieDomain)
                        val domain = normalizedCookieDomain(auth.loginUrl, auth.cookieDomain)
                        if (providerId != null && domain != null) {
                            val existing = providers[providerId]
                            providers[providerId] = OverlayProviderConfig(
                                id = providerId,
                                name = domain,
                                loginUrl = existing?.loginUrl ?: auth.loginUrl,
                                cookieDomain = domain,
                                minRequestIntervalMs = maxOf(existing?.minRequestIntervalMs ?: 0L, auth.requestIntervalMs),
                                requestHeaders = existing?.requestHeaders.orEmpty() + auth.requestHeaders,
                            )
                        }
                        val raster = layer.config as? RasterLayerConfig ?: continue
                        val spec = RasterTileSourceSpec(
                            providerId = providerId,
                            tileUrl = raster.tileUrl,
                            tileFormat = raster.tileFormat,
                            minRequestIntervalMs = raster.requestIntervalMs,
                            requestHeaders = raster.requestHeaders,
                            gradient = profile.rasterPresetFor(raster)?.gradient.orEmpty(),
                        )
                        rasters[TileCatalog.overlaySource(providerId, raster.tileUrl)] = spec
                    }
                }
                overlayRepository.updateOverlay(providers.values.toList(), rasters.values.toList())
            }
        }
        appScope.launch(Dispatchers.IO) {
            runCatching {
                routeRepository.reconcile()
                val limitMb = settingsRepository.settings.first().browseCacheLimitMb
                tileStore.evictUnpinned(limitMb * 1024L * 1024L)
            }.onFailure { android.util.Log.w(TAG, "Startup maintenance failed", it) }
        }
    }

    companion object {
        private const val TAG = "map-app"
    }
}
