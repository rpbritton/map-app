package com.rpbritton.mapapp.core.data.profile

import android.content.Context
import com.rpbritton.mapapp.core.model.ProfilesYaml
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Owns the map profiles. Built-in profiles come from the bundled `profiles.yaml`; imported
 * profiles are stored together in one app-private `profiles.yaml` file (never one file per
 * profile). The catalog is dynamic so import/delete takes effect everywhere immediately.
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
        val loaded = loadState()
        _catalog = MutableStateFlow(loaded.catalog)
        _importedKeys = MutableStateFlow(loaded.importedKeys)
    }

    /** Imports or replaces one or more profiles from a profiles YAML file. Built-in keys are reserved. */
    suspend fun importProfiles(yaml: String): Result<List<SportProfile>> = withContext(io) {
        runCatching {
            require(yaml.isNotBlank()) { "YAML is empty" }
            val parsed = SportProfileCatalog.parseYaml(yaml, difficultyMappingsYaml).profiles
            val reserved = parsed.firstOrNull { it.key in builtInKeys }
            require(reserved == null) { "Profile key '${reserved?.key}' belongs to a built-in profile" }
            // Validate the merged catalog before writing so a bad import cannot break loading.
            val merged = (loadUserProfiles() + parsed).associateBy { it.key }.values.toList()
            combinedCatalog(merged)
            userFile.parentFile?.mkdirs()
            userFile.writeText(ProfilesYaml.encode(merged))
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

    /** Deletes an imported profile. Built-in profiles cannot be removed. */
    suspend fun deleteImportedProfile(key: String): Boolean = withContext(io) {
        if (key in builtInKeys) return@withContext false
        val existing = loadUserProfiles()
        val remaining = existing.filterNot { it.key == key }
        if (remaining.size == existing.size) return@withContext false
        if (remaining.isEmpty()) {
            userFile.delete()
        } else {
            userFile.writeText(ProfilesYaml.encode(remaining))
        }
        reload()
        true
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
        val userProfiles = loadUserProfiles()
        return LoadedState(combinedCatalog(userProfiles), userProfiles.mapTo(LinkedHashSet()) { it.key })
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
        if (parsed.isEmpty() || runCatching { combinedCatalog(parsed) }.isFailure) return
        userFile.parentFile?.mkdirs()
        userFile.writeText(ProfilesYaml.encode(parsed))
        legacyDir.deleteRecursively()
    }

    private fun combinedCatalog(userProfiles: List<SportProfile>): SportProfileCatalog =
        SportProfileCatalog(
            profiles = builtInCatalog.profiles + userProfiles,
            defaultKey = builtInCatalog.defaultKey,
            difficultyMappings = builtInCatalog.difficultyMappings,
            defaultDifficultyMappingKey = builtInCatalog.defaultDifficultyMappingKey,
        )

    private fun loadUserProfiles(): List<SportProfile> {
        if (!userFile.isFile) return emptyList()
        val raw = runCatching { userFile.readText() }.getOrNull() ?: return emptyList()
        val parsed = runCatching { SportProfileCatalog.parseYaml(raw, difficultyMappingsYaml).profiles }
            .getOrNull()
            ?: return emptyList()
        val candidates = parsed.filter { it.key !in builtInKeys }.distinctBy { it.key }
        return if (runCatching { combinedCatalog(candidates) }.isSuccess) candidates else emptyList()
    }

    companion object {
        private fun loadAsset(context: Context, path: String): String =
            context.applicationContext.assets.open(path).bufferedReader().use { it.readText() }
    }
}
