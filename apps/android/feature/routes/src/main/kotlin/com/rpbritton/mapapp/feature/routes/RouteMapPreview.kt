package com.rpbritton.mapapp.feature.routes

import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.toColorOrNull
import com.rpbritton.mapapp.core.map.MapGeoJson
import com.rpbritton.mapapp.core.map.MapRouteLine
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.MapThemeConfig
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.maplibre.android.geometry.LatLng as MapLibreLatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.snapshotter.MapSnapshotter
import kotlin.coroutines.resume

private const val PREVIEW_WIDTH = 960
private const val PREVIEW_HEIGHT = 420
private const val PREVIEW_ROUTE_SOURCE = "preview-route"

/** Byte-bounded in-memory cache so scrolling the Routes list does not rerender map snapshots. */
private object RoutePreviewCache {
    private val cache = object : LruCache<PreviewKey, Bitmap>(12 * 1024) {
        override fun sizeOf(key: PreviewKey, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun get(key: PreviewKey): Bitmap? = cache.get(key)

    fun put(key: PreviewKey, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }
}

private data class PreviewKey(
    val routeId: String,
    val bounds: GeoBounds,
    val pointsHash: Int,
    val styleHash: Int,
    val routeStyleHash: Int,
)

/**
 * A real MapLibre map snapshot of the route's corridor with the GPX outline drawn on top.
 * Falls back to a lightweight cartographic outline while the snapshot loads or if it fails.
 */
@Composable
fun RouteMapPreview(
    route: Route,
    track: GpxTrack?,
    styleJson: String,
    theme: MapThemeConfig,
    routeConfig: RouteLayerConfig,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val points = remember(track) { track?.latLngs.orEmpty() }
    val cacheKey = remember(route.id, route.bounds, points, styleJson, theme, routeConfig) {
        PreviewKey(
            route.id,
            route.bounds,
            points.hashCode(),
            styleJson.hashCode(),
            (theme.hashCode() * 31 + routeConfig.hashCode()),
        )
    }
    var bitmap by remember(cacheKey) { mutableStateOf(RoutePreviewCache.get(cacheKey)) }

    LaunchedEffect(cacheKey) {
        if (bitmap != null || points.size < 2) return@LaunchedEffect
        val previewStyle = withPreviewRoute(styleJson, points, theme, routeConfig)
        val bounds = LatLngBounds.Builder()
            .include(MapLibreLatLng(route.bounds.north, route.bounds.west))
            .include(MapLibreLatLng(route.bounds.south, route.bounds.east))
            .build()
        val options = MapSnapshotter.Options(PREVIEW_WIDTH, PREVIEW_HEIGHT)
            .withStyleJson(previewStyle)
            .withRegion(bounds)
            .withPadding(28, 28, 28, 28)
            .withPixelRatio(1f)
            .withLogo(false)
            .withAttribution(false)
        val result = suspendCancellableCoroutine<Bitmap?> { continuation ->
            val snapshotter = MapSnapshotter(context, options)
            continuation.invokeOnCancellation {
                runCatching { snapshotter.cancel() }
            }
            snapshotter.start(
                { snapshot ->
                    val snapped = snapshot.bitmap
                    if (snapped != null) RoutePreviewCache.put(cacheKey, snapped)
                    if (continuation.isActive) continuation.resume(snapped)
                },
                { error ->
                    Log.w("map-app", "Route preview snapshot failed: $error")
                    if (continuation.isActive) continuation.resume(null)
                },
            )
        }
        bitmap = result
    }

    Box(
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .background(theme.previewBackgroundColor.toColorOrNull() ?: Color(0xFFE9F0E5)),
    ) {
        val snapped = bitmap
        if (snapped != null) {
            Image(
                bitmap = snapped.asImageBitmap(),
                contentDescription = "Map preview of ${route.name}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            RouteOutlineFallback(points = points, theme = theme, routeConfig = routeConfig, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Injects the route's GeoJSON source and configured preview line layers into the composed style JSON. */
private fun withPreviewRoute(
    styleJson: String,
    points: List<LatLng>,
    theme: MapThemeConfig,
    routeConfig: RouteLayerConfig,
): String {
    val root = Json.parseToJsonElement(styleJson).jsonObject
    val routeCollection = Json.parseToJsonElement(
        MapGeoJson.routes(
            listOf(
                MapRouteLine(
                    id = "preview-route",
                    name = "Route",
                    points = points,
                    selected = true,
                ),
            ),
        ),
    ).jsonObject
    val sources = buildJsonObject {
        root["sources"]?.jsonObject?.forEach { (key, value) -> put(key, value) }
        put(
            PREVIEW_ROUTE_SOURCE,
            buildJsonObject {
                put("type", "geojson")
                put("data", routeCollection)
            },
        )
    }
    val layers = buildJsonArray {
        root["layers"]?.jsonArray?.forEach { add(it) }
        add(
            buildJsonObject {
                put("id", "preview-route-casing")
                put("type", "line")
                put("source", PREVIEW_ROUTE_SOURCE)
                put(
                    "layout",
                    buildJsonObject {
                        put("line-cap", "round")
                        put("line-join", "round")
                    },
                )
                put(
                    "paint",
                    buildJsonObject {
                        put("line-color", routeConfig.casingColor)
                        put("line-width", routeConfig.casingWidth)
                        put("line-opacity", routeConfig.casingOpacity)
                    },
                )
            },
        )
        add(
            buildJsonObject {
                put("id", "preview-route-line")
                put("type", "line")
                put("source", PREVIEW_ROUTE_SOURCE)
                put(
                    "layout",
                    buildJsonObject {
                        put("line-cap", "round")
                        put("line-join", "round")
                    },
                )
                put(
                    "paint",
                    buildJsonObject {
                        put("line-color", routeConfig.color)
                        put("line-width", routeConfig.previewWidth * routeConfig.widthScale)
                        put("line-opacity", routeConfig.opacity)
                    },
                )
            },
        )
    }
    return buildJsonObject {
        root.forEach { (key, value) ->
            when (key) {
                "sources" -> put("sources", sources)
                "layers" -> put("layers", layers)
                else -> put(key, value)
            }
        }
    }.toString()
}

/** Instant fallback: paper-like map card with the GPX polyline and start/end dots. */
@Composable
private fun RouteOutlineFallback(
    points: List<LatLng>,
    theme: MapThemeConfig,
    routeConfig: RouteLayerConfig,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        drawRect(theme.previewBackgroundColor.toColorOrNull() ?: Color(0xFFE9F0E5))
        val w = size.width
        val h = size.height
        // Soft cartographic contour bands so the card reads as a map even before the snapshot.
        val contourColor = theme.previewContourColor.toColorOrNull() ?: Color(0xFFD6E2D1)
        for (i in 1..4) {
            val y = h * (0.18f + i * 0.17f)
            drawLine(contourColor, Offset(0f, y), Offset(w, y - 14f * i), strokeWidth = 1.2.dp.toPx())
        }
        if (points.size < 2) return@Canvas
        val bounds = GeoBounds.of(points)
        val latSpan = max(1e-6, bounds.north - bounds.south)
        val lonSpan = max(1e-6, (bounds.east - bounds.west) * cos(Math.toRadians(bounds.center.lat)))
        val pad = 22.dp.toPx()
        val usableW = (w - 2 * pad).coerceAtLeast(1f)
        val usableH = (h - 2 * pad).coerceAtLeast(1f)
        val scale = min(usableW / lonSpan.toFloat(), usableH / latSpan.toFloat())
        fun project(p: LatLng): Offset {
            val lon = (p.lon - bounds.west) * cos(Math.toRadians(bounds.center.lat))
            val x = pad + (lon.toFloat() * scale) + (usableW - lonSpan.toFloat() * scale) / 2f
            val y = pad + ((bounds.north - p.lat).toFloat() * scale) + (usableH - latSpan.toFloat() * scale) / 2f
            return Offset(x, y)
        }
        val path = Path().apply {
            val first = project(points.first())
            moveTo(first.x, first.y)
            for (i in 1 until points.size) {
                val p = project(points[i])
                lineTo(p.x, p.y)
            }
        }
        drawPath(
            path,
            routeConfig.casingColor.toColorOrNull() ?: Color.White,
            style = Stroke(width = routeConfig.casingWidth.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path,
            routeConfig.color.toColorOrNull() ?: Color(0xFFFFB300),
            style = Stroke(
                width = (routeConfig.previewWidth * routeConfig.widthScale).dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
        val start = project(points.first())
        val end = project(points.last())
        drawCircle(Color.White, radius = 5.5.dp.toPx(), center = start)
        drawCircle(theme.routeStartColor.toColorOrNull() ?: Color(0xFF2E6B3E), radius = 3.5.dp.toPx(), center = start)
        drawCircle(Color.White, radius = 5.5.dp.toPx(), center = end)
        drawCircle(theme.routeEndColor.toColorOrNull() ?: Color(0xFFB25A1C), radius = 3.5.dp.toPx(), center = end)
    }
}
