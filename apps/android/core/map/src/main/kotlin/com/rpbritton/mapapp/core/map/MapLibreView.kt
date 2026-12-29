package com.rpbritton.mapapp.core.map

import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.MapCameraState
import com.rpbritton.mapapp.core.model.TrailFeature
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng as MapLibreLatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.double

/** A tapped vector trail with the geometry used to draw the selection highlight. */
data class MapTrailHit(
    val feature: TrailFeature,
    val geometryJson: String?,
    val points: List<LatLng>,
)

/** A tapped rendered POI marker from an enabled POI layer. */
data class MapPoiHit(
    val name: String?,
    val category: String?,
)

/**
 * Imperative bridge to the MapLibre map, shared by features so screens never touch MapLibre
 * directly. All style-dependent work is keyed on [styleGeneration], which increments after every
 * style (re)load.
 */
class MapController {
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var styleRequest = 0
    private var hillshadeSettings = HillshadeSettings()
    var maxTilt: Float = MapCamera.MAX_TILT.toFloat()
        internal set

    var density: Float = 1f
        internal set
    var styleGeneration by mutableIntStateOf(0)
        private set

    /** Camera bearing in degrees; rounded to 1° so continuous gestures do not thrash Compose. */
    var bearing by mutableFloatStateOf(0f)
        private set

    /** Camera tilt in degrees; rounded to 1°. */
    var tilt by mutableFloatStateOf(0f)
        private set

    val isRotated: Boolean get() = MapCamera.isRotated(bearing)

    val isStyleReady: Boolean get() = style != null

    internal fun bindMap(m: MapLibreMap) {
        map = m
    }

    internal fun unbindMap() {
        map = null
        styleRequest++
    }

    internal fun beginStyleLoad(): Int {
        style = null
        styleGeneration++
        styleRequest++
        return styleRequest
    }

    internal fun bindStyle(request: Int, s: Style, styleJson: String) {
        if (request != styleRequest || map == null) return
        style = s
        hillshadeSettings = parseHillshadeSettings(styleJson)
        for ((name, bitmap) in MapIcons.forStyle(styleJson)) {
            runCatching { s.addImage(name, bitmap) }
        }
        applyHillshadeForTilt(tilt)
        styleGeneration++
    }

    internal fun unbindStyle() {
        style = null
        styleRequest++
        styleGeneration++
    }

    /** Keeps the compass UI and tilt-scaled hillshade in sync with camera moves. */
    internal fun onCameraPosition(position: CameraPosition) {
        val newBearing = MapCamera.normalizeBearing(position.bearing).roundToInt().toFloat().let {
            if (it == 0f || it == -0f) 0f else if (it <= -180f) 180f else it
        }
        val newTilt = position.tilt.toFloat().roundToInt().toFloat()
        if (bearing != newBearing) bearing = newBearing
        if (tilt != newTilt) {
            tilt = newTilt
            applyHillshadeForTilt(newTilt)
        }
    }

    /** Stronger relief when tilted helps the perspective read despite no DEM mesh. */
    private fun applyHillshadeForTilt(currentTilt: Float) {
        runCatching {
            val id = style?.layers?.firstOrNull { it.id.endsWith("-hillshade") }?.id ?: return
            val layer = style?.getLayerAs<HillshadeLayer>(id) ?: return
            layer.setProperties(
                PropertyFactory.hillshadeExaggeration(
                    MapCamera.hillshadeExaggeration(currentTilt, hillshadeSettings),
                ),
            )
        }
    }

    private fun parseHillshadeSettings(styleJson: String): HillshadeSettings = runCatching {
        val meta = Json.parseToJsonElement(styleJson).jsonObject["metadata"]?.jsonObject
            ?.get("map-app:hillshade")?.jsonObject ?: return HillshadeSettings()
        HillshadeSettings(
            flat = meta["flat"]?.jsonPrimitive?.double?.toFloat() ?: MapCamera.HILLSHADE_FLAT,
            tilted = meta["tilted"]?.jsonPrimitive?.double?.toFloat() ?: MapCamera.HILLSHADE_TILTED,
            referenceTilt = meta["reference_tilt"]?.jsonPrimitive?.double?.toFloat()
                ?: MapCamera.REFERENCE_TILT.toFloat(),
        )
    }.getOrDefault(HillshadeSettings())

    /**
     * Style operations are best-effort: MapLibre throws if a Style object becomes stale while a
     * newer style is loading, which can happen transiently during recomposition/navigation.
     */
    fun setRoutes(geoJson: String) {
        runCatching { style?.getSourceAs<GeoJsonSource>("routes")?.setGeoJson(geoJson) }
    }

    fun setSegments(geoJson: String) {
        runCatching { style?.getSourceAs<GeoJsonSource>("segments")?.setGeoJson(geoJson) }
    }

    /** Waypoints of the selected route (empty collection hides them). */
    fun setWaypoints(geoJson: String) {
        runCatching { style?.getSourceAs<GeoJsonSource>("waypoints")?.setGeoJson(geoJson) }
    }

    /** Highlights a tapped trail geometry with its difficulty colour (null clears the highlight). */
    fun setSelectedTrailGeometry(geometryJson: String?, colorHex: String) {
        val data = MapGeoJson.selectedTrail(geometryJson, colorHex)
        runCatching { style?.getSourceAs<GeoJsonSource>("selected-trail")?.setGeoJson(data) }
    }

    /** Marker on the route/trail at the currently scrubbed elevation-profile position. */
    fun setScrubMarker(latLng: LatLng?) {
        runCatching { style?.getSourceAs<GeoJsonSource>("scrub-marker")?.setGeoJson(MapGeoJson.point(latLng)) }
    }

    /** User's current location marker (null hides it). */
    fun setUserLocation(latLng: LatLng?) {
        runCatching { style?.getSourceAs<GeoJsonSource>("user-location")?.setGeoJson(MapGeoJson.point(latLng)) }
    }

    /** Centers on the user's location at a useful trail zoom without changing bearing/tilt. */
    fun centerOnLocation(latLng: LatLng, zoom: Double = 14.0, animate: Boolean = true) {
        val m = map ?: return
        val update = CameraUpdateFactory.newLatLngZoom(MapLibreLatLng(latLng.lat, latLng.lon), zoom)
        if (animate) m.animateCamera(update, 600) else m.moveCamera(update)
    }

    fun setLayerVisible(layerId: String, visible: Boolean) {
        runCatching {
            val layer = style?.getLayer(layerId) ?: return@runCatching
            layer.setProperties(PropertyFactory.visibility(if (visible) Property.VISIBLE else Property.NONE))
        }
    }

    fun applyLayerStates(states: Map<String, Boolean>) {
        for ((layerId, visible) in states) setLayerVisible(layerId, visible)
    }

    /** Fits [bounds] with symmetric padding in dp, preserving bearing and tilt. */
    fun fitBounds(bounds: GeoBounds, paddingDp: Int = 48, animate: Boolean = true, bottomPaddingExtraDp: Int = 0) {
        val m = map ?: return
        runCatching { fitBoundsInternal(m, bounds, paddingDp, animate, bottomPaddingExtraDp) }
    }

    private fun fitBoundsInternal(m: MapLibreMap, bounds: GeoBounds, paddingDp: Int, animate: Boolean, bottomPaddingExtraDp: Int) {
        val latLngBounds = LatLngBounds.Builder()
            .include(MapLibreLatLng(bounds.north, bounds.west))
            .include(MapLibreLatLng(bounds.south, bounds.east))
            .build()
        val pad = (paddingDp * density).toInt()
        val bottomExtra = (bottomPaddingExtraDp * density).toInt()
        val update = CameraUpdateFactory.newLatLngBounds(latLngBounds, pad, pad, pad, pad + bottomExtra)
        if (animate) m.animateCamera(update, 650) else m.moveCamera(update)
    }

    /** Current camera target/zoom/bearing/tilt, for persisting the map view. */
    fun currentCamera(): MapCameraState? {
        val m = map ?: return null
        val position = runCatching { m.cameraPosition }.getOrNull() ?: return null
        val target = position.target ?: return null
        return MapCameraState(
            latitude = target.latitude,
            longitude = target.longitude,
            zoom = position.zoom,
            bearing = position.bearing.toFloat(),
            tilt = position.tilt.toFloat(),
        )
    }

    /** Restores a previously persisted camera position without animation. */
    fun restoreCamera(state: MapCameraState) {
        val m = map ?: return
        val position = CameraPosition.Builder()
            .target(MapLibreLatLng(state.latitude, state.longitude))
            .zoom(state.zoom)
            .bearing(state.bearing.toDouble())
            .tilt(state.tilt.coerceIn(0f, maxTilt.coerceAtLeast(0f)).toDouble())
            .build()
        runCatching { m.moveCamera(CameraUpdateFactory.newCameraPosition(position)) }
    }

    /** Resets bearing to north-up while keeping target, zoom and tilt intact. */
    fun resetNorth(animate: Boolean = true) {
        val m = map ?: return
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder(m.cameraPosition).bearing(0.0).build(),
        )
        if (animate) m.animateCamera(update, 450) else m.moveCamera(update)
    }

    /** Returns a tilted map to a flat 2D view, preserving target, zoom and bearing. */
    fun resetTilt(animate: Boolean = true) {
        val m = map ?: return
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder(m.cameraPosition).tilt(0.0).build(),
        )
        if (animate) m.animateCamera(update, 450) else m.moveCamera(update)
    }

    /** Index of the rendered GPX waypoint pin under [latLng], or null. */
    fun waypointIndexAt(latLng: LatLng): Int? {
        val m = map ?: return null
        // Pins extend upward from their anchor point; widen the hit rect to cover the pin body.
        val rect = tapRect(m, latLng, radiusDp = 16f, topExtraDp = 22f) ?: return null
        val features = runCatching { m.queryRenderedFeatures(rect, MapLayerIds.WAYPOINT_MARKER) }.getOrDefault(emptyList())
        return features.firstNotNullOfOrNull { it.getNumberProperty("index")?.toInt() }
    }

    /** The route id of a rendered route line under [latLng], or null. */
    fun routeIdAt(latLng: LatLng): String? {
        val m = map ?: return null
        val rect = tapRect(m, latLng) ?: return null
        val features = runCatching { m.queryRenderedFeatures(rect, MapLayerIds.ROUTE_LINE) }.getOrDefault(emptyList())
        return features.firstNotNullOfOrNull { it.getStringProperty("id") }
    }

    /** The rendered POI marker or label under [latLng], preferring labels with a name. */
    fun poiAt(latLng: LatLng): MapPoiHit? {
        val m = map ?: return null
        val rect = tapRect(m, latLng, radiusDp = 14f) ?: return null
        val layerIds = style?.layers.orEmpty()
            .map { it.id }
            .filter { id ->
                id.endsWith("-poi-markers") || id.endsWith("-water-markers") ||
                    id.endsWith("-poi-labels") || id.endsWith("-water-labels")
            }
        for (layerId in layerIds.asReversed()) {
            val features = runCatching { m.queryRenderedFeatures(rect, layerId) }.getOrDefault(emptyList())
            if (features.isEmpty()) continue
            val feature = features.firstOrNull { !it.getStringProperty("name").isNullOrBlank() } ?: features.first()
            return MapPoiHit(
                name = feature.getStringProperty("name")?.takeIf { it.isNotBlank() },
                category = (feature.getStringProperty("subclass") ?: feature.getStringProperty("class"))
                    ?.takeIf { it.isNotBlank() },
            )
        }
        return null
    }

    /** The rendered vector trail under [latLng], preferring named trails when lines overlap. */
    fun trailAt(latLng: LatLng): MapTrailHit? {
        val m = map ?: return null
        val rect = tapRect(m, latLng) ?: return null
        val trailLayerIds = style?.layers.orEmpty()
            .map { it.id }
            .filter { it.endsWith("-trail-line") }
        val hitFeatures = buildList {
            for (layerId in trailLayerIds.asReversed()) {
                val layerFeatures = runCatching { m.queryRenderedFeatures(rect, layerId) }.getOrDefault(emptyList())
                if (layerFeatures.isNotEmpty()) {
                    addAll(layerFeatures)
                    break
                }
            }
        }
        if (hitFeatures.isEmpty()) return null
        val feature = hitFeatures.firstOrNull { !it.getStringProperty("name").isNullOrBlank() } ?: hitFeatures.first()
        val featureClass = feature.getStringProperty("highway")
        val trail = TrailFeature(
            name = feature.getStringProperty("name")?.takeIf { it.isNotBlank() },
            trailClass = featureClass,
            surface = feature.getStringProperty("surface"),
            mtbScale = (feature.getStringProperty("mtb:scale") ?: feature.getNumberProperty("mtb:scale")?.toString())
                ?.toIntOrNull(),
            imba = (feature.getStringProperty("mtb:scale:imba") ?: feature.getNumberProperty("mtb:scale:imba")?.toString())
                ?.toIntOrNull(),
            sac = feature.getStringProperty("sac_scale"),
            oneway = parseOneway(feature.getStringProperty("oneway") ?: feature.getNumberProperty("oneway")?.toString()),
            incline = feature.getStringProperty("incline"),
            visibility = feature.getStringProperty("trail_visibility"),
        )
        val featureGeometry = feature.geometry()?.toJson()
        val selectedComponents = TrailGeometryStitcher.parseComponents(featureGeometry)
        val tappedPoints = TrailGeometryStitcher.nearestComponent(selectedComponents, latLng)
        val source = style?.getSourceAs<VectorSource>("trails")
        // Sourdough `highways` carries names and difficulty tags directly; stitch same-name/class
        // pieces (or endpoint-connected unnamed pieces) to cover tile-clipped ways.
        val related = runCatching {
            source?.querySourceFeatures(arrayOf("highways"), null)
                .orEmpty()
                .filter { candidate ->
                    TrailGeometryStitcher.isRelated(
                        selectedOsmId = null,
                        selectedName = trail.name,
                        selectedClass = featureClass,
                        candidateOsmId = null,
                        candidateName = candidate.getStringProperty("name"),
                        candidateClass = candidate.getStringProperty("highway"),
                    )
                }
                .flatMap { candidate -> TrailGeometryStitcher.parseComponents(candidate.geometry()?.toJson()) }
        }.getOrDefault(emptyList()) + selectedComponents
        val points = if (tappedPoints.size >= 2) {
            TrailGeometryStitcher.stitch(tappedPoints, related)
        } else {
            tappedPoints
        }
        val mergedGeometry = if (points.size >= 2) MapGeoJson.lineString(points) ?: featureGeometry else featureGeometry
        return MapTrailHit(trail, mergedGeometry, points)
    }

    private fun parseOneway(raw: String?): Int? = when (raw?.trim()?.lowercase()) {
        "yes", "true", "1" -> 1
        "-1" -> -1
        "no", "false", "0" -> 0
        else -> raw?.trim()?.toIntOrNull()
    }

    private fun tapRect(m: MapLibreMap, latLng: LatLng, radiusDp: Float = 14f, topExtraDp: Float = 0f): RectF? {
        val point: PointF = runCatching {
            m.projection.toScreenLocation(MapLibreLatLng(latLng.lat, latLng.lon))
        }.getOrNull() ?: return null
        // ~14dp touch target: thin trail lines are otherwise hard to hit precisely.
        val radius = (radiusDp * density).coerceAtLeast(8f)
        val top = radius + (topExtraDp * density)
        return RectF(point.x - radius, point.y - top, point.x + radius, point.y + radius)
    }

    fun visibleBounds(): GeoBounds? {
        val m = map ?: return null
        val lb = runCatching { m.projection.visibleRegion.latLngBounds }.getOrNull() ?: return null
        return GeoBounds(lb.latitudeSouth, lb.longitudeWest, lb.latitudeNorth, lb.longitudeEast)
    }
}

@Composable
fun rememberMapController(): MapController = remember { MapController() }

/**
 * Compose wrapper around MapLibre's [MapView]. The style is (re)applied whenever [styleJson]
 * changes; gesture/click/camera callbacks are always the latest lambdas. Two-finger rotate and
 * tilt gestures are enabled, with a custom compass overlay driven by [MapController].
 */
@Composable
fun MapLibreView(
    styleJson: String,
    modifier: Modifier = Modifier,
    controller: MapController = rememberMapController(),
    gesturesEnabled: Boolean = true,
    maxTilt: Float = MapCamera.MAX_TILT.toFloat(),
    onMapClick: (LatLng) -> Unit = {},
    onCameraIdle: (GeoBounds) -> Unit = {},
    onCameraState: (MapCameraState) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    SideEffect { controller.density = density }
    SideEffect { controller.maxTilt = maxTilt }

    val clickState = rememberUpdatedState(onMapClick)
    val cameraState = rememberUpdatedState(onCameraIdle)
    val cameraPositionState = rememberUpdatedState(onCameraState)
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val view = mapViewRef
            when (event) {
                Lifecycle.Event.ON_START -> view?.onStart()
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                Lifecycle.Event.ON_STOP -> view?.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.unbindStyle()
            controller.unbindMap()
            mapViewRef?.let { view ->
                runCatching {
                    view.onPause()
                    view.onStop()
                    view.onDestroy()
                }
            }
            mapViewRef = null
            mapRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).also { view ->
                view.onCreate(null)
                view.onStart()
                view.onResume()
                mapViewRef = view
                view.getMapAsync { map ->
                    mapRef = map
                    controller.bindMap(map)
                    map.uiSettings.setAttributionEnabled(false)
                    map.uiSettings.setLogoEnabled(false)
                    map.uiSettings.setCompassEnabled(false)
                    applyGestures(map, gesturesEnabled)
                    map.setMinZoomPreference(MIN_ZOOM)
                    map.setMaxZoomPreference(MAX_ZOOM)
                    map.setMaxPitchPreference(maxTilt.toDouble())
                    controller.onCameraPosition(map.cameraPosition)
                    map.addOnCameraMoveListener {
                        controller.onCameraPosition(map.cameraPosition)
                    }
                    map.addOnMapClickListener { latLng ->
                        clickState.value(LatLng(latLng.latitude, latLng.longitude))
                        true
                    }
                    map.addOnCameraIdleListener {
                        controller.onCameraPosition(map.cameraPosition)
                        controller.visibleBounds()?.let { cameraState.value(it) }
                        controller.currentCamera()?.let { cameraPositionState.value(it) }
                    }
                }
            }
        },
    )

    LaunchedEffect(mapRef, styleJson) {
        val map = mapRef ?: return@LaunchedEffect
        val request = controller.beginStyleLoad()
        map.setStyle(Style.Builder().fromJson(styleJson)) { loaded ->
            controller.bindStyle(request, loaded, styleJson)
        }
    }

    LaunchedEffect(mapRef, gesturesEnabled) {
        mapRef?.let { applyGestures(it, gesturesEnabled) }
    }
}

/** Explicit gesture configuration: two-finger rotate and tilt stay available with gestures on. */
private fun applyGestures(map: MapLibreMap, enabled: Boolean) {
    map.uiSettings.setAllGesturesEnabled(enabled)
    if (enabled) {
        map.uiSettings.setRotateGesturesEnabled(true)
        map.uiSettings.setTiltGesturesEnabled(true)
        map.uiSettings.setZoomGesturesEnabled(true)
        map.uiSettings.setScrollGesturesEnabled(true)
        map.uiSettings.setDoubleTapGesturesEnabled(true)
    }
}

private const val MIN_ZOOM = 8.0
/**
 * Every configured vector/raster source ends at z15 (OpenFreeMap z14, trails z15, raster layers
 * z15). MapLibre overzooms those tiles up to this limit; beyond it some layers (especially
 * raster overlays) disappear instead of overzooming, so keep the camera at the source ceiling.
 */
private const val MAX_ZOOM = 15.0
