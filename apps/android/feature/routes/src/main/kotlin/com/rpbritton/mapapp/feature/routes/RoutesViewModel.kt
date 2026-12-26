package com.rpbritton.mapapp.feature.routes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.route.RouteRepository
import com.rpbritton.mapapp.core.data.settings.SettingsRepository
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.OfflineState
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface RoutesEvent {
    data class OpenRoute(val routeId: String) : RoutesEvent
    data class ShareFile(val file: File) : RoutesEvent
    data class Message(val text: String) : RoutesEvent
}

data class RoutesUiState(
    val routes: List<Route> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val catalog: SportProfileCatalog? = null,
    val tracks: Map<String, GpxTrack> = emptyMap(),
    val loaded: Boolean = false,
) {
    val offlineCount: Int get() = routes.count { it.offlineState == OfflineState.READY }
    val totalOfflineBytes: Long get() = routes.sumOf { if (it.isOffline) it.offlineBytes else 0L }
}

class RoutesViewModel(
    private val routeRepository: RouteRepository,
    private val settingsRepository: SettingsRepository,
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(RoutesUiState(catalog = profileRepository.catalog.value))
    val state: StateFlow<RoutesUiState> = _state.asStateFlow()

    private val _events = Channel<RoutesEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            routeRepository.routes.collect { routes ->
                val ids = routes.mapTo(HashSet()) { it.id }
                _state.update { state ->
                    state.copy(
                        routes = routes,
                        loaded = true,
                        tracks = state.tracks.filterKeys { it in ids },
                    )
                }
                val missing = routes.filter { it.id !in _state.value.tracks }
                if (missing.isNotEmpty()) {
                    val loadedTracks = coroutineScope {
                        missing.map { route ->
                            async { routeRepository.loadTrack(route.id)?.let { route.id to it } }
                        }.awaitAll().filterNotNull().toMap()
                    }
                    if (loadedTracks.isNotEmpty()) {
                        _state.update { it.copy(tracks = it.tracks + loadedTracks) }
                    }
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            profileRepository.catalog.collect { catalog ->
                _state.update { it.copy(catalog = catalog) }
            }
        }
    }

    /** Imports a user-picked GPX file from device storage. */
    fun importLocalFile(fileName: String, bytes: ByteArray) {
        viewModelScope.launch {
            runCatching { routeRepository.importLocalFile(fileName, bytes) }
                .onSuccess { route ->
                    _events.send(RoutesEvent.Message("Added ${route.name}"))
                    _events.send(RoutesEvent.OpenRoute(route.id))
                }
                .onFailure { error ->
                    _events.send(RoutesEvent.Message("Import failed: ${error.message ?: "invalid GPX"}"))
                }
        }
    }

    fun toggleOffline(route: Route) {
        val active = route.offlineState == OfflineState.READY ||
            route.offlineState == OfflineState.QUEUED ||
            route.offlineState == OfflineState.DOWNLOADING
        viewModelScope.launch {
            routeRepository.setOffline(route.id, enabled = !active)
        }
    }

    fun renameRoute(route: Route, name: String) {
        viewModelScope.launch {
            if (routeRepository.rename(route.id, name)) {
                _events.send(RoutesEvent.Message("Renamed to ${name.trim()}"))
            } else {
                _events.send(RoutesEvent.Message("Could not rename route"))
            }
        }
    }

    fun deleteRoute(route: Route) {
        viewModelScope.launch {
            if (!routeRepository.delete(route.id)) {
                _events.send(RoutesEvent.Message("Could not delete route"))
                return@launch
            }
            if (_state.value.settings.lastRouteId == route.id) {
                settingsRepository.setLastRouteId(null)
            }
            _events.send(RoutesEvent.Message("Deleted ${route.name}"))
        }
    }

    fun shareRoute(route: Route) {
        viewModelScope.launch {
            val file = routeRepository.gpxFile(route.id)
            if (file != null) {
                _events.send(RoutesEvent.ShareFile(file))
            } else {
                _events.send(RoutesEvent.Message("GPX file unavailable"))
            }
        }
    }

    companion object {
        fun factory(
            routeRepository: RouteRepository,
            settingsRepository: SettingsRepository,
            profileRepository: ProfileRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { RoutesViewModel(routeRepository, settingsRepository, profileRepository) }
        }
    }
}
