package com.rpbritton.mapapp.core.designsystem.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.model.DistanceUnits
import com.rpbritton.mapapp.core.model.OfflineState
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.RouteFormat

@Composable
private fun StatInline(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}

/** Offline toggle + status pill (+ determinate progress while caching). */
@Composable
fun OfflineToggleRow(
    route: Route,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val active = route.offlineState == OfflineState.READY ||
        route.offlineState == OfflineState.QUEUED ||
        route.offlineState == OfflineState.DOWNLOADING

    val downloading = route.offlineState == OfflineState.DOWNLOADING || route.offlineState == OfflineState.QUEUED
    val animatedProgress by animateFloatAsState(
        targetValue = (route.offlineProgress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 260),
        label = "offline-progress",
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = route.offlineState,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                label = "offline-status",
                modifier = Modifier.weight(1f, fill = false),
            ) { _ ->
                OfflineStatusChip(route)
            }
            if (route.offlineState == OfflineState.FAILED && onRetry != null) {
                TextButton(onClick = onRetry) { Text("Retry") }
            }
            Spacer(Modifier.weight(1f))
            Switch(
                checked = active,
                onCheckedChange = { onToggle() },
            )
        }
        AnimatedVisibility(
            visible = downloading,
            enter = fadeIn(tween(180)) + expandVertically(tween(220)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(180)),
        ) {
            Column {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
        }
    }
}

@Composable
private fun OfflineStatusChip(route: Route, modifier: Modifier = Modifier) {
    when (route.offlineState) {
        OfflineState.READY -> StatusChip(
            text = "Offline · ${RouteFormat.bytes(route.offlineBytes)}",
            icon = Icons.Rounded.DownloadDone,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = modifier,
        )
        OfflineState.DOWNLOADING -> StatusChip(
            text = "Caching ${((route.offlineProgress ?: 0f) * 100).toInt()}%",
            icon = Icons.Rounded.Schedule,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = modifier,
        )
        OfflineState.QUEUED -> StatusChip(
            text = "Waiting to cache",
            icon = Icons.Rounded.Schedule,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = modifier,
        )
        OfflineState.FAILED -> StatusChip(
            text = route.offlineError ?: "Download failed",
            icon = Icons.Rounded.ErrorOutline,
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = modifier,
        )
        OfflineState.NONE -> StatusChip(
            text = "Online only",
            icon = Icons.Rounded.CloudOff,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
    }
}

/** Row of three compact stats used on cards and the detail hero. */
@Composable
fun RouteStatsInline(
    route: Route,
    units: DistanceUnits = DistanceUnits.METRIC,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        StatInline(Icons.Rounded.Route, RouteFormat.distance(route.stats.distanceM, units))
        StatInline(Icons.Rounded.Terrain, "${RouteFormat.ascent(route.stats.ascentM, units)} up")
    }
}

