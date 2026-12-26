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
import com.rpbritton.mapapp.core.model.HeatmapPreset
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.isValidTileUrlTemplate
import com.rpbritton.mapapp.core.model.layer.HeatmapLayerConfig
import com.rpbritton.mapapp.core.model.layer.HeatmapLayerType
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.normalizedCookieDomain
import com.rpbritton.mapapp.feature.map.ProviderLoginTarget

object HeatmapLayerEditor : LayerEditor {
    override val kind = MapLayerKind.HEATMAP
    override val icon = Icons.Rounded.Layers

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as HeatmapLayerConfig
        val onConfig: (HeatmapLayerConfig) -> Unit = { scope.onConfig(it) }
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
        HeatmapPresetSwatches(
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
        UrlKeyField(config = config, onConfig = onConfig)
        LoginUrlField(config = config, onConfig = onConfig)
        CookieDomainField(config = config, onConfig = onConfig)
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapPresetSwatches(
    presets: List<HeatmapPreset>,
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
private fun TileTemplateField(
    config: HeatmapLayerConfig,
    onConfig: (HeatmapLayerConfig) -> Unit,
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
        supportingText = { Text("Template with {z}, {x}, {y}; http(s):// or demo://") },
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

@Composable
private fun UrlKeyField(
    config: HeatmapLayerConfig,
    onConfig: (HeatmapLayerConfig) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(config.urlKey) { mutableStateOf(config.urlKey) }
    fun valid(text: String): Boolean = HeatmapLayerType.URL_KEY_PATTERN.matches(text.trim())
    fun commit() {
        val trimmed = value.trim()
        if (trimmed != config.urlKey && valid(trimmed)) onConfig(config.copy(urlKey = trimmed))
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text("URL key") },
        isError = !valid(value),
        supportingText = { Text("Source label / cache name; keep different URLs on distinct keys") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused) {
                    val trimmed = value.trim()
                    if (trimmed != config.urlKey && valid(trimmed)) onConfig(config.copy(urlKey = trimmed))
                }
            },
    )
}

@Composable
private fun LoginUrlField(
    config: HeatmapLayerConfig,
    onConfig: (HeatmapLayerConfig) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(config.loginUrl) { mutableStateOf(config.loginUrl.orEmpty()) }
    fun valid(text: String): Boolean =
        text.isBlank() || text.trim().startsWith("http://") || text.trim().startsWith("https://")
    fun commit() {
        val next = value.trim().ifEmpty { null }
        if (next != config.loginUrl) onConfig(config.copy(loginUrl = next))
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text("Login URL (optional)") },
        placeholder = { Text("https://example.com/login") },
        isError = !valid(value),
        supportingText = { Text("Layers with the same cookie domain share one sign-in") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused && valid(value)) {
                    val next = value.trim().ifEmpty { null }
                    if (next != config.loginUrl) onConfig(config.copy(loginUrl = next))
                }
            },
    )
}

@Composable
private fun CookieDomainField(
    config: HeatmapLayerConfig,
    onConfig: (HeatmapLayerConfig) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(config.cookieDomain) { mutableStateOf(config.cookieDomain.orEmpty()) }
    fun valid(text: String): Boolean = text.isBlank() || HeatmapLayerType.COOKIE_DOMAIN_PATTERN.matches(text.trim())
    fun commit() {
        val next = value.trim().ifEmpty { null }
        if (next != config.cookieDomain) onConfig(config.copy(cookieDomain = next))
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text("Cookie domain (optional)") },
        placeholder = { Text("example.com") },
        isError = !valid(value),
        supportingText = { Text("Overrides the login URL host for shared session lookup") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused && valid(value)) {
                    val next = value.trim().ifEmpty { null }
                    if (next != config.cookieDomain) onConfig(config.copy(cookieDomain = next))
                }
            },
    )
}

@Composable
private fun LayerAuthCard(
    domain: String,
    loginUrl: String?,
    authState: OverlayAuthState,
    sharedCount: Int,
    onLogin: () -> Unit,
    onClearSession: () -> Unit,
) {
    val needsReconnect = authState == OverlayAuthState.NEEDS_RECONNECT
    val statusText = when {
        needsReconnect -> "Reconnect needed"
        loginUrl == null -> "No login URL"
        authState == OverlayAuthState.READY -> "Signed in"
        else -> "Not signed in"
    }
    val statusIcon = when {
        needsReconnect -> Icons.Rounded.Lock
        loginUrl == null || authState == OverlayAuthState.READY -> Icons.Rounded.CheckCircle
        else -> Icons.Rounded.Lock
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Map, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Shared session · $domain",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Shared by $sharedCount heatmap layer${if (sharedCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusChip(
                    text = statusText,
                    icon = statusIcon,
                    containerColor = if (needsReconnect) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (needsReconnect) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (loginUrl != null) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = onLogin,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (needsReconnect) "Reconnect" else "Sign in", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(
                        onClick = onClearSession,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("Forget session", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
