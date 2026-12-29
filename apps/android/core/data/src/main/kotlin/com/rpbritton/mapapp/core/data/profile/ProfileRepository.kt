package com.rpbritton.mapapp.core.data.profile

import android.content.Context
import com.rpbritton.mapapp.core.model.PoiCategoryDef
import com.rpbritton.mapapp.core.model.ProfilesYaml
import com.rpbritton.mapapp.core.model.RasterColorPreset
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.UserProfilesDocument
import com.rpbritton.mapapp.core.model.layer.mergeMissingLayers
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Owns the map profiles. Built-in profiles come from the bundled `profiles.yaml`; custom profiles,
 * built-in title overrides and built-in removals are stored together in one app-private
 * `profiles.yaml` file (never one file per profile).
 */
class ProfileRepository(
    private val userFile: File,
    private val builtInYaml: String,
    private val difficultyMappingsYaml: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(context: Context) : this(
        userFile = File(context.applicationContext.filesDir, "profiles.yaml"),
        builtInYaml = loadAsset(context.applicationContext, "profiles.yaml"),
        difficultyMappingsYaml = loadAsset(context.applicationContext, "difficulty-mappings.yaml"),
    )

    private val builtInCatalog: SportProfileCatalog =
        SportProfileCatalog.parseYaml(builtInYaml, difficultyMappingsYaml)
    private val builtInKeys: Set<String> = builtInCatalog.profiles.mapTo(HashSet()) { it.key }

    private data class LoadedState(
        val catalog: SportProfileCatalog,
        val importedKeys: Set<String>,
    )

    private val _catalog: MutableStateFlow<SportProfileCatalog>
    val catalog: StateFlow<SportProfileCatalog> get() = _catalog.asStateFlow()

    private val _importedKeys: MutableStateFlow<Set<String>>
    val importedKeys: StateFlow<Set<String>> get() = _importedKeys.asStateFlow()

    init {
        migrateLegacyUserProfiles()
        migrateBuiltInOverrides()
        val loaded = loadState()
        _catalog = MutableStateFlow(loaded.catalog)
        _importedKeys = MutableStateFlow(loaded.importedKeys)
    }

    /** Imports or replaces one or more profiles from a profiles YAML file (including built-ins). */
    suspend fun importProfiles(yaml: String): Result<List<SportProfile>> = withContext(io) {
        runCatching {
            require(yaml.isNotBlank()) { "YAML is empty" }
            val parsed = SportProfileCatalog.parseYaml(yaml, difficultyMappingsYaml).profiles
            val doc = loadUserDocument()
            // Validate the merged catalog before writing so a bad import cannot break loading.
            val merged = (doc.profiles + parsed).associateBy { it.key }.values.toList()
            val nextHidden = doc.hiddenKeys - parsed.mapTo(HashSet()) { it.key }
            combinedCatalog(merged, nextHidden)
            writeDocument(merged, nextHidden)
            reload()
            parsed
        }
    }

    /** One-profile YAML for a built-in or imported profile, suitable for sharing/export. */
    suspend fun exportProfile(key: String): String? = withContext(io) {
        _catalog.value.profileOrNull(key)?.let { profile ->
            ProfilesYaml.encode(listOf(profile))
        }
    }

    /** Raw app-private `profiles.yaml` document, for full backups. Null if no user overrides exist. */
    suspend fun exportUserYaml(): String? = withContext(io) {
        if (!userFile.isFile) return@withContext null
        runCatching { userFile.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** Replaces the app-private `profiles.yaml` from a backup after validating the merged catalog. */
    suspend fun restoreUserYaml(yaml: String): Result<Unit> = withContext(io) {
        runCatching {
            require(yaml.isNotBlank()) { "profiles.yaml is empty" }
            val doc = ProfilesYaml.decodeUserDocument(yaml, difficultyMappingsYaml)
            val profiles = if (doc.version < ProfilesYaml.CURRENT_VERSION) {
                migrateBuiltInProfiles(doc.profiles)
            } else {
                doc.profiles
            }
            combinedCatalog(profiles, doc.hiddenKeys)
            writeDocument(profiles, doc.hiddenKeys)
            reload()
            Unit
        }
    }

    /** Replaces one visible profile from YAML (built-ins become user overrides) and reloads. */
    suspend fun replaceProfileYaml(key: String, yaml: String): Result<SportProfile> = withContext(io) {
        runCatching {
            require(yaml.isNotBlank()) { "YAML is empty" }
            val parsed = SportProfileCatalog.parseYaml(yaml, difficultyMappingsYaml).profiles
            require(parsed.size == 1) { "Edit one profile at a time" }
            val profile = parsed.single()
            require(profile.key == key) { "Profile key must remain '$key'" }
            val doc = loadUserDocument()
            val nextProfiles = doc.profiles.filterNot { it.key == key } + profile
            val nextHidden = doc.hiddenKeys - key
            combinedCatalog(nextProfiles, nextHidden)
            writeDocument(nextProfiles, nextHidden)
            reload()
            profile
        }
    }

    /** Adds a custom profile copied from [baseKey] (or the current default) and makes it active. */
    suspend fun createProfile(title: String, baseKey: String? = null): Result<SportProfile> = withContext(io) {
        runCatching {
            val trimmed = title.trim()
            require(trimmed.isNotEmpty()) { "Profile name is required" }
            val doc = loadUserDocument()
            val current = combinedCatalog(doc.profiles, doc.hiddenKeys)
            val base = current.profileOrNull(baseKey) ?: current.default
            val existing = builtInKeys + doc.profiles.mapTo(HashSet()) { it.key }
            var n = 1
            while ("custom-$n" in existing) n++
            val created = base.copy(key = "custom-$n", title = trimmed)
            combinedCatalog(doc.profiles + created, doc.hiddenKeys)
            writeDocument(doc.profiles + created, doc.hiddenKeys)
            reload()
            created
        }
    }

    /** Renames any visible profile while keeping its key stable. */
    suspend fun renameProfile(key: String, title: String): Boolean = withContext(io) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return@withContext false
        val current = _catalog.value.profileOrNull(key) ?: return@withContext false
        if (current.title == trimmed) return@withContext true
        val doc = loadUserDocument()
        val nextProfiles = when {
            doc.profiles.any { it.key == key } ->
                doc.profiles.map { if (it.key == key) it.copy(title = trimmed) else it }
            key in builtInKeys -> {
                val builtIn = builtInCatalog.profiles.firstOrNull { it.key == key } ?: return@withContext false
                doc.profiles + builtIn.copy(title = trimmed)
            }
            else -> return@withContext false
        }
        combinedCatalog(nextProfiles, doc.hiddenKeys)
        writeDocument(nextProfiles, doc.hiddenKeys)
        reload()
        true
    }

    /** Removes any visible profile except the last remaining one. Built-in removals are remembered. */
    suspend fun deleteProfile(key: String): Boolean = withContext(io) {
        removeProfile(key, allowBuiltIn = true)
    }

    /** Deletes a custom profile; built-in profiles cannot be removed through the import list. */
    suspend fun deleteImportedProfile(key: String): Boolean = withContext(io) {
        removeProfile(key, allowBuiltIn = false)
    }

    private fun removeProfile(key: String, allowBuiltIn: Boolean): Boolean {
        if (key in builtInKeys && !allowBuiltIn) return false
        val doc = loadUserDocument()
        val visible = combinedCatalog(doc.profiles, doc.hiddenKeys).profiles
        if (visible.none { it.key == key }) return false
        if (visible.size <= 1) return false
        val nextProfiles = doc.profiles.filterNot { it.key == key }
        val nextHidden = if (key in builtInKeys) doc.hiddenKeys + key else doc.hiddenKeys
        writeDocument(nextProfiles, nextHidden)
        reload()
        return true
    }

    /** Reloads the user profiles file (useful after an external file change). */
    suspend fun refresh(): Unit = withContext(io) { reload() }

    @Synchronized
    private fun reload(): LoadedState {
        val loaded = loadState()
        _catalog.value = loaded.catalog
        _importedKeys.value = loaded.importedKeys
        return loaded
    }

    private fun loadState(): LoadedState {
        val doc = loadUserDocument()
        val catalog = runCatching { combinedCatalog(doc.profiles, doc.hiddenKeys) }.getOrElse { builtInCatalog }
        val imported = doc.profiles
            .asSequence()
            .map { it.key }
            .filter { it !in builtInKeys }
            .toCollection(LinkedHashSet())
        return LoadedState(catalog, imported)
    }

    private fun loadUserDocument(): UserProfilesDocument {
        if (!userFile.isFile) return UserProfilesDocument(emptyList())
        val raw = runCatching { userFile.readText() }.getOrNull() ?: return UserProfilesDocument(emptyList())
        return runCatching { ProfilesYaml.decodeUserDocument(raw, difficultyMappingsYaml) }
            .getOrDefault(UserProfilesDocument(emptyList()))
    }

    private fun writeDocument(
        profiles: List<SportProfile>,
        hiddenKeys: Set<String>,
        version: Int = ProfilesYaml.CURRENT_VERSION,
    ) {
        if (profiles.isEmpty() && hiddenKeys.isEmpty()) {
            userFile.delete()
            return
        }
        userFile.parentFile?.mkdirs()
        userFile.writeText(ProfilesYaml.encode(profiles, hiddenKeys = hiddenKeys, version = version))
    }

    /**
     * Older profile overrides were full copies of the bundled profile and therefore hid layers
     * added by later app updates (for example `strava-personal`). Merge missing bundled layers
     * into built-in overrides once per schema version.
     */
    private fun migrateBuiltInOverrides() {
        if (!userFile.isFile) return
        val raw = runCatching { userFile.readText() }.getOrNull() ?: return
        val doc = runCatching { ProfilesYaml.decodeUserDocument(raw, difficultyMappingsYaml) }.getOrNull() ?: return
        if (doc.version >= ProfilesYaml.CURRENT_VERSION) return
        if (doc.profiles.isEmpty() && doc.hiddenKeys.isEmpty()) return
        writeDocument(
            migrateBuiltInProfiles(doc.profiles),
            doc.hiddenKeys,
            version = ProfilesYaml.CURRENT_VERSION,
        )
    }

    private fun migrateBuiltInProfiles(profiles: List<SportProfile>): List<SportProfile> =
        profiles.map { profile ->
            val bundled = builtInCatalog.profileOrNull(profile.key) ?: return@map profile
            profile.copy(
                layers = mergeMissingLayers(profile.layers, bundled.layers),
                rasterPresets = mergeMissingByKey(profile.rasterPresets, bundled.rasterPresets, RasterColorPreset::key),
                poiCategories = mergeMissingByKey(profile.poiCategories, bundled.poiCategories, PoiCategoryDef::key),
            )
        }

    private fun <T> mergeMissingByKey(saved: List<T>, bundled: List<T>, key: (T) -> String): List<T> {
        val existing = saved.mapTo(HashSet()) { key(it) }
        return saved + bundled.filter { key(it) !in existing }
    }

    /** Older builds stored one file per imported profile under `filesDir/profiles/`; merge them once. */
    private fun migrateLegacyUserProfiles() {
        if (userFile.exists()) return
        val legacyDir = File(userFile.parentFile, "profiles")
        if (!legacyDir.isDirectory) return
        val docs = legacyDir.listFiles { file ->
            file.isFile && (file.name.endsWith(".yaml") || file.name.endsWith(".yml"))
        }.orEmpty().sortedBy { it.name }.mapNotNull { file ->
            runCatching { file.readText() }.getOrNull()
        }
        val parsed = docs.flatMap { raw ->
            runCatching { SportProfileCatalog.parseYaml(raw, difficultyMappingsYaml).profiles }.getOrNull().orEmpty()
        }.filter { it.key !in builtInKeys }.distinctBy { it.key }
        if (parsed.isEmpty() || runCatching { combinedCatalog(parsed, emptySet()) }.isFailure) return
        writeDocument(parsed, emptySet())
        legacyDir.deleteRecursively()
    }

    private fun combinedCatalog(userProfiles: List<SportProfile>, hiddenKeys: Set<String>): SportProfileCatalog {
        val overrides = userProfiles.associateBy { it.key }
        val custom = userProfiles.filter { it.key !in builtInKeys }
        val visibleBuiltIns = builtInCatalog.profiles
            .filter { it.key !in hiddenKeys }
            .map { builtIn -> overrides[builtIn.key] ?: builtIn }
        val profiles = visibleBuiltIns + custom
        require(profiles.isNotEmpty()) { "At least one sport profile is required" }
        val defaultKey = builtInCatalog.defaultKey.takeIf { key -> profiles.any { it.key == key } } ?: profiles.first().key
        return SportProfileCatalog(
            profiles = profiles,
            defaultKey = defaultKey,
            difficultyMappings = builtInCatalog.difficultyMappings,
            defaultDifficultyMappingKey = builtInCatalog.defaultDifficultyMappingKey,
        )
    }

    companion object {
        private fun loadAsset(context: Context, path: String): String =
            context.applicationContext.assets.open(path).bufferedReader().use { it.readText() }
    }
}
