package com.rpbritton.mapapp.core.designsystem.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.theme.OverlineStyle
import com.rpbritton.mapapp.core.model.DistanceUnits
import com.rpbritton.mapapp.core.model.ElevationMarker
import com.rpbritton.mapapp.core.model.ElevationProfile
import com.rpbritton.mapapp.core.model.ElevationSample
import com.rpbritton.mapapp.core.model.RouteFormat
import com.rpbritton.mapapp.core.model.SportProfile

/** Parses `#RRGGBB` colors from the shared legend/style spec. */
fun String.toColorOrNull(): Color? = runCatching {
    val hex = removePrefix("#")
    if (hex.length != 6) return@runCatching null
    Color(0xFF000000 or hex.toLong(16))
}.getOrNull()

@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), content = actions)
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Box(Modifier.padding(contentPadding)) { content() }
    }
}

@Composable
fun StatTile(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = label.uppercase(),
                style = OverlineStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
fun StatusChip(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Full elevation chart; [visibleStartM]..[visibleEndM] is the zoomed viewport. */
@Composable
fun ElevationProfileChart(
    samples: List<ElevationSample>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    selectedDistanceM: Double? = null,
    visibleStartM: Double = samples.firstOrNull()?.distanceM ?: 0.0,
    visibleEndM: Double = samples.lastOrNull()?.distanceM ?: 1.0,
    waypointMarkers: List<ElevationMarker> = emptyList(),
    waypointColor: Color,
    waypointStrokeColor: Color,
) {
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
    val scrubLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val visible = remember(samples, visibleStartM, visibleEndM) {
        ElevationProfile.visibleSamples(samples, visibleStartM, visibleEndM)
    }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (i in 0..3) {
            val y = h * i / 3f
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
        }
        for (i in 1..5) {
            val x = w * i / 6f
            drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
        }
        if (visible.size < 2) return@Canvas
        val span = (visibleEndM - visibleStartM).coerceAtLeast(1e-9)
        val minEle = visible.minOf { it.eleM }
        val maxEle = visible.maxOf { it.eleM }
        val pad = (maxEle - minEle).coerceAtLeast(1.0) * 0.08
        val lo = minEle - pad
        val hi = maxEle + pad
        fun xOf(distanceM: Double): Float = ((distanceM - visibleStartM) / span * w).toFloat().coerceIn(0f, w)
        fun yOf(eleM: Double): Float = (h - ((eleM - lo) / (hi - lo) * h)).toFloat()
        val path = Path()
        visible.forEachIndexed { i, s ->
            val x = xOf(s.distanceM)
            val y = yOf(s.eleM)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val fill = Path().apply {
            addPath(path)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.42f), lineColor.copy(alpha = 0.03f))))
        drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val high = visible.maxByOrNull { it.eleM }!!
        drawCircle(lineColor, radius = 4.dp.toPx(), center = Offset(xOf(high.distanceM), yOf(high.eleM)))
        drawCircle(Color.White, radius = 2.dp.toPx(), center = Offset(xOf(high.distanceM), yOf(high.eleM)))
        val selected = selectedDistanceM?.let { ElevationProfile.sampleAt(samples, it) }
            ?.takeIf { it.distanceM in visibleStartM..visibleEndM }
        if (selected != null) {
            val sx = xOf(selected.distanceM)
            val sy = yOf(selected.eleM)
            drawLine(scrubLineColor, Offset(sx, 0f), Offset(sx, h), strokeWidth = 1.5.dp.toPx())
            drawCircle(lineColor, radius = 5.5.dp.toPx(), center = Offset(sx, sy))
            drawCircle(Color.White, radius = 2.6.dp.toPx(), center = Offset(sx, sy))
        }
        // Waypoint pins sit with their tip on the profile line.
        val pinFill = waypointColor
        val pinStroke = waypointStrokeColor
        val pinRadius = 4.0.dp.toPx()
        for (marker in waypointMarkers) {
            if (marker.distanceM !in visibleStartM..visibleEndM) continue
            val x = xOf(marker.distanceM)
            val tipY = yOf(marker.eleM)
            val headCenter = Offset(x, tipY - pinRadius * 1.55f)
            val triangle = Path().apply {
                moveTo(x, tipY)
                lineTo(x - pinRadius * 0.72f, tipY - pinRadius * 1.15f)
                lineTo(x + pinRadius * 0.72f, tipY - pinRadius * 1.15f)
                close()
            }
            drawPath(triangle, pinStroke)
            drawCircle(pinStroke, radius = pinRadius + 1.0.dp.toPx(), center = headCenter)
            drawPath(triangle, pinFill)
            drawCircle(pinFill, radius = pinRadius, center = headCenter)
            drawCircle(Color.White, radius = pinRadius * 0.34f, center = headCenter)
        }
    }
}

/**
 * Scrubbable elevation chart with pinch zoom and pan for fine-grained navigation detail.
 * One finger on the chart scrubs; two fingers pinch/pan the visible range; the viewport bar below
 * the chart can also be dragged. [onScrub] receives the interpolated sample (with coordinates when
 * available) so callers can place a marker on the map.
 */
@Composable
fun ScrubbableElevationProfile(
    samples: List<ElevationSample>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 120.dp,
    waypointMarkers: List<ElevationMarker> = emptyList(),
    waypointColor: Color,
    waypointStrokeColor: Color,
    units: DistanceUnits = DistanceUnits.METRIC,
    onScrub: (ElevationSample?) -> Unit = {},
) {
    if (samples.size < 2) return
    val totalStart = samples.first().distanceM
    val totalEnd = samples.last().distanceM
    val totalSpan = (totalEnd - totalStart).coerceAtLeast(1.0)
    var zoom by remember(samples) { mutableFloatStateOf(1f) }
    var viewStart by remember(samples) { mutableDoubleStateOf(totalStart) }
    var selectedDistanceM by remember(samples) { mutableStateOf<Double?>(null) }
    val scrubCallback by rememberUpdatedState(onScrub)
    val viewSpan = (totalSpan / zoom).coerceAtLeast(1.0)
    fun clampStart(start: Double): Double =
        start.coerceIn(totalStart, (totalEnd - viewSpan).coerceAtLeast(totalStart))
    fun zoomAround(fraction: Float, factor: Float) {
        val newZoom = (zoom * factor).coerceIn(1f, 12f)
        if (newZoom == zoom) return
        val f = fraction.coerceIn(0f, 1f)
        val focusM = viewStart + f * viewSpan
        val newSpan = totalSpan / newZoom
        zoom = newZoom
        viewStart = (focusM - f * newSpan).coerceIn(totalStart, (totalEnd - newSpan).coerceAtLeast(totalStart))
    }
    fun panBy(fraction: Float) {
        if (zoom <= 1.01f) return
        viewStart = clampStart(viewStart + fraction * viewSpan)
    }
    fun scrollTo(x: Float, width: Float) {
        if (width <= 0f || zoom <= 1.01f) return
        val f = (x / width).coerceIn(0f, 1f)
        viewStart = clampStart(totalStart + f * totalSpan - viewSpan / 2.0)
    }
    fun updateAt(x: Float, width: Float) {
        if (width <= 0f) return
        val target = (viewStart + (x / width).coerceIn(0f, 1f) * viewSpan).coerceIn(totalStart, totalEnd)
        selectedDistanceM = target
        ElevationProfile.sampleAt(samples, target)?.let { scrubCallback(it) }
    }

    val active = selectedDistanceM?.let { ElevationProfile.sampleAt(samples, it) } ?: samples.last()
    val viewEnd = viewStart + viewSpan
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${RouteFormat.distance(active.distanceM, units)} along",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${RouteFormat.elevation(active.eleM, units)} elevation",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = lineColor,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .pointerInput(samples) {
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)
                        var transforming = false
                        var lastSpan = 0f
                        var lastCentroid = first.position.x
                        updateAt(first.position.x, size.width.toFloat())
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                val x1 = pressed[0].position.x
                                val x2 = pressed[1].position.x
                                val centroid = (x1 + x2) / 2f
                                val span = kotlin.math.abs(x2 - x1).coerceAtLeast(1f)
                                if (!transforming) {
                                    transforming = true
                                    lastSpan = span
                                    lastCentroid = centroid
                                } else {
                                    val width = size.width.toFloat()
                                    if (width > 0f) {
                                        zoomAround(centroid / width, span / lastSpan)
                                        panBy((centroid - lastCentroid) / width)
                                    }
                                    lastSpan = span
                                    lastCentroid = centroid
                                }
                                pressed.forEach { it.consume() }
                            } else if (!transforming) {
                                updateAt(pressed[0].position.x, size.width.toFloat())
                                pressed[0].consume()
                            }
                        }
                    }
                },
        ) {
            ElevationProfileChart(
                samples = samples,
                lineColor = lineColor,
                selectedDistanceM = selectedDistanceM,
                visibleStartM = viewStart,
                visibleEndM = viewEnd,
                waypointMarkers = waypointMarkers,
                waypointColor = waypointColor,
                waypointStrokeColor = waypointStrokeColor,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (zoom > 1.01f) {
            val viewFraction = (viewSpan / totalSpan).toFloat().coerceIn(0.04f, 1f)
            val startFraction = ((viewStart - totalStart) / totalSpan).toFloat().coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .padding(top = 4.dp)
                    .semantics { contentDescription = "Elevation viewport scroll bar" }
                    .pointerInput(samples, totalSpan) {
                        detectDragGestures(
                            onDragStart = { offset -> scrollTo(offset.x, size.width.toFloat()) },
                            onDrag = { change, _ -> scrollTo(change.position.x, size.width.toFloat()) },
                        )
                    }
                    .pointerInput(samples, totalSpan) {
                        detectTapGestures { offset -> scrollTo(offset.x, size.width.toFloat()) }
                    },
            ) {
                val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f)
                val handleColor = lineColor.copy(alpha = 0.55f)
                Canvas(Modifier.fillMaxSize()) {
                    drawRoundRect(trackColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f))
                    val handleX = startFraction * size.width
                    val handleW = (viewFraction * size.width).coerceAtLeast(24f * density)
                    drawRoundRect(
                        color = handleColor,
                        topLeft = Offset(handleX.coerceAtMost((size.width - handleW).coerceAtLeast(0f)), 0f),
                        size = Size(handleW.coerceAtMost(size.width), size.height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f),
                    )
                }
            }
        }
        if (zoom > 1.01f) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = "${String.format(java.util.Locale.US, "%.1f", zoom)}× · reset",
                    style = MaterialTheme.typography.labelSmall,
                    color = lineColor,
                    modifier = Modifier
                        .clickable {
                            zoom = 1f
                            viewStart = totalStart
                        }
                        .padding(start = 8.dp),
                )
            }
        }
    }
}

/** Wrapping pill chips for any number of data-driven sport profiles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SportProfileSelector(
    profiles: List<SportProfile>,
    selectedKey: String,
    onSelected: (SportProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        profiles.forEach { profile ->
            val selected = profile.key == selectedKey
            Surface(
                onClick = { onSelected(profile) },
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = SportIcons.icon(profile.icon),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(profile.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

/** Horizontal segmented pill control used for filters and sport profile selection. */
@Composable
fun PillSegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Surface(
                    onClick = { onSelected(index) },
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
