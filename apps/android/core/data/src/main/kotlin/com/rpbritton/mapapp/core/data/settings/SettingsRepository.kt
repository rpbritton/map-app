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
import com.rpbritton.mapapp.core.model.DistanceUnits
import com.rpbritton.mapapp.core.model.MapCameraState
import com.rpbritton.mapapp.core.model.ProfileSettings
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import com.rpbritton.mapapp.core.model.layer.mergeMissingLayers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(
    context: Context,
    private val catalog: SportProfileCatalog? = null,
) {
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

    suspend fun setUnits(profileKey: String, units: DistanceUnits) = mutate { settings ->
        settings.updateProfile(profileKey) { it.copy(units = units) }
    }

    /** Persists the user's customized layer stack for one profile YAML. */
    suspend fun setLayerStack(profileKey: String, layers: List<MapLayerInstance>) = mutate { settings ->
        settings.updateProfile(profileKey) { it.copy(layerStack = layers) }
    }

    suspend fun setLastRouteId(routeId: String?) = mutate { it.copy(lastRouteId = routeId) }

    suspend fun setMapCamera(camera: MapCameraState) = mutate { it.copy(mapCamera = camera) }

    suspend fun setLastTab(tab: String) = mutate { it.copy(lastTab = tab) }

    suspend fun setBrowseCacheLimitMb(mb: Int) = mutate { it.copy(browseCacheLimitMb = mb) }

    suspend fun setMapSourceRevision(revision: String) = mutate { it.copy(mapSourceRevision = revision) }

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
            // Earlier stored stacks used HeatmapLayerConfig ("type":"heatmap") and named URL
            // selectors ("period"/"url_key"). Migrate to the generic raster layer; url_key is now
            // ignored because cache identity is derived from tile_url.
            val migrated = encoded
                .replace("\"type\":\"heatmap\"", "\"type\":\"raster\"")
                .replace("\"type\":\"topo\"", "\"type\":\"basemap\"")
                .replace("\"period\":", "\"url_key\":")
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
                val migrated = raw
                    .replace("\"type\":\"heatmap\"", "\"type\":\"raster\"")
                    .replace("\"type\":\"topo\"", "\"type\":\"basemap\"")
                    .replace("\"period\":", "\"url_key\":")
                runCatching { json.decodeFromString(legacyLayerStacksSerializer, migrated) }.getOrDefault(emptyMap())
            }
            .orEmpty()
        val profileSettings = LinkedHashMap<String, ProfileSettings>()
        for ((profileKey, layers) in legacyStacks) {
            profileSettings[profileKey] = (profileSettings[profileKey] ?: ProfileSettings()).copy(layerStack = layers)
        }
        val active = profileSettings[activeKey] ?: ProfileSettings()
        profileSettings[activeKey] = active.copy(
            offlineBufferKm = prefs[KEY_LEGACY_BUFFER_KM],
        )
        return migrateLegacyLayers(
            AppSettings(
                activeProfileKey = activeKey,
                profileSettings = profileSettings,
            ),
        ).normalized()
    }

    internal fun migrateLegacyLayers(settings: AppSettings): AppSettings =
        migrateLegacyLayers(settings, catalog)

    /** One-way migrations for saved layer stacks; runs once per [AppSettings.LAYER_MIGRATION_VERSION]. */
    private fun migrateLegacyLayers(settings: AppSettings, catalog: SportProfileCatalog?): AppSettings {
        if (settings.layerMigrationVersion >= AppSettings.LAYER_MIGRATION_VERSION) return settings
        val migratedProfiles = settings.profileSettings.mapValues { (_, profileSettings) ->
            val stack = profileSettings.layerStack ?: return@mapValues profileSettings
            val usesLegacyRaster = stack.any { layer ->
                val config = layer.config as? RasterLayerConfig ?: return@any false
                layer.id.startsWith("heatmap-")
            }
            if (usesLegacyRaster) {
                return@mapValues profileSettings.copy(layerStack = null)
            }
            val active = stack.filterNot { layer ->
                val config = layer.config
                config is SegmentsLayerConfig
            }
            val migrated = active.map { layer ->
                when (val config = layer.config) {
                    is BasemapLayerConfig -> if (layer.id == "topo" && active.none { it.id == "basemap" }) {
                        layer.copy(id = "basemap", title = if (layer.title == "Topo map") "OpenFreeMap" else layer.title)
                    } else {
                        layer
                    }
                    is RasterLayerConfig -> if (config.tileUrl.contains("/weeklyheat/") && config.colorPreset != "weekly") {
                        layer.copy(
                            config = config.copy(
                                colorPreset = "weekly",
                                opacity = if (config.opacity == 0.62) 1.0 else config.opacity,
                            ),
                        )
                    } else {
                        layer
                    }
                    else -> layer
                }
            }
            if (migrated == stack) profileSettings else profileSettings.copy(layerStack = migrated)
        }
        val withBundledLayers = if (catalog == null) {
            migratedProfiles
        } else {
            migratedProfiles.mapValues { (key, profileSettings) ->
                val stack = profileSettings.layerStack ?: return@mapValues profileSettings
                val profile = catalog.profileOrNull(key) ?: return@mapValues profileSettings
                val merged = mergeMissingLayers(stack, profile.layers)
                if (merged == stack) profileSettings else profileSettings.copy(layerStack = merged)
            }
        }
        return settings.copy(
            profileSettings = withBundledLayers,
            layerMigrationVersion = AppSettings.LAYER_MIGRATION_VERSION,
        )
    }

    private companion object {
        val KEY_SETTINGS = stringPreferencesKey("app_settings_v2")
        val KEY_LEGACY_ACTIVE_PROFILE = stringPreferencesKey("sport_profile")
        val KEY_LEGACY_MAPPING = stringPreferencesKey("difficulty_mapping")
        val KEY_LEGACY_BUFFER_KM = intPreferencesKey("offline_buffer_km")
        val KEY_LEGACY_LAYER_STACKS = stringPreferencesKey("layer_stacks")
    }
}
