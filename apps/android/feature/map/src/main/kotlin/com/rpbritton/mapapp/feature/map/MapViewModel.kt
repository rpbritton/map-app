package com.rpbritton.mapapp.feature.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rpbritton.mapapp.core.data.overlay.CookieStore
import com.rpbritton.mapapp.core.data.overlay.OverlayRepository
import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.profile.TrailProfileProvider
import com.rpbritton.mapapp.core.data.route.RouteRepository
import com.rpbritton.mapapp.core.data.settings.SettingsRepository
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.GpxWaypoint
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.MapCameraState
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.SegmentCleaner
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TrailFeature
import com.rpbritton.mapapp.core.model.TrailSegment
import com.rpbritton.mapapp.core.model.TrailProfile
import com.rpbritton.mapapp.core.model.hasEnabledExpiredAuth
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.MapLayerTypes
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MapUiState(
    val routes: List<Route> = emptyList(),
    val tracks: Map<String, GpxTrack> = emptyMap(),
    val selectedRouteId: String? = null,
    val settingsLoaded: Boolean = false,
    val selectedTrail: TrailFeature? = null,
    val selectedTrailGeometry: String? = null,
    val selectedTrailColorHex: String? = null,
    val selectedWaypoint: GpxWaypoint? = null,
    val selectedTrailProfile: TrailProfile? = null,
    val selectedTrailProfileLoading: Boolean = false,
    val scrubLatLng: LatLng? = null,
    val settings: AppSettings = AppSettings(),
    val catalog: SportProfileCatalog? = null,
    val profile: SportProfile? = null,
    val layerStack: List<MapLayerInstance> = emptyList(),
    val authStates: Map<String, OverlayAuthState> = emptyMap(),
    val segments: List<TrailSegment> = emptyList(),
) {
    val selectedRoute: Route? get() = routes.firstOrNull { it.id == selectedRouteId }
    val anyAuthNeedsReconnect: Boolean
        get() = layerStack.hasEnabledExpiredAuth(authStates)
}

class MapViewModel(
    private val routeRepository: RouteRepository,
    private val settingsRepository: SettingsRepository,
    private val profileRepository: ProfileRepository,
    private val overlayRepository: OverlayRepository,
    private val cookieStore: CookieStore,
    private val trailProfileProvider: TrailProfileProvider,
) : ViewModel() {

    private val initialCatalog = profileRepository.catalog.value
    private val initialProfile = initialCatalog.default

    private val _state = MutableStateFlow(
        MapUiState(
            catalog = initialCatalog,
            profile = initialProfile,
            layerStack = initialProfile.layers,
        ),
    )
    val state: StateFlow<MapUiState> = _state.asStateFlow()

    private val loadedTracks = HashSet<String>()
    private var trailProfileJob: Job? = null
    private var routeRestored = false

    init {
        viewModelScope.launch {
            routeRepository.routes.collect { routes ->
                val ids = routes.mapTo(HashSet()) { it.id }
                loadedTracks.retainAll(ids)
                _state.update { state ->
                    state.copy(routes = routes, tracks = state.tracks.filterKeys { it in ids })
                }
                restoreLastRouteIfNeeded(_state.value.settings, routes)
                for (route in routes) {
                    if (loadedTracks.add(route.id)) {
                        launch {
                            val track = routeRepository.loadTrack(route.id) ?: return@launch
                            _state.update { it.copy(tracks = it.tracks + (route.id to track)) }
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                profileRepository.catalog,
                overlayRepository.authStates,
            ) { settings, catalog, auth -> Triple(settings, catalog, auth) }
                .collect { (settings, catalog, auth) ->
                    val profile = catalog.profile(settings.activeProfileKey)
                    _state.update {
                        it.copy(
                            settings = settings,
                            catalog = catalog,
                            profile = profile,
                            layerStack = settings.layersFor(profile),
                            authStates = auth,
                            settingsLoaded = true,
                        )
                    }
                    restoreLastRouteIfNeeded(settings, _state.value.routes)
                }
        }
        viewModelScope.launch {
            val selectedRouteId = _state.map { it.selectedRouteId }.distinctUntilChanged()
            combine(
                routeRepository.routes,
                settingsRepository.settings,
                profileRepository.catalog,
                selectedRouteId,
            ) { routes, settings, catalog, selectedId -> SegmentsInput(routes, settings, catalog, selectedId) }
                .collectLatest { (routes, settings, catalog, selectedId) ->
                    val profile = catalog.profile(settings.activeProfileKey)
                    val config = settings.layersFor(profile)
                        .firstOrNull { it.enabled && it.config is SegmentsLayerConfig }
                        ?.config as? SegmentsLayerConfig
                    if (config == null) {
                        _state.update { it.copy(segments = emptyList()) }
                        return@collectLatest
                    }
                    val cached = routes.filter { it.hintsCached }.flatMap { overlayRepository.loadSegments(it.id) }
                    val route = routes.firstOrNull { it.id == selectedId } ?: routes.firstOrNull()
                    val fetchBounds = route?.bounds?.expandByKm(config.boundsExpandKm)
                        ?: config.defaultBoundsGeo
                    val live = if (fetchBounds == null) {
                        emptyList()
                    } else {
                        overlayRepository.fetchSegments(
                            bounds = fetchBounds,
                            segmentsUrl = config.segmentsUrl,
                            loginUrl = config.loginUrl,
                            cookieDomain = config.cookieDomain,
                            demoAsset = config.demoAsset,
                            requestIntervalMs = config.requestIntervalMs,
                            requestHeaders = config.requestHeaders,
                        )
                    }
                    val cleaned = SegmentCleaner.clean(
                        segments = cached + live,
                        cleanup = config.cleanup,
                        dedupe = config.dedupe,
                        options = config.cleanupOptions,
                    )
                    _state.update { it.copy(segments = cleaned) }
                }
        }
    }

    private data class SegmentsInput(
        val routes: List<Route>,
        val settings: AppSettings,
        val catalog: SportProfileCatalog,
        val selectedRouteId: String?,
    )

    fun selectRoute(id: String?) {
        _state.update { state ->
            state.copy(
                selectedRouteId = id,
                selectedTrail = null,
                selectedTrailGeometry = null,
                selectedTrailColorHex = null,
                selectedTrailProfile = null,
                selectedTrailProfileLoading = false,
                selectedWaypoint = null,
                scrubLatLng = null,
            )
        }
        viewModelScope.launch { settingsRepository.setLastRouteId(id) }
    }

    fun saveMapCamera(camera: MapCameraState) {
        if (camera == _state.value.settings.mapCamera) return
        viewModelScope.launch { settingsRepository.setMapCamera(camera) }
    }

    private fun restoreLastRouteIfNeeded(settings: AppSettings, routes: List<Route>) {
        if (routeRestored || !_state.value.settingsLoaded || routes.isEmpty()) return
        routeRestored = true
        val routeId = settings.lastRouteId?.takeIf { id -> routes.any { it.id == id } } ?: return
        _state.update { if (it.selectedRouteId == null) it.copy(selectedRouteId = routeId) else it }
    }

    /**
     * Shows the tapped trail card with distance + elevation profile. A selected route stays
     * active underneath so returning from the trail card restores the route.
     */
    fun selectTrail(
        feature: TrailFeature?,
        points: List<LatLng> = emptyList(),
        geometryJson: String? = null,
        colorHex: String? = null,
    ) {
        trailProfileJob?.cancel()
        _state.update { state ->
            state.copy(
                selectedTrail = feature,
                selectedTrailGeometry = if (feature != null) geometryJson else null,
                selectedTrailColorHex = if (feature != null) colorHex else null,
                selectedTrailProfile = null,
                selectedTrailProfileLoading = feature != null && points.size >= 2,
                selectedWaypoint = null,
                scrubLatLng = null,
            )
        }
        if (feature != null && points.size >= 2) {
            trailProfileJob = viewModelScope.launch {
                val profile = runCatching {
                    withContext(Dispatchers.IO) { trailProfileProvider.profile(points) }
                }.getOrNull()
                _state.update { state ->
                    if (state.selectedTrail == feature) {
                        state.copy(selectedTrailProfile = profile, selectedTrailProfileLoading = false)
                    } else {
                        state
                    }
                }
            }
        }
    }

    /** Shows the tapped GPX waypoint card; returning from it restores the active route. */
    fun selectWaypoint(waypoint: GpxWaypoint?) {
        _state.update { state ->
            state.copy(
                selectedWaypoint = waypoint,
                selectedTrail = if (waypoint != null) null else state.selectedTrail,
                selectedTrailGeometry = if (waypoint != null) null else state.selectedTrailGeometry,
                selectedTrailColorHex = if (waypoint != null) null else state.selectedTrailColorHex,
                selectedTrailProfile = if (waypoint != null) null else state.selectedTrailProfile,
                selectedTrailProfileLoading = if (waypoint != null) false else state.selectedTrailProfileLoading,
                scrubLatLng = if (waypoint != null) null else state.scrubLatLng,
            )
        }
    }

    /** Elevation-profile scrub position; drives the marker on the map. */
    fun setScrubLatLng(latLng: LatLng?) {
        _state.update { it.copy(scrubLatLng = latLng) }
    }

    fun setActiveProfile(profile: SportProfile) {
        viewModelScope.launch { settingsRepository.setActiveProfileKey(profile.key) }
    }

    fun createProfile(title: String) {
        val baseKey = _state.value.profile?.key
        viewModelScope.launch {
            profileRepository.createProfile(title, baseKey).onSuccess { profile ->
                settingsRepository.setActiveProfileKey(profile.key)
            }
        }
    }

    fun renameProfile(key: String, title: String) {
        viewModelScope.launch { profileRepository.renameProfile(key, title) }
    }

    fun deleteProfile(key: String) {
        viewModelScope.launch {
            if (!profileRepository.deleteProfile(key)) return@launch
            if (_state.value.settings.activeProfileKey == key) {
                settingsRepository.setActiveProfileKey(profileRepository.catalog.value.defaultKey)
            }
        }
    }

    fun setOfflineBufferKm(km: Int) {
        val profileKey = _state.value.profile?.key ?: return
        viewModelScope.launch { settingsRepository.setOfflineBufferKm(profileKey, km) }
    }

    fun setLayerEnabled(id: String, enabled: Boolean) = updateLayers { layers ->
        layers.map { if (it.id == id) it.copy(enabled = enabled) else it }
    }

    fun moveLayer(id: String, delta: Int) = updateLayers { layers ->
        val index = layers.indexOfFirst { it.id == id }
        val target = index + delta
        if (index < 0 || target !in layers.indices) return@updateLayers layers
        val mutable = layers.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        mutable
    }

    fun duplicateLayer(id: String) = updateLayers { layers ->
        val index = layers.indexOfFirst { it.id == id }
        if (index < 0) return@updateLayers layers
        val source = layers[index]
        val newId = MapLayerTypes.uniqueId("${source.id}-copy", layers.mapTo(HashSet()) { it.id })
        val mutable = layers.toMutableList()
        mutable.add(index + 1, source.copy(id = newId, title = "${source.title} (copy)"))
        mutable
    }

    fun deleteLayer(id: String) = updateLayers { layers -> layers.filterNot { it.id == id } }

    fun renameLayer(id: String, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        updateLayers { layers ->
            layers.map { if (it.id == id) it.copy(title = trimmed) else it }
        }
    }

    fun updateLayerConfig(id: String, config: MapLayerConfig) = updateLayers { layers ->
        layers.map { if (it.id == id) it.copy(config = config) else it }
    }

    fun addLayer(kind: MapLayerKind) = updateLayers { layers ->
        val profile = _state.value.profile ?: return@updateLayers layers
        val id = MapLayerTypes.uniqueId(kind.key, layers.mapTo(HashSet()) { it.id })
        val config = MapLayerTypes.defaultConfig(kind, profile)
        layers + MapLayerInstance(
            id = id,
            title = MapLayerTypes.defaultTitle(kind, layers),
            enabled = kind == MapLayerKind.TOPO || kind == MapLayerKind.TRAILS || kind == MapLayerKind.ROUTE,
            config = config,
        )
    }

    /** Stores cookies captured from a heatmap layer's login WebView under its shared domain. */
    fun onSessionCaptured(providerId: String, cookieDomain: String, cookieHeader: String) {
        if (cookieDomain.isNotBlank() && cookieHeader.isNotBlank()) {
            cookieStore.save(cookieDomain, cookieHeader)
        }
        overlayRepository.onSessionCaptured(providerId)
    }

    fun clearSession(providerId: String, cookieDomain: String) {
        if (cookieDomain.isNotBlank()) cookieStore.clear(cookieDomain)
        overlayRepository.onSessionCleared(providerId)
    }

    private fun updateLayers(transform: (List<MapLayerInstance>) -> List<MapLayerInstance>) {
        val state = _state.value
        val profile = state.profile ?: return
        val next = transform(state.layerStack.ifEmpty { profile.layers })
        _state.update { it.copy(layerStack = next) }
        viewModelScope.launch { settingsRepository.setLayerStack(profile.key, next) }
    }

    companion object {
        fun factory(
            routeRepository: RouteRepository,
            settingsRepository: SettingsRepository,
            profileRepository: ProfileRepository,
            overlayRepository: OverlayRepository,
            cookieStore: CookieStore,
            trailProfileProvider: TrailProfileProvider,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MapViewModel(
                    routeRepository,
                    settingsRepository,
                    profileRepository,
                    overlayRepository,
                    cookieStore,
                    trailProfileProvider,
                )
            }
        }
    }
}
