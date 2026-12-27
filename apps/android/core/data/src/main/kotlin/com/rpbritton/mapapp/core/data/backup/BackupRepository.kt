package com.rpbritton.mapapp.core.data.backup

import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.route.RouteRepository
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class RouteBackupMeta(
    val id: String,
    val name: String,
    val description: String? = null,
    val createdAtEpochMs: Long = 0,
)

@Serializable
private data class BackupManifest(
    val format: Int = FORMAT,
    val app: String = "map-app",
    val createdAtEpochMs: Long = 0,
    val routes: List<RouteBackupMeta> = emptyList(),
) {
    companion object {
        const val FORMAT = 1
    }
}

data class BackupRestoreResult(
    val routesRestored: Int,
    val profilesRestored: Boolean,
)

/**
 * Portable backup archive for user state: the app-private `profiles.yaml` plus every route's GPX
 * bytes and display metadata. Offline tile caches and map settings are intentionally excluded;
 * they are rebuilt from the current sources and are device-local.
 */
class BackupRepository(
    private val routeRepository: RouteRepository,
    private val profileRepository: ProfileRepository,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun export(): ByteArray = withContext(io) {
        val routes = routeRepository.routes.first()
        val files = LinkedHashMap<String, ByteArray>()
        val metas = ArrayList<RouteBackupMeta>(routes.size)
        for (route in routes) {
            val file = routeRepository.gpxFile(route.id) ?: continue
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
            metas += RouteBackupMeta(
                id = route.id,
                name = route.name,
                description = route.description,
                createdAtEpochMs = route.createdAtEpochMs,
            )
            files["routes/${route.id}.gpx"] = bytes
        }
        val manifest = BackupManifest(
            createdAtEpochMs = System.currentTimeMillis(),
            routes = metas,
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.put("manifest.json", json.encodeToString(BackupManifest.serializer(), manifest).toByteArray(Charsets.UTF_8))
            profileRepository.exportUserYaml()?.let { yaml ->
                zip.put("profiles.yaml", yaml.toByteArray(Charsets.UTF_8))
            }
            for ((name, bytes) in files) zip.put(name, bytes)
        }
        out.toByteArray()
    }

    suspend fun restore(archive: ByteArray): Result<BackupRestoreResult> = withContext(io) {
        runCatching {
            require(archive.isNotEmpty()) { "Backup file is empty" }
            val files = readArchive(archive)
            val manifestBytes = files["manifest.json"] ?: error("Backup manifest is missing")
            val manifest = runCatching {
                json.decodeFromString(BackupManifest.serializer(), manifestBytes.toString(Charsets.UTF_8))
            }.getOrElse { error("Backup manifest is invalid") }
            require(manifest.format == BackupManifest.FORMAT) { "Unsupported backup format ${manifest.format}" }
            require(manifest.app == "map-app") { "Not a map-app backup" }

            var profilesRestored = false
            files["profiles.yaml"]?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }?.let { yaml ->
                profileRepository.restoreUserYaml(yaml).getOrThrow()
                profilesRestored = true
            }

            var restored = 0
            for (meta in manifest.routes) {
                require(meta.id.matches(ID_PATTERN)) { "Invalid route id in backup" }
                val gpx = files["routes/${meta.id}.gpx"] ?: error("Missing GPX for ${meta.name}")
                routeRepository.importLocalFile(
                    fileName = "${meta.id}.gpx",
                    bytes = gpx,
                    name = meta.name,
                    description = meta.description,
                    createdAtEpochMs = meta.createdAtEpochMs,
                )
                restored++
            }
            BackupRestoreResult(routesRestored = restored, profilesRestored = profilesRestored)
        }
    }

    private fun readArchive(archive: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        var entries = 0
        var totalBytes = 0L
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                entries++
                require(entries <= MAX_ENTRIES) { "Backup has too many files" }
                val name = entry.name
                val isAllowed = name == "manifest.json" || name == "profiles.yaml" ||
                    name.matches(ROUTE_ENTRY_PATTERN)
                if (!isAllowed) continue
                val bytes = zip.readLimited(MAX_ENTRY_BYTES)
                totalBytes += bytes.size
                require(totalBytes <= MAX_TOTAL_BYTES) { "Backup is too large" }
                out[name] = bytes
            }
        }
        return out
    }

    private fun ZipInputStream.readLimited(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read <= 0) break
            total += read
            require(total <= limit) { "Backup entry is too large" }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun ZipOutputStream.put(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    private companion object {
        val ID_PATTERN = Regex("[A-Za-z0-9_-]+")
        val ROUTE_ENTRY_PATTERN = Regex("routes/[A-Za-z0-9_-]+\\.gpx")
        const val MAX_ENTRIES = 500
        const val MAX_ENTRY_BYTES = 64 * 1024 * 1024
        const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
    }
}
