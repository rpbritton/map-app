package com.rpbritton.mapapp.core.data

import android.content.Context
import com.rpbritton.mapapp.core.data.db.RoutesDatabase
import com.rpbritton.mapapp.core.data.demo.DemoSeeder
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
import com.rpbritton.mapapp.core.data.tiles.DemoMbtilesUpstream
import com.rpbritton.mapapp.core.data.tiles.MapSourceRepository
import com.rpbritton.mapapp.core.data.tiles.MapSourceResolver
import com.rpbritton.mapapp.core.data.tiles.MbtilesElevationSource
import com.rpbritton.mapapp.core.data.tiles.SqliteTileStore
import com.rpbritton.mapapp.core.data.tiles.TileHttpServer
import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.model.OverlayProviderConfig
import com.rpbritton.mapapp.core.model.RasterTileSourceSpec
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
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
 * Swapping infrastructure is local to this file: the bundled MBTiles archives for a remote tile
 * endpoint, or the demo elevation source for a different DEM provider.
 */
class DataGraph(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val gpxDir = File(appContext.filesDir, "gpx")
    private val segmentsDir = File(appContext.filesDir, "segments")
    private val demoDir = File(appContext.filesDir, "demo")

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

    val mapSourceRepository = MapSourceRepository(appContext)
    private val mapSourceResolver = MapSourceResolver(mapSourceRepository, httpClient)
    private val _mapSourceRevision = MutableStateFlow(mapSourceResolver.revision)
    val mapSourceRevision: StateFlow<String> = _mapSourceRevision.asStateFlow()
    private var lastMapSourceRevision: String? = null

    private val demoUpstream = DemoMbtilesUpstream(appContext, demoDir)
    private val tileUpstream = AppTileUpstream(demoUpstream, mapSourceResolver, overlayRepository.tileSources)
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

    private val seeder = DemoSeeder(appContext, routeDao, gpxDir)
    suspend fun importSampleRoutes(): Int = seeder.seedIfNeeded()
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
                mapSourceRepository.imported,
            ) { settings, catalog, imported -> Triple(settings, catalog, imported) }
                .collect { (settings, catalog, imported) ->
                val activeProfile = catalog.profile(settings.activeProfileKey)
                mapSourceResolver.update(activeProfile.mapTheme, imported)
                val revision = mapSourceResolver.revision
                val previousRevision = lastMapSourceRevision
                if (previousRevision != null && previousRevision != revision) {
                    runCatching { routeRepository.resetMapCaches() }
                        .onFailure { android.util.Log.w(TAG, "Map source cache reset failed", it) }
                }
                lastMapSourceRevision = revision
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
            invalidateCachesIfDemoAssetsChanged()
            runCatching { demoUpstream.prepare() }
                .onFailure { android.util.Log.w(TAG, "Demo tiles unavailable", it) }
            runCatching {
                routeRepository.reconcile()
                val limitMb = settingsRepository.settings.first().browseCacheLimitMb
                tileStore.evictUnpinned(limitMb * 1024L * 1024L)
            }.onFailure { android.util.Log.w(TAG, "Startup maintenance failed", it) }
        }
    }

    /**
     * Bundled demo tiles are cached in both the SQLite tile store and MapLibre's ambient cache.
     * When the bundled asset version changes, drop those caches so updated styles/ratings and
     * geometry are visible immediately instead of serving stale tiles.
     */
    private fun invalidateCachesIfDemoAssetsChanged() {
        val stamp = File(demoDir, ".assets-version")
        val installed = if (stamp.exists()) runCatching { stamp.readText() }.getOrNull() else null
        if (installed == null || installed == DemoMbtilesUpstream.ASSET_VERSION) return
        runCatching { tileStore.clearUnpinned() }
        for (name in listOf("mbgl-offline.db", "mbgl-offline.db-shm", "mbgl-offline.db-wal")) {
            runCatching { File(appContext.filesDir, name).delete() }
        }
    }

    companion object {
        private const val TAG = "map-app"
    }
}
