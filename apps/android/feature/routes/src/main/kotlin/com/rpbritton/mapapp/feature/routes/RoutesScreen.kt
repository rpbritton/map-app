package com.rpbritton.mapapp.feature.routes

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rpbritton.mapapp.core.data.gpx.GpxFileReader
import com.rpbritton.mapapp.core.designsystem.components.OfflineToggleRow
import com.rpbritton.mapapp.core.designsystem.components.RouteStatsInline
import com.rpbritton.mapapp.core.designsystem.components.ScreenHeader
import com.rpbritton.mapapp.core.map.AssetStyleSource
import com.rpbritton.mapapp.core.map.MapStyleComposer
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.RouteFormat
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.layer.activeRouteConfig
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RoutesScreen(
    viewModel: RoutesViewModel,
    tileBaseUrl: String,
    glyphBaseUrl: String,
    mapSourceRevision: String,
    onOpenRoute: (String) -> Unit,
    onShareFile: (File) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<Route?>(null) }
    var deleteTarget by remember { mutableStateOf<Route?>(null) }
    val filteredRoutes = remember(state.routes, query) { filterRoutes(state.routes, query) }
    val styleSource = remember(context) { AssetStyleSource(context) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is RoutesEvent.OpenRoute -> onOpenRoute(event.routeId)
                is RoutesEvent.ShareFile -> onShareFile(event.file)
                is RoutesEvent.Message -> scope.launch { snackbarHostState.showSnackbar(event.text) }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val file = withContext(Dispatchers.IO) {
                    GpxFileReader.read(context, uri, context.contentResolver.getType(uri))
                }
                if (file != null) {
                    viewModel.importLocalFile(file.first, file.second)
                } else {
                    snackbarHostState.showSnackbar("Could not read that file as GPX")
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding(),
        ) {
            ScreenHeader(
                title = "Routes",
                subtitle = buildString {
                    if (query.isBlank()) {
                        append("${state.routes.size} routes")
                    } else {
                        append("${filteredRoutes.size} of ${state.routes.size} routes")
                    }
                    if (state.offlineCount > 0) {
                        append(" · ${state.offlineCount} offline · ${RouteFormat.bytes(state.totalOfflineBytes)}")
                    }
                },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Import GPX")
                    }
                },
            )
            RouteSearchBar(
                query = query,
                onQueryChange = { query = it },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            LibraryTab(
                state = state,
                routes = filteredRoutes,
                query = query,
                tileBaseUrl = tileBaseUrl,
                glyphBaseUrl = glyphBaseUrl,
                mapSourceRevision = mapSourceRevision,
                styleSource = styleSource,
                onOpenRoute = onOpenRoute,
                onShare = viewModel::shareRoute,
                onToggleOffline = viewModel::toggleOffline,
                onRetryOffline = viewModel::toggleOffline,
                onRename = { renameTarget = it },
                onDelete = { deleteTarget = it },
                onImport = { importLauncher.launch(arrayOf("*/*")) },
            )
        }
    }

    renameTarget?.let { route ->
        RenameRouteDialog(
            route = route,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                viewModel.renameRoute(route, name)
                renameTarget = null
            },
        )
    }
    deleteTarget?.let { route ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete route?") },
            text = { Text("“${route.name}” and its offline cache will be removed from this device.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteRoute(route)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RouteSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    SearchBar(
        inputField = {
            SearchBarDefaults.InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = { focusManager.clearFocus() },
                expanded = false,
                onExpandedChange = {},
                placeholder = {
                    Text(
                        text = "Search routes",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )
        },
        expanded = false,
        onExpandedChange = {},
        modifier = modifier.fillMaxWidth(),
        colors = SearchBarDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        tonalElevation = 3.dp,
        shadowElevation = 0.dp,
    ) {}
}

private fun filterRoutes(routes: List<Route>, query: String): List<Route> {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return routes
    return routes.filter { route ->
        val haystack = buildString {
            append(route.name)
            route.description?.takeIf { it.isNotBlank() }?.let { append(' ').append(it) }
        }.lowercase()
        tokens.all { it in haystack }
    }
}

@Composable
private fun LibraryTab(
    state: RoutesUiState,
    routes: List<Route>,
    query: String,
    tileBaseUrl: String,
    glyphBaseUrl: String,
    mapSourceRevision: String,
    styleSource: AssetStyleSource,
    onOpenRoute: (String) -> Unit,
    onShare: (Route) -> Unit,
    onToggleOffline: (Route) -> Unit,
    onRetryOffline: (Route) -> Unit,
    onRename: (Route) -> Unit,
    onDelete: (Route) -> Unit,
    onImport: () -> Unit,
) {
    if (state.routes.isEmpty() && state.loaded) {
        EmptyLibrary(onImport = onImport)
        return
    }
    if (routes.isEmpty() && query.isNotBlank()) {
        EmptySearch(query = query)
        return
    }
    val catalog = state.catalog ?: return
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(routes, key = { it.id }) { route ->
            Box(Modifier.animateItem()) {
                RouteCard(
                    route = route,
                    track = state.tracks[route.id],
                    settings = state.settings,
                    catalog = catalog,
                    tileBaseUrl = tileBaseUrl,
                    glyphBaseUrl = glyphBaseUrl,
                    mapSourceRevision = mapSourceRevision,
                    styleSource = styleSource,
                    onClick = { onOpenRoute(route.id) },
                    onShare = { onShare(route) },
                    onToggleOffline = { onToggleOffline(route) },
                    onRetryOffline = { onRetryOffline(route) },
                    onRename = { onRename(route) },
                    onDelete = { onDelete(route) },
                )
            }
        }
    }
}

@Composable
private fun RouteCard(
    route: Route,
    track: GpxTrack?,
    settings: AppSettings,
    catalog: SportProfileCatalog,
    tileBaseUrl: String,
    glyphBaseUrl: String,
    mapSourceRevision: String,
    styleSource: AssetStyleSource,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onToggleOffline: () -> Unit,
    onRetryOffline: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val profile = catalog.profile(settings.activeProfileKey)
    val profileSettings = settings.settingsFor(profile.key)
    val layers = remember(profile.key, profileSettings.layerStack) { settings.layersFor(profile) }
    val mapping = remember(route.bounds) {
        catalog.resolvedDifficultyMapping(SportProfileCatalog.AUTO_MAPPING_KEY, route.bounds.center)
    }
    val routePreviewStyle = remember(profile.key, layers, mapping.key, tileBaseUrl, glyphBaseUrl, mapSourceRevision) {
        MapStyleComposer.compose(
            source = styleSource,
            profile = profile,
            layers = layers,
            tileBaseUrl = tileBaseUrl,
            glyphBaseUrl = glyphBaseUrl,
            mapping = mapping,
            mapSourceRevision = mapSourceRevision,
        )
    }
    val routeConfig = remember(layers) { layers.activeRouteConfig() }
    val units = settings.unitsFor(profile)
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            RouteMapPreview(
                route = route,
                track = track,
                styleJson = routePreviewStyle,
                theme = profile.mapTheme,
                routeConfig = routeConfig,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(154.dp),
            )
            Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = route.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Route actions", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Share GPX") },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onShare()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onRename()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
                route.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                 Spacer(Modifier.height(8.dp))
                 RouteStatsInline(route, units)
                 Spacer(Modifier.height(6.dp))
                OfflineToggleRow(
                    route = route,
                    onToggle = onToggleOffline,
                    onRetry = onRetryOffline,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun RenameRouteDialog(
    route: Route,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(route.id) { mutableStateOf(route.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename route") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Route name") },
                singleLine = true,
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun EmptySearch(query: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "No routes found",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "No matches for \"${query.trim()}\"",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Terrain, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(42.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text("No routes yet", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Open a GPX with map-app or import one from device storage.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Button(onClick = onImport) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Import GPX")
        }
    }
}

