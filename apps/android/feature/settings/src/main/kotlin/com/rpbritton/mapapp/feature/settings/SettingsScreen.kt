package com.rpbritton.mapapp.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rpbritton.mapapp.core.designsystem.components.PillSegmentedRow
import com.rpbritton.mapapp.core.designsystem.components.ScreenHeader
import com.rpbritton.mapapp.core.designsystem.components.SectionCard
import com.rpbritton.mapapp.core.designsystem.components.StatTile
import com.rpbritton.mapapp.core.designsystem.theme.OverlineStyle
import com.rpbritton.mapapp.core.model.OfflineState
import com.rpbritton.mapapp.core.model.RouteFormat
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingExport by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingMapSource by remember { mutableStateOf<String?>(null) }
    var yamlEditorKey by remember { mutableStateOf<String?>(null) }
    var yamlText by remember { mutableStateOf("") }
    var yamlError by remember { mutableStateOf<String?>(null) }
    var savingYaml by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val yaml = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (yaml != null) {
                    viewModel.importProfile(yaml)
                } else {
                    snackbarHostState.showSnackbar("Could not read that YAML file")
                }
            }
        }
    }

    val mapImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val source = pendingMapSource
        pendingMapSource = null
        if (uri != null && source != null) viewModel.importMapData(source, uri)
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/yaml")) { uri: Uri? ->
        val payload = pendingExport
        pendingExport = null
        if (uri != null && payload != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(payload.second.toByteArray(StandardCharsets.UTF_8)) }
                    }.isSuccess
                }
                snackbarHostState.showSnackbar(if (ok) "Exported ${payload.first}" else "Export failed")
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                ScreenHeader(title = "Settings", subtitle = "Profiles and offline storage.")
            }

            item(key = "profiles") {
                val catalog = state.catalog
                val activeProfile = catalog?.profile(state.settings.activeProfileKey)
                SectionCard {
                    Column {
                        Text("PROFILES", style = OverlineStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        Text("profiles.yaml", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        val profileCount = catalog?.profiles?.size ?: 0
                        Text(
                            "$profileCount profiles · active: ${activeProfile?.title ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "All profiles are stored together in this file. Add, rename or remove profiles in Map → Layer settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(
                                onClick = { importLauncher.launch(arrayOf("*/*")) },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import profiles.yaml", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.exportActiveProfile { fileName, yaml ->
                                        pendingExport = fileName to yaml
                                        exportLauncher.launch(fileName)
                                    }
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export", maxLines = 1)
                            }
                        }
                        TextButton(onClick = {
                            viewModel.loadProfileYaml { key, yaml ->
                                yamlEditorKey = key
                                yamlText = yaml
                                yamlError = null
                            }
                        }) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Edit active profile YAML")
                        }
                        val imported = state.importedKeys
                        if (imported.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            Text("IN PROFILES.YAML", style = OverlineStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            for (key in imported.sorted()) {
                                val profile = catalog?.profileOrNull(key)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            profile?.title ?: key,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            key,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.deleteImportedProfile(key) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete imported profile $key")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "map_data") {
                SectionCard {
                    Column {
                        Text("MAP DATA", style = OverlineStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        val labels = listOf(
                            "basemap" to "Basemap (OpenMapTiles)",
                            "osm" to "OSM overlay (trails, POIs)",
                            "dem" to "Terrain DEM",
                            "contours" to "Contours",
                        )
                        for ((source, label) in labels) {
                            val imported = state.mapSources[source]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        imported?.let { "Imported · ${RouteFormat.bytes(it.bytes)}" }
                                            ?: "Profile URL or bundled sample data",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (imported != null) {
                                    TextButton(onClick = { viewModel.removeMapData(source) }) { Text("Remove") }
                                }
                                TextButton(onClick = {
                                    pendingMapSource = source
                                    mapImportLauncher.launch(arrayOf("*/*"))
                                }) { Text("Import") }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Import region .mbtiles archives, or set map.basemap_url, overlay_url, terrain_url and contours_url in profiles.yaml. The basemap uses OpenMapTiles layers; the overlay pack supplies trails, POIs and water points.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "storage") {
                SectionCard {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "STORAGE",
                                style = OverlineStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = viewModel::refreshStats, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh storage stats", modifier = Modifier.size(18.dp))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatTile(
                                icon = Icons.Rounded.Storage,
                                value = "${state.tileStats.totalTiles}",
                                label = "Tiles stored",
                                modifier = Modifier.weight(1f),
                            )
                            StatTile(
                                icon = Icons.Rounded.Layers,
                                value = RouteFormat.bytes(state.tileStats.totalBytes),
                                label = "Cache size",
                                modifier = Modifier.weight(1f),
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                            StatTile(
                                icon = Icons.Rounded.CheckCircle,
                                value = RouteFormat.bytes(state.tileStats.pinnedBytes),
                                label = "Pinned offline",
                                modifier = Modifier.weight(1f),
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "BROWSE CACHE LIMIT",
                            style = OverlineStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        val limits = listOf(64, 128, 256)
                        val selectedLimit = limits.indexOf(state.settings.browseCacheLimitMb).let { if (it >= 0) it else 1 }
                        PillSegmentedRow(
                            options = limits.map { "$it MB" },
                            selectedIndex = selectedLimit,
                            onSelected = { viewModel.setBrowseCacheLimitMb(limits[it]) },
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = viewModel::clearBrowseCache,
                                enabled = state.tileStats.unpinnedTiles > 0,
                                shape = CircleShape,
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Clear browse cache")
                            }
                            OutlinedButton(
                                onClick = viewModel::cleanupStaleCaches,
                                shape = CircleShape,
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Clean stale data")
                            }
                        }
                    }
                }
            }

            val offlineRoutes = state.routes.filter { it.offlineState != OfflineState.NONE }
            if (offlineRoutes.isNotEmpty()) {
                item(key = "offline_routes") {
                    SectionCard {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "OFFLINE ROUTES",
                                    style = OverlineStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::clearAllOffline) { Text("Clear all") }
                            }
                            Spacer(Modifier.height(4.dp))
                            for (route in offlineRoutes) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            route.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val detail = when (route.offlineState) {
                                            OfflineState.READY -> "Offline · ${RouteFormat.bytes(route.offlineBytes)}"
                                            OfflineState.FAILED -> route.offlineError ?: "Download failed"
                                            else -> route.offlineState.label
                                        }
                                        Text(
                                            detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (route.offlineState == OfflineState.FAILED) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (route.offlineState == OfflineState.FAILED) {
                                        TextButton(onClick = { viewModel.retryOffline(route.id) }) { Text("Retry") }
                                    }
                                    TextButton(onClick = { viewModel.clearOffline(route.id) }) { Text("Clear") }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "samples") {
                SectionCard {
                    Column {
                        Text("SAMPLE DATA", style = OverlineStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Sample routes are not installed automatically. Import the bundled Blackstrap and Highland GPX routes only when you want to try the app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        FilledTonalButton(onClick = viewModel::importSampleRoutes, shape = CircleShape) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Import sample routes")
                        }
                    }
                }
            }

            item(key = "about") {
                SectionCard {
                    Column {
                        Text("ABOUT", style = OverlineStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text("map-app 0.1.0", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Offline-first outdoor map configured by profiles.yaml. Map data © OpenStreetMap contributors. Terrain: Mapzen / AWS Elevation Tiles.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        val editorKey = yamlEditorKey
        if (editorKey != null) {
            Dialog(
                onDismissRequest = { if (!savingYaml) yamlEditorKey = null },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Edit $editorKey YAML", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Profile presets, map sources/theme, POI categories, offline ranges and layers. Layer order and enabled toggles are edited in Map → Layer settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = yamlText,
                            onValueChange = {
                                yamlText = it
                                yamlError = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            textStyle = MaterialTheme.typography.bodySmall,
                        )
                        yamlError?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = { yamlEditorKey = null }, enabled = !savingYaml) { Text("Cancel") }
                            Button(
                                onClick = {
                                    savingYaml = true
                                    viewModel.saveProfileYaml(editorKey, yamlText) { result ->
                                        savingYaml = false
                                        if (result.isSuccess) {
                                            yamlEditorKey = null
                                        } else {
                                            yamlError = result.exceptionOrNull()?.message ?: "Invalid YAML"
                                        }
                                    }
                                },
                                enabled = !savingYaml,
                            ) { Text("Save") }
                        }
                    }
                }
            }
        }
    }
}
