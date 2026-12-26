package com.rpbritton.mapapp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rpbritton.mapapp.core.data.DataGraph
import com.rpbritton.mapapp.feature.map.MapScreen
import com.rpbritton.mapapp.feature.map.MapViewModel
import com.rpbritton.mapapp.feature.routes.RoutesScreen
import com.rpbritton.mapapp.feature.routes.RoutesViewModel
import com.rpbritton.mapapp.feature.settings.SettingsScreen
import com.rpbritton.mapapp.feature.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private object Destinations {
    const val ROUTES = "routes"
    const val MAP = "map"
    const val SETTINGS = "settings"
}

private data class TopTab(val route: String, val label: String, val icon: ImageVector)

private val topTabs = listOf(
    TopTab(Destinations.ROUTES, "Routes", Icons.Rounded.Route),
    TopTab(Destinations.MAP, "Map", Icons.Rounded.Map),
    TopTab(Destinations.SETTINGS, "Settings", Icons.Rounded.Settings),
)

@Composable
fun MapApp(container: DataGraph) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    var authOverlay by remember { mutableStateOf(false) }
    val showBottomBar = topTabs.any { it.route == currentRoute } && !authOverlay
    val mapFocus by container.mapFocus.collectAsStateWithLifecycle()
    val pendingRouteOpen by container.pendingRouteOpen.collectAsStateWithLifecycle()
    val mapSourceRevision by container.mapSourceRevision.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var navRestored by rememberSaveable { mutableStateOf(false) }
    val navigateTopLevel: (String) -> Unit = { route ->
        navController.navigateTopLevel(route)
        scope.launch { container.settingsRepository.setLastTab(route) }
    }

    LaunchedEffect(Unit) {
        if (!navRestored) {
            navRestored = true
            val lastTab = runCatching { container.settingsRepository.settings.first().lastTab }.getOrNull()
            if (lastTab != null && topTabs.any { it.route == lastTab } && lastTab != Destinations.ROUTES) {
                // Wait for NavHost to install its graph before navigating from restored state.
                navController.currentBackStackEntryFlow.first()
                withContext(Dispatchers.Main.immediate) { navController.navigateTopLevel(lastTab) }
            }
        }
    }

    LaunchedEffect(pendingRouteOpen) {
        if (pendingRouteOpen != null) {
            navController.currentBackStackEntryFlow.first()
            withContext(Dispatchers.Main.immediate) { navigateTopLevel(Destinations.MAP) }
            container.pendingRouteOpen.value = null
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                FloatingNavBar(currentRoute = currentRoute) { route ->
                    navigateTopLevel(route)
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Destinations.ROUTES,
            modifier = Modifier.fillMaxSize(),
            enterTransition = { fadeIn(tween(240)) + slideInHorizontally(tween(300)) { it / 14 } },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { it / 14 } },
        ) {
            composable(Destinations.ROUTES) {
                val viewModel: RoutesViewModel = viewModel(
                    factory = RoutesViewModel.factory(
                        container.routeRepository,
                        container.settingsRepository,
                        container.profileRepository,
                    ),
                )
                Box(Modifier.fillMaxSize().padding(padding)) {
                    RoutesScreen(
                        viewModel = viewModel,
                        tileBaseUrl = container.tileBaseUrl,
                        glyphBaseUrl = container.glyphBaseUrl,
                        mapSourceRevision = mapSourceRevision,
                        onOpenRoute = { routeId ->
                            container.mapFocus.value = routeId
                            navigateTopLevel(Destinations.MAP)
                        },
                        onShareFile = { file -> GpxShare.launch(context, file) },
                    )
                }
            }
            composable(Destinations.MAP) {
                val viewModel: MapViewModel = viewModel(
                    factory = MapViewModel.factory(
                        container.routeRepository,
                        container.settingsRepository,
                        container.profileRepository,
                        container.overlayRepository,
                        container.cookieStore,
                        container.trailProfileProvider,
                    ),
                )
                MapScreen(
                    viewModel = viewModel,
                    tileBaseUrl = container.tileBaseUrl,
                    glyphBaseUrl = container.glyphBaseUrl,
                    mapSourceRevision = mapSourceRevision,
                    locationRepository = container.locationRepository,
                    focusRouteId = mapFocus,
                    onFocusConsumed = { container.mapFocus.value = null },
                    bottomContentPadding = padding.calculateBottomPadding(),
                    onLoginActiveChanged = { authOverlay = it },
                )
            }
            composable(Destinations.SETTINGS) {
                val viewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.factory(
                        container.settingsRepository,
                        container.profileRepository,
                        container.tileStore,
                        container.routeRepository,
                        container::importSampleRoutes,
                        container.mapSourceRepository,
                    ),
                )
                Box(Modifier.fillMaxSize().padding(padding)) {
                    SettingsScreen(viewModel = viewModel)
                }
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Voice-player style floating pill navigation bar: label shown for the active tab only. */
@Composable
private fun FloatingNavBar(currentRoute: String?, onNavigate: (String) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tab in topTabs) {
                    val selected = currentRoute == tab.route
                    val container by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        animationSpec = tween(240),
                        label = "nav-tab-bg",
                    )
                    val content by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(240),
                        label = "nav-tab-fg",
                    )
                    Surface(
                        onClick = { onNavigate(tab.route) },
                        shape = CircleShape,
                        color = container,
                        contentColor = content,
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(20.dp))
                            AnimatedVisibility(
                                visible = selected,
                                enter = fadeIn(tween(220)) + expandHorizontally(tween(260)),
                                exit = fadeOut(tween(120)) + shrinkHorizontally(tween(180)),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.width(7.dp))
                                    Text(tab.label, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
