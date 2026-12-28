package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.PillSegmentedRow
import com.rpbritton.mapapp.core.designsystem.components.SportProfileSelector
import com.rpbritton.mapapp.core.designsystem.components.StatusChip
import com.rpbritton.mapapp.core.model.DistanceUnits
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.ProfileSettings
import com.rpbritton.mapapp.core.model.RasterColorPreset
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.authProviderId
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.MapLayerTypes
import com.rpbritton.mapapp.feature.map.MapUiState
import com.rpbritton.mapapp.feature.map.ProviderLoginTarget
import kotlin.math.roundToInt

@Composable
internal fun LayersSheetContent(
    state: MapUiState,
    catalog: SportProfileCatalog,
    selectedProfile: SportProfile,
    layers: List<MapLayerInstance>,
    units: DistanceUnits,
    offlineBufferKm: Int,
    onSportProfile: (SportProfile) -> Unit,
    onUnits: (DistanceUnits) -> Unit,
    onOfflineBuffer: (Int) -> Unit,
    onToggleLayer: (String, Boolean) -> Unit,
    onMoveLayer: (String, Int) -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onRenameLayer: (String, String) -> Unit,
    onUpdateLayerConfig: (String, MapLayerConfig) -> Unit,
    onAddLayer: (MapLayerKind) -> Unit,
    onLogin: (ProviderLoginTarget) -> Unit,
    onClearSession: (providerId: String, cookieDomain: String) -> Unit,
    onCreateProfile: (String) -> Unit,
    onRenameProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    expandedId: String?,
    onExpandedChange: (String?) -> Unit,
) {
    val sharedCounts = layers.mapNotNull { it.authProviderId() }.groupingBy { it }.eachCount()
    var profileDialog by remember { mutableStateOf<ProfileDialog?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, bottom = 30.dp),
    ) {
        Text("Layer settings", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(14.dp))
        Text("LAYERS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(2.dp))
        Text(
            "Tap a layer to edit · hold and drag to reorder",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        layers.forEachIndexed { index, layer ->
            LayerRow(
                layer = layer,
                index = index,
                total = layers.size,
                expanded = expandedId == layer.id,
                profile = selectedProfile,
                presets = selectedProfile.rasterPresets,
                authStates = state.authStates,
                sharedCounts = sharedCounts,
                onExpand = { onExpandedChange(if (expandedId == layer.id) null else layer.id) },
                onToggle = { onToggleLayer(layer.id, it) },
                onMove = { delta -> onMoveLayer(layer.id, delta) },
                onDuplicate = { onDuplicateLayer(layer.id) },
                onDelete = { onDeleteLayer(layer.id) },
                onRename = { onRenameLayer(layer.id, it) },
                onConfig = { onUpdateLayerConfig(layer.id, it) },
                onLogin = onLogin,
                onClearSession = onClearSession,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("ADD LAYER", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (kind in MapLayerTypes.all.map { it.kind }) {
                FilterChip(
                    selected = false,
                    onClick = { onAddLayer(kind) },
                    label = { Text(kind.title) },
                    leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("OFFLINE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        OfflineBufferControl(
            profileKey = selectedProfile.key,
            bufferKm = offlineBufferKm,
            minBuffer = selectedProfile.offline.bufferMinKm,
            maxBuffer = selectedProfile.offline.bufferMaxKm,
            units = units,
            onBufferKm = onOfflineBuffer,
        )
        Spacer(Modifier.height(18.dp))
        Text("PROFILE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text("UNITS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        PillSegmentedRow(
            options = listOf("Metric (km, m)", "Imperial (mi, ft)"),
            selectedIndex = if (units == DistanceUnits.IMPERIAL) 1 else 0,
            onSelected = { index -> onUnits(if (index == 1) DistanceUnits.IMPERIAL else DistanceUnits.METRIC) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        SportProfileSelector(
            profiles = catalog.profiles,
            selectedKey = selectedProfile.key,
            onSelected = { profile ->
                onExpandedChange(null)
                onSportProfile(profile)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (selectedProfile.tagline.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                selectedProfile.tagline,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = { profileDialog = ProfileDialog.Name(ProfileDialogMode.CREATE, "") },
                shape = MaterialTheme.shapes.large,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("New profile")
            }
            OutlinedButton(
                onClick = { profileDialog = ProfileDialog.Name(ProfileDialogMode.RENAME, selectedProfile.title) },
                shape = MaterialTheme.shapes.large,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("Rename")
            }
            TextButton(
                onClick = { profileDialog = ProfileDialog.ConfirmDelete },
                enabled = catalog.profiles.size > 1,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text("Remove")
            }
        }
        if (state.anyAuthNeedsReconnect) {
            Spacer(Modifier.height(10.dp))
            StatusChip(
                text = "A visible layer needs sign-in",
                icon = Icons.Rounded.Lock,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }

    when (val dialog = profileDialog) {
        is ProfileDialog.Name -> ProfileNameDialog(
            mode = dialog.mode,
            initial = dialog.initial,
            onDismiss = { profileDialog = null },
            onConfirm = { name ->
                profileDialog = null
                if (dialog.mode == ProfileDialogMode.CREATE) {
                    onCreateProfile(name)
                } else {
                    onRenameProfile(selectedProfile.key, name)
                }
            },
        )
        ProfileDialog.ConfirmDelete -> AlertDialog(
            onDismissRequest = { profileDialog = null },
            title = { Text("Remove ${selectedProfile.title}?") },
            text = { Text("This removes the profile from profiles.yaml. Your routes and cached tiles are kept.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        profileDialog = null
                        onDeleteProfile(selectedProfile.key)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { profileDialog = null }) { Text("Cancel") }
            },
        )
        null -> Unit
    }
}

private enum class ProfileDialogMode { CREATE, RENAME }

private sealed interface ProfileDialog {
    data class Name(val mode: ProfileDialogMode, val initial: String) : ProfileDialog
    data object ConfirmDelete : ProfileDialog
}

@Composable
private fun ProfileNameDialog(
    mode: ProfileDialogMode,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial) }
    val trimmed = name.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (mode == ProfileDialogMode.CREATE) "New profile" else "Rename profile") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Profile name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (trimmed.isNotEmpty()) onConfirm(trimmed) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (trimmed.isNotEmpty()) onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
            ) { Text(if (mode == ProfileDialogMode.CREATE) "Create" else "Rename") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun OfflineBufferControl(
    profileKey: String,
    bufferKm: Int,
    minBuffer: Int,
    maxBuffer: Int,
    units: DistanceUnits,
    onBufferKm: (Int) -> Unit,
) {
    var pending by rememberSaveable(profileKey) { mutableIntStateOf(bufferKm) }
    LaunchedEffect(profileKey, bufferKm) { pending = bufferKm }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Corridor buffer", style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(124.dp))
        Slider(
            value = pending.toFloat(),
            onValueChange = { pending = it.roundToInt().coerceIn(minBuffer, maxBuffer) },
            onValueChangeFinished = { onBufferKm(pending) },
            valueRange = minBuffer.toFloat()..maxBuffer.toFloat(),
            steps = maxBuffer - minBuffer - 1,
            modifier = Modifier.weight(1f),
        )
        val label = if (units == DistanceUnits.IMPERIAL) {
            String.format(java.util.Locale.US, "%.1f mi", pending / 1.609344)
        } else {
            "$pending km"
        }
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(60.dp))
    }
    Text(
        "Profile-specific threshold. Routes saved offline cache every profile using the largest configured buffer.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LayerRow(
    layer: MapLayerInstance,
    index: Int,
    total: Int,
    expanded: Boolean,
    profile: SportProfile,
    presets: List<RasterColorPreset>,
    authStates: Map<String, OverlayAuthState>,
    sharedCounts: Map<String, Int>,
    onExpand: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    onConfig: (MapLayerConfig) -> Unit,
    onLogin: (ProviderLoginTarget) -> Unit,
    onClearSession: (providerId: String, cookieDomain: String) -> Unit,
) {
    val editor = LayerEditors.forKind(layer.kind)
    var confirmDelete by rememberSaveable(layer.id) { mutableStateOf(false) }
    val latestIndex by rememberUpdatedState(index)
    val latestTotal by rememberUpdatedState(total)
    val latestMove by rememberUpdatedState(onMove)
    val latestExpand by rememberUpdatedState(onExpand)
    var dragging by remember(layer.id) { mutableStateOf(false) }
    var dragOffset by remember(layer.id) { mutableFloatStateOf(0f) }
    var rowHeightPx by remember(layer.id) { mutableIntStateOf(0) }
    val latestRowHeight by rememberUpdatedState(rowHeightPx)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = dragOffset
                alpha = if (dragging) 0.8f else 1f
            }
            .padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(layer.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            dragging = true
                            dragOffset = 0f
                        },
                        onDragEnd = {
                            val step = latestRowHeight.takeIf { it > 0 }?.toFloat() ?: 64.dp.toPx()
                            val steps = (dragOffset / step).roundToInt()
                                .coerceIn(-latestIndex, latestTotal - 1 - latestIndex)
                            dragging = false
                            dragOffset = 0f
                            if (steps != 0) latestMove(steps)
                        },
                        onDragCancel = {
                            dragging = false
                            dragOffset = 0f
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragOffset += dragAmount.y
                        },
                    )
                }
                .onGloballyPositioned { rowHeightPx = it.size.height }
                .clickable { latestExpand() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(editor.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(layer.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    MapLayerTypes.subtitle(layer.config),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Switch(
                checked = layer.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics {
                    contentDescription = if (layer.enabled) "Hide layer" else "Show layer"
                },
            )
        }
        if (expanded) {
            LayerNameEditor(layer = layer, onRename = onRename)
            Column(Modifier.padding(start = 32.dp, end = 4.dp)) {
                editor.Content(
                    LayerEditorScope(
                        config = layer.config,
                        profile = profile,
                        presets = presets,
                        authStates = authStates,
                        sharedCounts = sharedCounts,
                        onConfig = onConfig,
                        onLogin = onLogin,
                        onClearSession = onClearSession,
                    ),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onDuplicate, shape = MaterialTheme.shapes.large) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Duplicate layer")
                }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete layer")
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${layer.title}?") },
            text = { Text("This removes the layer from this profile's stack. You can add it again from Add layer.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun LayerNameEditor(
    layer: MapLayerInstance,
    onRename: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var name by remember(layer.id, layer.title) { mutableStateOf(layer.title) }
    fun commit() {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty() && trimmed != layer.title) onRename(trimmed)
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Layer name") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 32.dp, end = 4.dp, top = 4.dp, bottom = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused) {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty() && trimmed != layer.title) onRename(trimmed)
                }
            },
    )
}
