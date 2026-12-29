package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.PillSegmentedRow
import com.rpbritton.mapapp.core.designsystem.components.StatusChip
import com.rpbritton.mapapp.core.designsystem.components.toColorOrNull
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.RasterColorPreset
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.isValidTileUrlTemplate
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.missingUrlVariables
import com.rpbritton.mapapp.core.model.normalizedCookieDomain
import com.rpbritton.mapapp.feature.map.ProviderLoginTarget

object RasterLayerEditor : LayerEditor {
    override val kind = MapLayerKind.RASTER
    override val icon = Icons.Rounded.Layers

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as RasterLayerConfig
        val onConfig: (RasterLayerConfig) -> Unit = { scope.onConfig(it) }
        val providerId = heatmapAuthProviderId(config.loginUrl, config.cookieDomain)
        val domain = normalizedCookieDomain(config.loginUrl, config.cookieDomain)
        if (providerId != null && domain != null) {
            LayerAuthCard(
                domain = domain,
                loginUrl = config.loginUrl,
                authState = scope.authStates[providerId] ?: OverlayAuthState.UNCONFIGURED,
                sharedCount = scope.sharedCounts[providerId] ?: 1,
                onLogin = {
                    config.loginUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        scope.onLogin(ProviderLoginTarget(providerId, domain, url, domain))
                    }
                },
                onClearSession = { scope.onClearSession(providerId, domain) },
            )
        } else {
            Text(
                "No shared sign-in. Layers with the same login URL/cookie domain automatically share one session.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(10.dp))
        val selectedPreset = config.colorPreset ?: scope.presets.firstOrNull()?.key
        Text("COLOR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        RasterPresetSwatches(
            presets = scope.presets,
            selectedKey = selectedPreset,
            onSelect = { key -> onConfig(config.copy(colorPreset = key)) },
        )
        Spacer(Modifier.height(8.dp))
        OpacityAndSpacing(
            opacity = config.opacity,
            onOpacity = { onConfig(config.copy(opacity = it)) },
        )
        Spacer(Modifier.height(8.dp))
        TileTemplateField(config = config, onConfig = onConfig)
        val missingVariables = config.missingUrlVariables()
        if (missingVariables.isNotEmpty()) {
            Text(
                "Set ${missingVariables.joinToString()} to load this layer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        for ((key, value) in config.urlVariables) {
            UrlVariableField(key = key, value = value) { next ->
                onConfig(config.copy(urlVariables = config.urlVariables + (key to next)))
            }
        }
        LoginUrlField(
            loginUrl = config.loginUrl,
            onChange = { onConfig(config.copy(loginUrl = it)) },
        )
        CookieDomainField(
            cookieDomain = config.cookieDomain,
            onChange = { onConfig(config.copy(cookieDomain = it)) },
        )
        Spacer(Modifier.height(8.dp))
        Text("TILE FORMAT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PillSegmentedRow(
            options = listOf("PNG / raster", "Vector (MVT)"),
            selectedIndex = if (config.tileFormat == TileFormat.MVT) 1 else 0,
            onSelected = { index ->
                onConfig(config.copy(tileFormat = if (index == 1) TileFormat.MVT else TileFormat.PNG))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("TILE ZOOM RANGE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NumberPairRow(
            leftLabel = "Min zoom",
            left = config.minZoom.toDouble(),
            rightLabel = "Max zoom",
            right = config.maxZoom.toDouble(),
            onLeft = { min ->
                val next = min.toInt().coerceIn(0, config.maxZoom.coerceIn(0, 22))
                onConfig(config.copy(minZoom = next))
            },
            onRight = { max ->
                val next = max.toInt().coerceIn(config.minZoom.coerceIn(0, 22), 22)
                onConfig(config.copy(maxZoom = next))
            },
        )
        Text("TILE SIZE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PillSegmentedRow(
            options = listOf("256 px", "512 px"),
            selectedIndex = if (config.tileSize == 512) 1 else 0,
            onSelected = { index ->
                onConfig(config.copy(tileSize = if (index == 1) 512 else 256))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("OFFLINE ZOOM RANGE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NumberPairRow(
            leftLabel = "Min zoom",
            left = config.offlineMinZoom.toDouble(),
            rightLabel = "Max zoom",
            right = config.offlineMaxZoom.toDouble(),
            onLeft = { min ->
                val next = min.toInt().coerceIn(0, config.offlineMaxZoom.coerceIn(0, 22))
                onConfig(config.copy(offlineMinZoom = next))
            },
            onRight = { max ->
                val next = max.toInt().coerceIn(config.offlineMinZoom.coerceIn(0, 22), 22)
                onConfig(config.copy(offlineMaxZoom = next))
            },
        )
        NumberSettingField(
            label = "Request interval (ms)",
            value = config.requestIntervalMs.toDouble(),
            integer = true,
            onChange = { onConfig(config.copy(requestIntervalMs = it.toLong().coerceAtLeast(0L))) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RasterPresetSwatches(
    presets: List<RasterColorPreset>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
) {
    if (presets.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (preset in presets) {
            val selected = preset.key == selectedKey
            val colors = preset.colors.mapNotNull { it.toColorOrNull() }
            val brush = Brush.horizontalGradient(
                if (colors.size >= 2) colors else listOf(colors.firstOrNull() ?: Color.Gray, colors.firstOrNull() ?: Color.Gray),
            )
            Column(
                modifier = Modifier.width(152.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    onClick = { onSelect(preset.key) },
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(
                        width = if (selected) 3.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(brush),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    preset.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun UrlVariableField(
    key: String,
    value: String,
    onChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var current by remember(key, value) { mutableStateOf(value) }
    val title = key.split('_').joinToString(" ") { part ->
        part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
    OutlinedTextField(
        value = current,
        onValueChange = { current = it },
        label = { Text(title) },
        isError = current.isBlank(),
        supportingText = { Text("Required value for {$key} in Tile URL") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            onChange(current.trim())
            focusManager.clearFocus()
        }),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (!state.isFocused && current.trim() != value) onChange(current.trim())
            },
    )
}

 @Composable
 private fun TileTemplateField(
    config: RasterLayerConfig,
    onConfig: (RasterLayerConfig) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(config.tileUrl) { mutableStateOf(config.tileUrl) }
    fun commit() {
        val trimmed = value.trim()
        if (trimmed != config.tileUrl) onConfig(config.copy(tileUrl = trimmed))
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text("Tile URL") },
        placeholder = { Text("https://example.com/weekly/{z}/{x}/{y}.png") },
        isError = value.isNotBlank() && !isValidTileUrlTemplate(value.trim()),
        supportingText = { Text("XYZ template with {z}, {x} and {y}") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (!state.isFocused) {
                    val trimmed = value.trim()
                    if (trimmed != config.tileUrl && (trimmed.isEmpty() || isValidTileUrlTemplate(trimmed))) {
                        onConfig(config.copy(tileUrl = trimmed))
                    }
                }
            },
    )
}


