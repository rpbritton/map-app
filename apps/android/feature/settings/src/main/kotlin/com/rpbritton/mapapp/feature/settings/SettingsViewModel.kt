package com.rpbritton.mapapp.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.route.RouteRepository
import com.rpbritton.mapapp.core.data.settings.SettingsRepository
import com.rpbritton.mapapp.core.data.tiles.ImportedMapFile
import com.rpbritton.mapapp.core.data.tiles.MapSourceRepository
import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.Route
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileStoreStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val catalog: SportProfileCatalog? = null,
    val importedKeys: Set<String> = emptySet(),
    val tileStats: TileStoreStats = TileStoreStats(0, 0, 0, 0),
    val routes: List<Route> = emptyList(),
    val mapSources: Map<String, ImportedMapFile> = emptyMap(),
    val message: String? = null,
)

/** Global app settings only: profile YAML management, storage and about. */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val profileRepository: ProfileRepository,
    private val tileStore: TileStore,
    private val routeRepository: RouteRepository,
    private val sampleImporter: suspend () -> Int,
    private val mapSourceRepository: MapSourceRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        SettingsUiState(
            catalog = profileRepository.catalog.value,
            importedKeys = profileRepository.importedKeys.value,
        ),
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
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
        viewModelScope.launch {
            profileRepository.importedKeys.collect { keys ->
                _state.update { it.copy(importedKeys = keys) }
            }
        }
        viewModelScope.launch {
            routeRepository.routes.collect { routes ->
                _state.update { it.copy(routes = routes) }
            }
        }
        viewModelScope.launch {
            mapSourceRepository.imported.collect { imported ->
                _state.update { it.copy(mapSources = imported) }
            }
        }
        refreshStats()
    }

    fun refreshStats() {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) { tileStore.stats() }
            _state.update { it.copy(tileStats = stats) }
        }
    }

    fun setBrowseCacheLimitMb(mb: Int) {
        viewModelScope.launch {
            settingsRepository.setBrowseCacheLimitMb(mb)
            val removed = withContext(Dispatchers.IO) { tileStore.evictUnpinned(mb * 1024L * 1024L) }
            refreshStats()
            _state.update {
                it.copy(message = if (removed > 0) "Trimmed $removed cached tiles" else "Cache limit set to $mb MB")
            }
        }
    }

    fun clearAllOffline() {
        viewModelScope.launch {
            val cleared = withContext(Dispatchers.IO) { routeRepository.clearAllOffline() }
            refreshStats()
            _state.update { it.copy(message = if (cleared > 0) "Cleared offline data for $cleared route(s)" else "No offline routes") }
        }
    }

    fun retryOffline(routeId: String) {
        viewModelScope.launch { routeRepository.setOffline(routeId, enabled = true) }
    }

    fun clearOffline(routeId: String) {
        viewModelScope.launch {
            routeRepository.setOffline(routeId, enabled = false)
            refreshStats()
        }
    }

    fun cleanupStaleCaches() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                routeRepository.reconcile()
                tileStore.clearUnpinned()
            }
            refreshStats()
            _state.update { it.copy(message = "Cleaned stale offline data and cached tiles") }
        }
    }

    fun importMapData(source: String, uri: Uri) {
        viewModelScope.launch {
            mapSourceRepository.importMbtiles(source, uri)
                .onSuccess { imported ->
                    refreshStats()
                    _state.update { state -> state.copy(message = "Imported ${imported.file.name}") }
                }
                .onFailure { error ->
                    _state.update { it.copy(message = "Map import failed: ${error.message ?: "invalid MBTiles"}") }
                }
        }
    }

    fun removeMapData(source: String) {
        viewModelScope.launch {
            val removed = mapSourceRepository.removeMbtiles(source)
            refreshStats()
            _state.update { it.copy(message = if (removed) "Removed imported map data" else "No imported map data") }
        }
    }

    fun importSampleRoutes() {
        viewModelScope.launch {
            val added = runCatching { sampleImporter() }.getOrElse { error ->
                _state.update { it.copy(message = "Sample import failed: ${error.message ?: "unavailable"}") }
                return@launch
            }
            _state.update {
                it.copy(message = if (added > 0) "Imported $added sample routes" else "Sample routes are already imported")
            }
        }
    }

    fun clearBrowseCache() {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { tileStore.clearUnpinned() }
            val stats = withContext(Dispatchers.IO) { tileStore.stats() }
            _state.update {
                it.copy(
                    tileStats = stats,
                    message = if (removed > 0) "Cleared $removed cached tiles" else "Browse cache is already empty",
                )
            }
        }
    }

    /** Imports one or more profiles into profiles.yaml and switches to the first on success. */
    fun importProfile(yaml: String) {
        viewModelScope.launch {
            profileRepository.importProfiles(yaml)
                .onSuccess { profiles ->
                    val active = profiles.first()
                    settingsRepository.setActiveProfileKey(active.key)
                    val label = if (profiles.size == 1) active.title else "${profiles.size} profiles"
                    _state.update { it.copy(message = "Added $label to profiles.yaml; switched to ${active.title}") }
                }
                .onFailure { error ->
                    _state.update { it.copy(message = "Import failed: ${error.message ?: "invalid profiles.yaml"}") }
                }
        }
    }

    /** Reads the active profile YAML and hands the export payload back to the screen. */
    fun exportActiveProfile(onReady: (fileName: String, yaml: String) -> Unit) {
        viewModelScope.launch {
            val catalog = profileRepository.catalog.value
            val key = catalog.profile(_state.value.settings.activeProfileKey).key
            val yaml = profileRepository.exportProfile(key)
            if (yaml == null) {
                _state.update { it.copy(message = "Could not export profile '$key'") }
            } else {
                onReady("$key.yaml", yaml)
            }
        }
    }

    fun deleteImportedProfile(key: String) {
        viewModelScope.launch {
            if (!profileRepository.deleteImportedProfile(key)) {
                _state.update { it.copy(message = "Built-in profiles cannot be removed") }
                return@launch
            }
            if (_state.value.settings.activeProfileKey == key) {
                val fallback = profileRepository.catalog.value.defaultKey
                settingsRepository.setActiveProfileKey(fallback)
            }
            _state.update { it.copy(message = "Removed profile '$key'") }
        }
    }

    fun loadProfileYaml(onReady: (key: String, yaml: String) -> Unit) {
        viewModelScope.launch {
            val key = profileRepository.catalog.value.profile(_state.value.settings.activeProfileKey).key
            val yaml = profileRepository.exportProfile(key)
            if (yaml == null) {
                _state.update { it.copy(message = "Could not read profile YAML") }
            } else {
                onReady(key, yaml)
            }
        }
    }

    fun saveProfileYaml(key: String, yaml: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val result = profileRepository.replaceProfileYaml(key, yaml).map { }
            result.onSuccess {
                _state.update { it.copy(message = "Saved $key in profiles.yaml") }
            }.onFailure { error ->
                _state.update { it.copy(message = "Profile YAML invalid: ${error.message}") }
            }
            onResult(result)
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            profileRepository: ProfileRepository,
            tileStore: TileStore,
            routeRepository: RouteRepository,
            sampleImporter: suspend () -> Int,
            mapSourceRepository: MapSourceRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    settingsRepository,
                    profileRepository,
                    tileStore,
                    routeRepository,
                    sampleImporter,
                    mapSourceRepository,
                )
            }
        }
    }
}
