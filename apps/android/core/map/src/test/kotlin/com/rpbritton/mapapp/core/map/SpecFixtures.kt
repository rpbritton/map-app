package com.rpbritton.mapapp.core.map

import com.rpbritton.mapapp.core.model.SportProfileCatalog
import java.io.File

internal fun findRepoFile(relative: String): File {
    var dir: File? = File(System.getProperty("user.dir")!!).absoluteFile
    while (dir != null) {
        val f = File(dir, relative)
        if (f.exists()) return f
        dir = dir.parentFile
    }
    error("Could not locate $relative")
}

internal fun loadSpecCatalog(): SportProfileCatalog {
    val specRoot = findRepoFile("packages/spec/profiles.yaml").parentFile
    val profiles = File(specRoot, "profiles.yaml").readText()
    val mappings = File(specRoot, "difficulty-mappings.yaml").readText()
    return SportProfileCatalog.parseYaml(profiles, mappings)
}

internal fun mapAssets(): Map<String, String> {
    val root = findRepoFile("apps/android/core/map/src/main/assets")
    val files = root.walkTopDown().filter { it.isFile && it.extension in setOf("json") }.toList()
    return files.associate { f ->
        "map_style/" + f.relativeTo(File(root, "map_style")).path.replace(File.separatorChar, '/') to f.readText()
    }
}
