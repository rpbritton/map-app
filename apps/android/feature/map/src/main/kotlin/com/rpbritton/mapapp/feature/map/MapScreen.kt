package com.rpbritton.mapapp.feature.map

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rpbritton.mapapp.core.data.location.LocationRepository
import com.rpbritton.mapapp.core.designsystem.components.toColorOrNull
import com.rpbritton.mapapp.core.map.AssetStyleSource
import com.rpbritton.mapapp.core.map.MapGeoJson
import com.rpbritton.mapapp.core.map.MapLibreView
import com.rpbritton.mapapp.core.map.MapRouteLine
import com.rpbritton.mapapp.core.map.MapStyleComposer
import com.rpbritton.mapapp.core.map.rememberMapController
import com.rpbritton.mapapp.core.model.DifficultyMapping
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TrailFeature
import com.rpbritton.mapapp.feature.map.layers.LayersSheetContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    viewModel: MapViewModel,
    tileBaseUrl: String,
    glyphBaseUrl: String,
    locationRepository: LocationRepository,
    focusRouteId: String?,
    onFocusConsumed: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var loginTarget by remember { mutableStateOf<ProviderLoginTarget?>(null) }

    val activeLogin = loginTarget
    if (activeLogin != null) {
        BackHandler { loginTarget = null }
        OverlayLoginScreen(
            providerName = activeLogin.providerName,
            url = activeLogin.url,
            cookieDomain = activeLogin.cookieDomain,
            onCancel = { loginTarget = null },
            onCaptured = { cookie ->
                viewModel.onSessionCaptured(
                    activeLogin.providerId,
                    activeLogin.cookieDomain.orEmpty(),
                    cookie,
                )
                loginTarget = null
            },
        )
        return
    }

    val catalog = state.catalog ?: return
    val controller = rememberMapController()
    var showLayers by remember { mutableStateOf(false) }
    var hasFittedOnce by rememberSaveable { mutableStateOf(false) }
    var cameraBounds by remember { mutableStateOf<GeoBounds?>(null) }
    var locationPermission by remember { mutableStateOf(hasLocationPermission(context)) }
    var askedLocationOnce by remember { mutableStateOf(false) }
    var centerWhenLocationArrives by remember { mutableStateOf(false) }
    val location by locationRepository.location.collectAsStateWithLifecycle()
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            hasLocationPermission(context)
        locationPermission = granted
        if (!granted) centerWhenLocationArrives = false
    }
    LaunchedEffect(Unit) {
        if (!locationPermission && !askedLocationOnce) {
            askedLocationOnce = true
            locationLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }
    LaunchedEffect(locationPermission) {
        if (locationPermission) locationRepository.start() else locationRepository.stop()
    }
    DisposableEffect(Unit) {
        onDispose { locationRepository.stop() }
    }

    val styleSource = remember { AssetStyleSource(context) }
    val profile = state.profile ?: catalog.default
    val layers = state.layerStack
    val routeUnion = remember(state.routes) { unionBounds(state.routes.map { it.bounds }) }
    val mapping = catalog.resolvedDifficultyMapping(
        preferenceKey = SportProfileCatalog.AUTO_MAPPING_KEY,
        center = cameraBounds?.center ?: routeUnion?.center,
    )
    val bottomPaddingDp = bottomContentPadding.value.toInt()
    val routeFitExtraDp = 240 + bottomPaddingDp
    val trailFitExtraDp = 300 + bottomPaddingDp
    val trailBounds = remember(state.selectedTrailProfile) {
        val points = state.selectedTrailProfile?.samples?.mapNotNull { sample ->
            val lat = sample.lat
            val lon = sample.lon
            if (lat != null && lon != null) LatLng(lat, lon) else null
        }.orEmpty()
        if (points.size >= 2) GeoBounds.of(points) else null
    }
    val styleJson = remember(profile.key, layers, mapping.key, tileBaseUrl, glyphBaseUrl) {
        MapStyleComposer.compose(
            source = styleSource,
            profile = profile,
            layers = layers,
            tileBaseUrl = tileBaseUrl,
            glyphBaseUrl = glyphBaseUrl,
            mapping = mapping,
        )
    }

    // The map is trail-first: show only the currently selected route (clear it with ×).
    LaunchedEffect(controller.styleGeneration, state.routes, state.tracks, state.selectedRouteId) {
        if (!controller.isStyleReady) return@LaunchedEffect
        val selectedId = state.selectedRouteId
        val route = if (selectedId == null) null else state.routes.firstOrNull { it.id == selectedId }
        val track = route?.let { state.tracks[it.id] }
        val lines = if (route != null && track != null) {
            listOf(
                MapRouteLine(
                    id = route.id,
                    name = route.name,
                    points = track.latLngs,
                    selected = true,
                    offline = route.isOffline,
                ),
            )
        } else {
            emptyList()
        }
        controller.setRoutes(MapGeoJson.routes(lines))
        controller.setWaypoints(MapGeoJson.waypoints(track?.waypoints.orEmpty()))
    }

    // First fit once all tracks are available; also when a new sport profile reloads the style.
    LaunchedEffect(controller.styleGeneration, state.tracks.size) {
        if (!controller.isStyleReady || state.tracks.isEmpty() || hasFittedOnce) return@LaunchedEffect
        val bounds = unionBounds(state.routes.map { it.bounds })
        if (bounds != null) {
            controller.fitBounds(bounds, paddingDp = 44, animate = false, bottomPaddingExtraDp = 90 + bottomPaddingDp)
            hasFittedOnce = true
        }
    }

    // Trail segments (rendered only when a segments layer is enabled and present in the style).
    LaunchedEffect(controller.styleGeneration, state.segments) {
        if (!controller.isStyleReady) return@LaunchedEffect
        controller.setSegments(MapGeoJson.segments(state.segments))
    }

    // Re-apply the selected trail highlight after a style reload (e.g. sport profile switch).
    LaunchedEffect(controller.styleGeneration, state.selectedTrailGeometry, state.selectedTrailColorHex) {
        if (!controller.isStyleReady) return@LaunchedEffect
        val geometry = state.selectedTrailGeometry
        if (geometry != null) {
            controller.setSelectedTrailGeometry(geometry, state.selectedTrailColorHex ?: "#148CF0")
        } else {
            controller.setSelectedTrailGeometry(null)
        }
    }

    // Elevation-profile scrub marker.
    LaunchedEffect(controller.styleGeneration, state.scrubLatLng) {
        if (controller.isStyleReady) controller.setScrubMarker(state.scrubLatLng)
    }

    // User location marker, kept in sync with the local LocationManager.
    LaunchedEffect(controller.styleGeneration, location) {
        if (controller.isStyleReady) controller.setUserLocation(location?.latLng)
    }
    LaunchedEffect(location, centerWhenLocationArrives) {
        val fix = location ?: return@LaunchedEffect
        if (centerWhenLocationArrives) {
            controller.centerOnLocation(fix.latLng)
            centerWhenLocationArrives = false
        }
    }

    // Focus request coming from the routes library.
    LaunchedEffect(focusRouteId, controller.styleGeneration, state.routes, state.tracks) {
        val focus = focusRouteId ?: return@LaunchedEffect
        if (!controller.isStyleReady) return@LaunchedEffect
        val route = state.routes.firstOrNull { it.id == focus } ?: return@LaunchedEffect
        viewModel.selectRoute(focus)
        controller.fitBounds(route.bounds, paddingDp = 44, animate = true, bottomPaddingExtraDp = routeFitExtraDp)
        onFocusConsumed()
    }

    val bearing = controller.bearing
    val isRotated = controller.isRotated
    val animatedBearing by animateFloatAsState(bearing, animationSpec = tween(220), label = "compass-bearing")
    val northColor by animateColorAsState(
        targetValue = if (isRotated) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = tween(240),
        label = "north-button",
    )
    val northContent by animateColorAsState(
        targetValue = if (isRotated) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(240),
        label = "north-button-content",
    )

    BackHandler(
        enabled = !showLayers && (
            state.selectedWaypoint != null || state.selectedTrail != null || state.selectedRoute != null
            ),
    ) {
        when {
            state.selectedWaypoint != null -> viewModel.selectWaypoint(null)
            state.selectedTrail != null -> viewModel.selectTrail(null)
            else -> viewModel.selectRoute(null)
        }
    }

    Box(Modifier.fillMaxSize()) {
        MapLibreView(
            styleJson = styleJson,
            modifier = Modifier.fillMaxSize(),
            controller = controller,
            gesturesEnabled = true,
            onCameraIdle = { bounds -> cameraBounds = bounds },
            onMapClick = { latLng ->
                val waypoint = controller.waypointIndexAt(latLng)?.let { index ->
                    state.selectedRouteId?.let { routeId ->
                        state.tracks[routeId]?.waypoints?.getOrNull(index)
                    }
                }
                if (waypoint != null) {
                    viewModel.selectWaypoint(waypoint)
                } else {
                    // Trails win over the route highlight when both overlap under the tap.
                    val trailHit = controller.trailAt(latLng)
                    if (trailHit != null) {
                        viewModel.selectTrail(
                            feature = trailHit.feature,
                            points = trailHit.points,
                            geometryJson = trailHit.geometryJson,
                            colorHex = trailColorHex(trailHit.feature, catalog, mapping),
                        )
                    } else {
                        val routeId = controller.routeIdAt(latLng)
                        when {
                            routeId != null -> viewModel.selectRoute(routeId)
                            state.selectedWaypoint != null -> viewModel.selectWaypoint(null)
                            state.selectedTrail != null -> viewModel.selectTrail(null)
                            else -> viewModel.selectRoute(null)
                        }
                    }
                }
            },
        )

        // Map controls: layers, north reset and my location. Tilt is gesture-only.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SmallFloatingActionButton(
                onClick = { showLayers = true },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Icon(Icons.Rounded.Layers, contentDescription = "Map layers")
            }
            SmallFloatingActionButton(
                onClick = { controller.resetNorth() },
                containerColor = northColor,
                contentColor = northContent,
            ) {
                CompassNeedle(
                    bearing = animatedBearing,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { rotationZ = -animatedBearing },
                    contentDescription = "Reset north (north up)",
                )
            }
            SmallFloatingActionButton(
                onClick = {
                    if (!locationPermission) {
                        locationLauncher.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    } else {
                        locationRepository.start()
                        val current = location
                        if (current != null) {
                            controller.centerOnLocation(current.latLng)
                        } else {
                            centerWhenLocationArrives = true
                        }
                    }
                },
                containerColor = if (location != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (location != null) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            ) {
                Icon(Icons.Rounded.MyLocation, contentDescription = "Show my location")
            }
        }

        // Attribution (MapLibre's own attribution button is disabled in favour of a quiet chip).
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = bottomContentPadding + 12.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Text(
                text = "© OpenStreetMap · Terrain DEM",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }

        // Overlay auth banner.
        if (state.anyAuthNeedsReconnect) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 62.dp, start = 16.dp, end = 16.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                onClick = { showLayers = true },
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Heatmap sign-in expired · Open layer settings", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Selected route, tapped-waypoint or tapped-trail card.
        val selected = state.selectedRoute
        val selectedTrail = state.selectedTrail
        val selectedWaypoint = state.selectedWaypoint
        AnimatedVisibility(
            visible = selected != null || selectedTrail != null || selectedWaypoint != null,
            enter = fadeIn(tween(220)) + slideInVertically(tween(320)) { it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(240)) { it / 4 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = bottomContentPadding + 12.dp),
        ) {
            if (selectedWaypoint != null) {
                WaypointCard(
                    waypoint = selectedWaypoint,
                    onClose = { viewModel.selectWaypoint(null) },
                )
            } else if (selectedTrail != null) {
                TrailCard(
                    trail = selectedTrail,
                    trailProfile = state.selectedTrailProfile,
                    profileLoading = state.selectedTrailProfileLoading,
                    accentColor = trailColorHex(selectedTrail, catalog, mapping).toColorOrNull()
                        ?: MaterialTheme.colorScheme.primary,
                    onScrub = { sample -> viewModel.setScrubLatLng(sample?.latLng) },
                    onFit = {
                        trailBounds?.let {
                            controller.fitBounds(it, paddingDp = 44, animate = true, bottomPaddingExtraDp = trailFitExtraDp)
                        }
                    },
                    canFit = trailBounds != null,
                    onClose = { viewModel.selectTrail(null) },
                )
            } else if (selected != null) {
                RouteSummaryCard(
                    route = selected,
                    waypoints = state.tracks[selected.id]?.waypoints.orEmpty(),
                    onFit = {
                        controller.fitBounds(selected.bounds, paddingDp = 44, animate = true, bottomPaddingExtraDp = routeFitExtraDp)
                    },
                    onClose = { viewModel.selectRoute(null) },
                    onScrub = { sample -> viewModel.setScrubLatLng(sample?.latLng) },
                )
            }
        }
    }

    if (showLayers) {
        ModalBottomSheet(
            onDismissRequest = { showLayers = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            LayersSheetContent(
                state = state,
                catalog = catalog,
                selectedProfile = profile,
                layers = layers,
                offlineBufferKm = state.settings.settingsFor(profile.key).offlineBufferKm,
                onSportProfile = viewModel::setActiveProfile,
                onOfflineBuffer = viewModel::setOfflineBufferKm,
                onToggleLayer = viewModel::setLayerEnabled,
                onMoveLayer = viewModel::moveLayer,
                onDuplicateLayer = viewModel::duplicateLayer,
                onDeleteLayer = viewModel::deleteLayer,
                onRenameLayer = viewModel::renameLayer,
                onUpdateLayerConfig = viewModel::updateLayerConfig,
                onAddLayer = viewModel::addLayer,
                onLogin = { target ->
                    showLayers = false
                    loginTarget = target
                },
                onClearSession = viewModel::clearSession,
            )
        }
    }
}

@Composable
private fun CompassNeedle(
    bearing: Float,
    modifier: Modifier = Modifier,
    contentDescription: String,
) {
    val needleColor = MaterialTheme.colorScheme.onSurface
    val ringColor = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier = modifier.semantics { this.contentDescription = contentDescription }) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension / 2f
        drawCircle(
            color = ringColor.copy(alpha = 0.35f),
            radius = r - 1.2.dp.toPx(),
            center = Offset(cx, cy),
            style = Stroke(width = 1.3.dp.toPx()),
        )
        val north = Path().apply {
            moveTo(cx, cy - r * 0.80f)
            lineTo(cx + r * 0.30f, cy + r * 0.10f)
            lineTo(cx, cy - r * 0.04f)
            lineTo(cx - r * 0.30f, cy + r * 0.10f)
            close()
        }
        val south = Path().apply {
            moveTo(cx, cy + r * 0.80f)
            lineTo(cx + r * 0.30f, cy - r * 0.10f)
            lineTo(cx, cy + r * 0.04f)
            lineTo(cx - r * 0.30f, cy - r * 0.10f)
            close()
        }
        drawPath(south, color = needleColor.copy(alpha = 0.35f))
        drawPath(north, color = needleColor)
    }
}

private fun unionBounds(bounds: List<GeoBounds>): GeoBounds? =
    bounds.reduceOrNull { acc, b -> acc.union(b) }

private fun hasLocationPermission(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun trailColorHex(
    trail: TrailFeature,
    profiles: SportProfileCatalog,
    mapping: DifficultyMapping,
): String {
    if (trail.trailClass == "track") return "#854E85"
    return trail.difficultyBadges(profiles, mapping).firstOrNull()?.colorHex ?: "#9AA3AA"
}
