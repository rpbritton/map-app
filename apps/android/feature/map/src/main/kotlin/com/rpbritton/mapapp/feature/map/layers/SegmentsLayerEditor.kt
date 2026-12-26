package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.isValidHttpUrl
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import com.rpbritton.mapapp.core.model.normalizedCookieDomain
import com.rpbritton.mapapp.feature.map.ProviderLoginTarget

object SegmentsLayerEditor : LayerEditor {
    override val kind = MapLayerKind.SEGMENTS
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as SegmentsLayerConfig
        val onConfig: (SegmentsLayerConfig) -> Unit = { scope.onConfig(it) }
        val providerId = heatmapAuthProviderId(config.loginUrl, config.cookieDomain)
        val domain = normalizedCookieDomain(config.loginUrl, config.cookieDomain)

        Text(
            if (config.usesLiveSource) "LIVE SEGMENTS" else "DEMO SEGMENTS",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SegmentsUrlField(
            segmentsUrl = config.segmentsUrl,
            onChange = { onConfig(config.copy(segmentsUrl = it)) },
        )
        LoginUrlField(
            loginUrl = config.loginUrl,
            onChange = { onConfig(config.copy(loginUrl = it)) },
        )
        CookieDomainField(
            cookieDomain = config.cookieDomain,
            onChange = { onConfig(config.copy(cookieDomain = it)) },
        )
        if (providerId != null && domain != null) {
            Spacer(Modifier.height(8.dp))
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
        }
        Spacer(Modifier.height(8.dp))
        SettingSwitchRow(
            icon = Icons.Rounded.Layers,
            title = "Clean geometry",
            subtitle = "Simplify jitter and drop tiny fragments",
            checked = config.cleanup,
            onCheckedChange = { onConfig(config.copy(cleanup = it)) },
        )
        SettingSwitchRow(
            icon = Icons.Rounded.ContentCopy,
            title = "Deduplicate overlaps",
            subtitle = "Merge repeated and opposite-direction traces into one line",
            checked = config.dedupe,
            onCheckedChange = { onConfig(config.copy(dedupe = it)) },
        )
        Text("LINE & CHEVRONS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HexColorField("Line colour", config.lineColor, onChange = { onConfig(config.copy(lineColor = it)) })
        HexColorField("Chevron colour", config.chevronColor, onChange = { onConfig(config.copy(chevronColor = it)) })
        HexColorField("Chevron outline", config.chevronOutlineColor, onChange = { onConfig(config.copy(chevronOutlineColor = it)) })
        OpacityAndSpacing(
            opacity = config.lineOpacity,
            onOpacity = { onConfig(config.copy(lineOpacity = it)) },
            opacityLabel = "Line opacity",
        )
        OpacityAndSpacing(
            opacity = config.opacity,
            onOpacity = { onConfig(config.copy(opacity = it)) },
            opacityLabel = "Chevron opacity",
            spacing = config.spacingPx,
            onSpacing = { onConfig(config.copy(spacingPx = it)) },
            spacingDefault = 65,
        )
        NumberPairRow(
            leftLabel = "Width scale",
            left = config.widthScale,
            rightLabel = "Chevron scale",
            right = config.chevronSizeScale,
            integer = false,
            onLeft = { onConfig(config.copy(widthScale = it.coerceIn(0.25, 4.0))) },
            onRight = { onConfig(config.copy(chevronSizeScale = it.coerceIn(0.25, 4.0))) },
        )
        NumberPairRow(
            leftLabel = "Min zoom",
            left = config.minZoom.toDouble(),
            rightLabel = "Request ms",
            right = config.requestIntervalMs.toDouble(),
            onLeft = { onConfig(config.copy(minZoom = it.toInt().coerceIn(0, 22))) },
            onRight = { onConfig(config.copy(requestIntervalMs = it.toLong().coerceAtLeast(0L))) },
        )
        Text("CLEANUP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NumberPairRow(
            leftLabel = "Min length (m)",
            left = config.minSegmentLengthMeters,
            rightLabel = "Match tolerance (m)",
            right = config.matchToleranceMeters,
            integer = false,
            onLeft = { onConfig(config.copy(minSegmentLengthMeters = it.coerceAtLeast(0.0))) },
            onRight = { onConfig(config.copy(matchToleranceMeters = it.coerceAtLeast(0.1))) },
        )
        NumberPairRow(
            leftLabel = "Overlap threshold",
            left = config.overlapThreshold,
            rightLabel = "Simplify (m)",
            right = config.simplifyToleranceMeters,
            integer = false,
            onLeft = { onConfig(config.copy(overlapThreshold = it.coerceIn(0.0, 1.0))) },
            onRight = { onConfig(config.copy(simplifyToleranceMeters = it.coerceAtLeast(0.0))) },
        )
    }
}

@Composable
private fun SegmentsUrlField(
    segmentsUrl: String?,
    onChange: (String?) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(segmentsUrl) { mutableStateOf(segmentsUrl.orEmpty()) }
    fun valid(text: String): Boolean = text.isBlank() || isValidHttpUrl(text.trim())
    fun commit() {
        val next = value.trim().ifEmpty { null }
        if (next != segmentsUrl) onChange(next)
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text("Segments URL (optional)") },
        placeholder = { Text("https://example.com/segments.geojson?bbox={bbox}") },
        isError = !valid(value),
        supportingText = { Text("GeoJSON endpoint; blank uses bundled demo. Optional {bbox} or {west}/{south}/{east}/{north}") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused && valid(value)) {
                    val next = value.trim().ifEmpty { null }
                    if (next != segmentsUrl) onChange(next)
                }
            },
    )
}
