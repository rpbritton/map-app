package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.designsystem.components.toColorOrNull
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig

object PoiLayerEditor : LayerEditor {
    override val kind = MapLayerKind.POIS
    override val icon = Icons.Rounded.Place

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as PoiLayerConfig
        var showColorPicker by remember { mutableStateOf(false) }

        SettingSwitchRow(
            icon = Icons.Rounded.Place,
            title = "POI labels",
            checked = config.showLabels,
            onCheckedChange = { scope.onConfig(config.copy(showLabels = it)) },
        )

        SectionLabel("CATEGORIES")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (category in scope.profile.poiCategories) {
                val selected = category.key in config.categories
                FilterChip(
                    selected = selected,
                    onClick = {
                        val next = if (selected) config.categories - category.key else config.categories + category.key
                        if (next.isNotEmpty()) {
                            val icon = config.icon.takeIf { it != PoiLayerConfig.ICON_POI }
                                ?: PoiLayerConfig.defaultIconFor(next)
                            val color = if (next.size == 1) {
                                scope.profile.poiCategories.firstOrNull { it.key == next.single() }?.color ?: config.color
                            } else {
                                config.color
                            }
                            scope.onConfig(config.copy(categories = next, icon = icon, color = color))
                        }
                    },
                    label = { Text(category.title) },
                )
            }
        }

        SectionLabel("ICON")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (key in PoiLayerConfig.ICON_KEYS) {
                FilterChip(
                    selected = config.icon == key,
                    onClick = { scope.onConfig(config.copy(icon = key)) },
                    label = { Text(PoiLayerConfig.ICON_TITLES[key] ?: key.replace('_', ' ')) },
                )
            }
        }

        SectionLabel("COLOR")
        Surface(
            onClick = { showColorPicker = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(config.color.toColorOrNull() ?: Color.Gray, CircleShape),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    config.color.uppercase(),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text("Edit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }

        if (showColorPicker) {
            ColorPickerDialog(
                initialHex = config.color,
                onDismiss = { showColorPicker = false },
                onConfirm = { hex ->
                    scope.onConfig(config.copy(color = hex))
                    showColorPicker = false
                },
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Spacer(Modifier.height(8.dp))
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
