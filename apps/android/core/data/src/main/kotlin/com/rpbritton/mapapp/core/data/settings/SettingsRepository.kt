package com.rpbritton.mapapp.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.ProfileSettings
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsDataStore
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val defaults = AppSettings()
    private val settingsSerializer = AppSettings.serializer()
    private val legacyLayerStacksSerializer = MapSerializer(String.serializer(), ListSerializer(MapLayerInstance.serializer()))

    val settings: Flow<AppSettings> = store.data.map(::decode)

    suspend fun setActiveProfileKey(key: String) = mutate { it.copy(activeProfileKey = key) }

    suspend fun setOfflineBufferKm(profileKey: String, km: Int) = mutate { settings ->
        settings.updateProfile(profileKey) { it.copy(offlineBufferKm = km) }
    }

    /** Persists the user's customized layer stack for one profile YAML. */
    suspend fun setLayerStack(profileKey: String, layers: List<MapLayerInstance>) = mutate { settings ->
        settings.updateProfile(profileKey) { it.copy(layerStack = layers) }
    }

    private suspend fun mutate(transform: (AppSettings) -> AppSettings): Unit {
        store.edit { prefs ->
            val next = transform(decode(prefs)).normalized()
            prefs[KEY_SETTINGS] = json.encodeToString(settingsSerializer, next)
            // Legacy keys are fully represented by the v2 document now.
            prefs.remove(KEY_LEGACY_ACTIVE_PROFILE)
            prefs.remove(KEY_LEGACY_MAPPING)
            prefs.remove(KEY_LEGACY_BUFFER_KM)
            prefs.remove(KEY_LEGACY_LAYER_STACKS)
        }
    }

    private fun decode(prefs: Preferences): AppSettings {
        val encoded = prefs[KEY_SETTINGS]
        if (encoded != null) {
            // Earlier stored stacks serialized HeatmapLayerConfig's named URL selector as
            // "period"; it is now the arbitrary "url_key". Migrate the JSON shape on read.
            val migrated = encoded.replace("\"period\":", "\"url_key\":")
            return runCatching { json.decodeFromString(settingsSerializer, migrated) }
                .map(::migrateLegacyLayers)
                .getOrDefault(defaults)
                .normalized()
        }
        return decodeLegacy(prefs)
    }

    /** Migrates the pre-profile-settings layout into the nested v2 model on first write/read. */
    private fun decodeLegacy(prefs: Preferences): AppSettings {
        val hasLegacy = prefs[KEY_LEGACY_ACTIVE_PROFILE] != null ||
            prefs[KEY_LEGACY_MAPPING] != null ||
            prefs[KEY_LEGACY_BUFFER_KM] != null ||
            prefs[KEY_LEGACY_LAYER_STACKS] != null
        if (!hasLegacy) return defaults
        val activeKey = prefs[KEY_LEGACY_ACTIVE_PROFILE] ?: defaults.activeProfileKey
        val legacyStacks = prefs[KEY_LEGACY_LAYER_STACKS]
            ?.let { raw ->
                val migrated = raw.replace("\"period\":", "\"url_key\":")
                runCatching { json.decodeFromString(legacyLayerStacksSerializer, migrated) }.getOrDefault(emptyMap())
            }
            .orEmpty()
        val profileSettings = LinkedHashMap<String, ProfileSettings>()
        for ((profileKey, layers) in legacyStacks) {
            profileSettings[profileKey] = (profileSettings[profileKey] ?: ProfileSettings()).copy(layerStack = layers)
        }
        val active = profileSettings[activeKey] ?: ProfileSettings()
        profileSettings[activeKey] = active.copy(
            offlineBufferKm = (prefs[KEY_LEGACY_BUFFER_KM] ?: ProfileSettings.DEFAULT_BUFFER_KM)
                .coerceIn(ProfileSettings.MIN_BUFFER_KM, ProfileSettings.MAX_BUFFER_KM),
        )
        return migrateLegacyLayers(
            AppSettings(
                activeProfileKey = activeKey,
                profileSettings = profileSettings,
            ),
        ).normalized()
    }

    /** Converts pre-segments saved stacks from the legacy trail-hints arrows layer. */
    private fun migrateLegacyLayers(settings: AppSettings): AppSettings {
        var changed = false
        val migratedProfiles = settings.profileSettings.mapValues { (_, profileSettings) ->
            val stack = profileSettings.layerStack ?: return@mapValues profileSettings
            val migrated = stack.map { layer ->
                val config = layer.config
                if (config is ArrowsLayerConfig && config.source != ArrowsLayerConfig.SOURCE_OSM_ONEWAY) {
                    changed = true
                    layer.copy(
                        id = if (layer.id == "trail-hints") "segments" else layer.id,
                        title = if (layer.title == "Trail hints") "Segments" else layer.title,
                        config = SegmentsLayerConfig(
                            opacity = config.opacity,
                            spacingPx = config.spacingPx ?: 65,
                        ),
                    )
                } else {
                    layer
                }
            }
            if (migrated == stack) profileSettings else profileSettings.copy(layerStack = migrated)
        }
        return if (changed) settings.copy(profileSettings = migratedProfiles) else settings
    }

    private companion object {
        val KEY_SETTINGS = stringPreferencesKey("app_settings_v2")
        val KEY_LEGACY_ACTIVE_PROFILE = stringPreferencesKey("sport_profile")
        val KEY_LEGACY_MAPPING = stringPreferencesKey("difficulty_mapping")
        val KEY_LEGACY_BUFFER_KM = intPreferencesKey("offline_buffer_km")
        val KEY_LEGACY_LAYER_STACKS = stringPreferencesKey("layer_stacks")
    }
}
