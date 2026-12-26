package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerKind

object ArrowsLayerEditor : LayerEditor {
    override val kind = MapLayerKind.ARROWS
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as ArrowsLayerConfig
        Text(
            "OSM ONE-WAY ARROWS",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OpacityAndSpacing(
            opacity = config.opacity,
            onOpacity = { scope.onConfig(config.copy(opacity = it)) },
            spacing = config.spacingPx,
            onSpacing = { scope.onConfig(config.copy(spacingPx = it)) },
        )
    }
}
