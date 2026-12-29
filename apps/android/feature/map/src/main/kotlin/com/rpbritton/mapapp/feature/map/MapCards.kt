package com.rpbritton.mapapp.feature.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.ScrubbableElevationProfile
import com.rpbritton.mapapp.core.designsystem.components.StatusChip
import com.rpbritton.mapapp.core.model.DistanceUnits
import com.rpbritton.mapapp.core.model.ElevationProfile
import com.rpbritton.mapapp.core.model.ElevationSample
import com.rpbritton.mapapp.core.model.GpxWaypoint
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.RouteFormat
import com.rpbritton.mapapp.core.map.MapPoiHit
import com.rpbritton.mapapp.core.model.TrailFeature
import com.rpbritton.mapapp.core.model.TrailProfile

@Composable
internal fun RouteSummaryCard(
    route: Route,
    waypoints: List<GpxWaypoint>,
    accentColor: Color,
    waypointColor: Color,
    waypointStrokeColor: Color,
    units: DistanceUnits,
    onFit: () -> Unit,
    onClose: () -> Unit,
    onScrub: (ElevationSample?) -> Unit,
) {
    val waypointMarkers = remember(route.id, route.elevationProfile, waypoints) {
        ElevationProfile.waypointMarkers(route.elevationProfile, waypoints)
    }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = route.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${RouteFormat.distance(route.stats.distanceM, units)} · ${RouteFormat.ascent(route.stats.ascentM, units)} up",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onFit) {
                    Icon(Icons.Rounded.ZoomOutMap, contentDescription = "Fit route")
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear selection")
                }
            }
            if (route.elevationProfile.size >= 2) {
                Spacer(Modifier.height(6.dp))
                ScrubbableElevationProfile(
                    samples = route.elevationProfile,
                    lineColor = accentColor,
                    chartHeight = 84.dp,
                    waypointMarkers = waypointMarkers,
                    waypointColor = waypointColor,
                    waypointStrokeColor = waypointStrokeColor,
                    units = units,
                    onScrub = onScrub,
                    modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrailCard(
    trail: TrailFeature,
    trailProfile: TrailProfile?,
    profileLoading: Boolean,
    accentColor: Color,
    waypointColor: Color,
    waypointStrokeColor: Color,
    units: DistanceUnits,
    onScrub: (ElevationSample?) -> Unit,
    onFit: () -> Unit,
    canFit: Boolean,
    onClose: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AltRoute,
                        contentDescription = null,
                        tint = if (accentColor.luminance() > 0.55f) Color(0xFF1A1C17) else Color.White,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = trail.displayName(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = trail.subtitle(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onFit, enabled = canFit) {
                    Icon(Icons.Rounded.ZoomOutMap, contentDescription = "Fit trail")
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close trail details")
                }
            }
            Spacer(Modifier.height(10.dp))
            when {
                profileLoading -> Text(
                    text = "Loading elevation…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                trailProfile != null -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NeutralTag(RouteFormat.distance(trailProfile.distanceM, units))
                        if (trailProfile.hasElevation) {
                            NeutralTag(RouteFormat.elevationChange(trailProfile.ascentM, trailProfile.descentM, units))
                        }
                    }
                    if (trailProfile.hasElevation) {
                        Spacer(Modifier.height(8.dp))
                        ScrubbableElevationProfile(
                            samples = trailProfile.samples,
                            lineColor = accentColor,
                            chartHeight = 96.dp,
                            waypointColor = waypointColor,
                            waypointStrokeColor = waypointStrokeColor,
                            units = units,
                            onScrub = onScrub,
                            modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

 @Composable
 internal fun PoiCard(
    poi: MapPoiHit,
    categoryTitle: String?,
    accentColor: Color,
    onClose: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Place,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = poi.name?.takeIf { it.isNotBlank() } ?: "Point of interest",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!categoryTitle.isNullOrBlank()) {
                    Text(
                        text = categoryTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close POI details")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WaypointCard(
    waypoint: GpxWaypoint,
    color: Color,
    iconOverrides: Map<String, String>,
    units: DistanceUnits,
    onClose: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(color),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = waypointIcon(waypoint, iconOverrides),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = waypoint.label.ifBlank { "Waypoint" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close waypoint")
                }
            }
            val tags = buildList {
                waypoint.type?.takeIf { it.isNotBlank() }?.let(::add)
                waypoint.ele?.let { add(RouteFormat.elevation(it, units)) }
            }
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { NeutralTag(it) }
                }
            }
        }
    }
}

@Composable
private fun NeutralTag(text: String) {
    StatusChip(
        text = text,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
