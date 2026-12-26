package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig

object SegmentsLayerEditor : LayerEditor {
    override val kind = MapLayerKind.SEGMENTS
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as SegmentsLayerConfig
        Text(
            "SEGMENTS · ${config.source}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingSwitchRow(
            icon = Icons.Rounded.Layers,
            title = "Clean geometry",
            subtitle = "Simplify jitter and drop tiny fragments",
            checked = config.cleanup,
            onCheckedChange = { scope.onConfig(config.copy(cleanup = it)) },
        )
        SettingSwitchRow(
            icon = Icons.Rounded.ContentCopy,
            title = "Deduplicate overlaps",
            subtitle = "Merge repeated and opposite-direction traces into one line",
            checked = config.dedupe,
            onCheckedChange = { scope.onConfig(config.copy(dedupe = it)) },
        )
        OpacityAndSpacing(
            opacity = config.opacity,
            onOpacity = { scope.onConfig(config.copy(opacity = it)) },
            spacing = config.spacingPx,
            onSpacing = { scope.onConfig(config.copy(spacingPx = it)) },
        )
    }
}
