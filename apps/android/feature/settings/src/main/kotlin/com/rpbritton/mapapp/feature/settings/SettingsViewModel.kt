package com.rpbritton.mapapp.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.settings.SettingsRepository
import com.rpbritton.mapapp.core.data.tiles.TileStore
import com.rpbritton.mapapp.core.model.AppSettings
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
    val message: String? = null,
)

/** Global app settings only: profile YAML management, storage and about. */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val profileRepository: ProfileRepository,
    private val tileStore: TileStore,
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
        refreshStats()
    }

    fun refreshStats() {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) { tileStore.stats() }
            _state.update { it.copy(tileStats = stats) }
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

    fun consumeMessage() = _state.update { it.copy(message = null) }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            profileRepository: ProfileRepository,
            tileStore: TileStore,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel(settingsRepository, profileRepository, tileStore) }
        }
    }
}
