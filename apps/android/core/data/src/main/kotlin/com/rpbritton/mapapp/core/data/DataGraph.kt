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
import com.rpbritton.mapapp.core.data.tiles.NetworkMonitor
import com.rpbritton.mapapp.core.data.tiles.SqliteTileStore
import com.rpbritton.mapapp.core.data.tiles.TileHttpServer
import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.model.AppSettings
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
    val locationRepository = LocationRepository(appContext)

    /**
     * Profiles live in the single packages/spec/profiles.yaml file; imported profiles are stored
     * in one app-private profiles.yaml. Each declares its layer stack (including inline heatmap
     * auth settings); adding a profile needs no Kotlin change.
     */
    val profileRepository = ProfileRepository(appContext)
    val settingsRepository = SettingsRepository(appContext, profileRepository.catalog.value)

    private val database = RoutesDatabase.build(appContext)
    private val routeDao = database.routeDao()
    val tileStore: TileStore = SqliteTileStore(appContext)

    private val mapSourceResolver = MapSourceResolver(httpClient).also { resolver ->
        val initialCatalog = profileRepository.catalog.value
        resolver.updateFrom(
            AppSettings(activeProfileKey = initialCatalog.defaultKey),
            initialCatalog,
        )
    }
    private val _mapSourceRevision = MutableStateFlow(mapSourceResolver.revision)
    val mapSourceRevision: StateFlow<String> = _mapSourceRevision.asStateFlow()

    private val tileUpstream = AppTileUpstream(mapSourceResolver, overlayRepository.tileSources)
    private val networkMonitor = NetworkMonitor(appContext)
    private val glyphSource = AssetGlyphSource(appContext)
    private val spriteSource = AssetSpriteSource(appContext)

    private val tileServer = TileHttpServer(
        tileStore = tileStore,
        upstream = tileUpstream,
        glyphs = glyphSource,
        sprites = spriteSource,
        overlaySourceKey = overlayRepository::overlaySourceKey,
        rasterGradient = overlayRepository::overlayGradient,
        isOnline = networkMonitor::isOnline,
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

    val trailProfileProvider = TrailProfileProvider(MbtilesElevationSource(tileUpstream, tileStore = tileStore))

    val workerFactory = OfflineWorkerFactory(
        OfflineWorkerDependencies(
            routeDao = routeDao,
            tileStore = tileStore,
            downloader = downloader,
            overlayRepository = overlayRepository,
            settingsRepository = settingsRepository,
            profileRepository = profileRepository,
            mapSourceResolver = mapSourceResolver,
        ),
    )

    /** Request to select + focus a route on the Map tab (route library tap or Open-with import). */
    val mapFocus = MutableStateFlow<String?>(null)

    /** Set after an external Open-with/Share import so navigation can jump to the map. */
    val pendingRouteOpen = MutableStateFlow<String?>(null)


    fun init() {
        appScope.launch {
            combine(
                settingsRepository.settings,
                profileRepository.catalog,
            ) { settings, catalog -> settings to catalog }
                .collect { (settings, catalog) ->
                mapSourceResolver.updateFrom(settings, catalog)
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
                overlayRepository.updateFrom(settings, catalog)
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
