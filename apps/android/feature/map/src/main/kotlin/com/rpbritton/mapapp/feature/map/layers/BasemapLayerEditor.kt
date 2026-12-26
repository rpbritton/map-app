package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerKind

object BasemapLayerEditor : LayerEditor {
    override val kind = MapLayerKind.BASEMAP
    override val icon = Icons.Rounded.Terrain

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as BasemapLayerConfig
        Column {
            Text(
                "Source: ${scope.profile.mapTheme.basemapUrl ?: "none"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "OpenMapTiles schema · override basemap_url in profiles.yaml",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
        SettingSwitchRow(
            icon = Icons.Rounded.Terrain,
            title = "Terrain shading",
            checked = config.hillshade,
            onCheckedChange = { scope.onConfig(config.copy(hillshade = it)) },
        )
        SettingSwitchRow(
            icon = Icons.Rounded.Layers,
            title = "Contour lines",
            checked = config.contours,
            onCheckedChange = { scope.onConfig(config.copy(contours = it)) },
        )
        SettingSwitchRow(
            icon = Icons.Rounded.Place,
            title = "Map labels",
            checked = config.labels,
            onCheckedChange = { scope.onConfig(config.copy(labels = it)) },
        )
    }
}
