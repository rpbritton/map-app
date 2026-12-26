package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.runtime.Composable
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.TopoLayerConfig

object TopoLayerEditor : LayerEditor {
    override val kind = MapLayerKind.TOPO
    override val icon = Icons.Rounded.Terrain

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as TopoLayerConfig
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
