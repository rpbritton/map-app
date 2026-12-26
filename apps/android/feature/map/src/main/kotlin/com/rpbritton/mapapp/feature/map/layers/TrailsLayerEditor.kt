package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.runtime.Composable
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.TrailsLayerConfig

object TrailsLayerEditor : LayerEditor {
    override val kind = MapLayerKind.TRAILS
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as TrailsLayerConfig
        SettingSwitchRow(
            icon = Icons.Rounded.AltRoute,
            title = "Trail labels",
            checked = config.showLabels,
            onCheckedChange = { scope.onConfig(config.copy(showLabels = it)) },
        )
    }
}
