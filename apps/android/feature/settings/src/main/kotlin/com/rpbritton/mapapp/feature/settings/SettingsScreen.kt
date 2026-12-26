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
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rpbritton.mapapp.core.designsystem.components.ScreenHeader
import com.rpbritton.mapapp.core.designsystem.components.SectionCard
import com.rpbritton.mapapp.core.designsystem.components.StatTile
import com.rpbritton.mapapp.core.designsystem.theme.OverlineStyle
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
                ScreenHeader(
                    title = "Settings",
                    subtitle = "profiles.yaml, storage and app info.",
                )
            }

            item(key = "profiles") {
                val catalog = state.catalog
                val activeProfile = catalog?.profile(state.settings.activeProfileKey)
                SectionCard {
                    Column {
                        Text("PROFILES FILE", style = OverlineStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "profiles.yaml",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val profileCount = catalog?.profiles?.size ?: 0
                        Text(
                            "$profileCount profiles · ${state.importedKeys.size} imported" +
                                (activeProfile?.let { " · active: ${it.title}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (activeProfile?.tagline?.isNotBlank() == true) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                activeProfile.tagline,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Built-in profiles live together in the bundled profiles.yaml. Imported profiles are saved together in your app's profiles.yaml — never as separate files. Edit the active profile's layers, route placement, POI colours, heatmap presets/URLs and shared sign-in settings in Map → Layer settings.",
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
                                Text("Export profile", maxLines = 1)
                            }
                        }
                        val imported = state.importedKeys
                        if (imported.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "IN YOUR PROFILES.YAML",
                                style = OverlineStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${state.tileStats.pinnedTiles} pinned tiles · ${state.tileStats.unpinnedTiles} browse-cache tiles",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = viewModel::clearBrowseCache,
                            enabled = state.tileStats.unpinnedTiles > 0,
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Clear browse cache")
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
                            "Offline-first outdoor map driven by profiles.yaml. Map tiles © OpenStreetMap contributors. Terrain: Mapzen / AWS Elevation Tiles (terrarium). Demo tiles cover Blackstrap Hill / Falmouth, Maine and Highland Mountain Bike Park, New Hampshire.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
