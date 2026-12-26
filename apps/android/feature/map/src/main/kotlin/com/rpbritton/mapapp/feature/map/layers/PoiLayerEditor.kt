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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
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
        SettingSwitchRow(
            icon = Icons.Rounded.Place,
            title = "POI labels",
            checked = config.showLabels,
            onCheckedChange = { scope.onConfig(config.copy(showLabels = it)) },
        )
        Text("CATEGORIES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (category in PoiLayerConfig.ALL_CATEGORIES) {
                val selected = category in config.categories
                FilterChip(
                    selected = selected,
                    onClick = {
                        val next = if (selected) config.categories - category else config.categories + category
                        if (next.isNotEmpty()) {
                            scope.onConfig(
                                config.copy(
                                    categories = next,
                                    colors = if (selected) config.colors - category else config.colors,
                                ),
                            )
                        }
                    },
                    label = { Text(category.replace('_', ' ')) },
                )
            }
        }
        if (config.categories.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("COLORS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (category in config.categories) {
                val defaultHex = PoiLayerConfig.DEFAULT_COLORS[category] ?: "#40566A"
                val customHex = config.colors[category]
                PoiColorRow(
                    category = category,
                    defaultHex = defaultHex,
                    customHex = customHex,
                    onColor = { hex ->
                        val colors = if (hex == null) config.colors - category else config.colors + (category to hex)
                        scope.onConfig(config.copy(colors = colors))
                    },
                )
            }
        }
    }
}

@Composable
private fun PoiColorRow(
    category: String,
    defaultHex: String,
    customHex: String?,
    onColor: (String?) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(customHex) { mutableStateOf(customHex.orEmpty()) }
    val valid: (String) -> Boolean = { it.isBlank() || PoiLayerConfig.COLOR_PATTERN.matches(it.trim()) }
    fun commit() {
        val trimmed = value.trim()
        if (valid(trimmed)) onColor(trimmed.ifEmpty { null })
        focusManager.clearFocus()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background((customHex ?: defaultHex).toColorOrNull() ?: Color.Gray, CircleShape),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            category.replace('_', ' '),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text("Hex") },
            placeholder = { Text(defaultHex) },
            isError = !valid(value),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            modifier = Modifier
                .width(132.dp)
                .onFocusChanged { state ->
                    if (!state.isFocused && valid(value)) {
                        val trimmed = value.trim()
                        if (trimmed.ifEmpty { null } != customHex) onColor(trimmed.ifEmpty { null })
                    }
                },
        )
    }
}
