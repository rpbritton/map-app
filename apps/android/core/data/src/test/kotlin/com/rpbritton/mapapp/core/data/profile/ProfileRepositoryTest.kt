package com.rpbritton.mapapp.core.data.profile

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.ProfilesYaml
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test

class ProfileRepositoryTest {
    private lateinit var dir: File
    private lateinit var repository: ProfileRepository

    private val builtInMtb = """
        version: 1
        default: mtb
        profiles:
          - key: mtb
            title: Mountain bike
            tagline: Built-in
            layers:
              - id: basemap
                kind: basemap
              - id: new-layer
                kind: raster
                settings:
                  tile_url: "https://example.com/{z}/{x}/{y}.png"
            legends:
              - title: Class
                attribute: class
                grades:
                  - { level: 0, label: Trail, color_hex: "#4FAF38", description: d }
    """.trimIndent()

    private fun profileYaml(key: String, title: String) = """
        key: $key
        title: $title
        tagline: Imported profile
        icon: route
        layers:
          - id: basemap
            kind: basemap
        legends:
          - title: Class
            attribute: class
            grades:
              - { level: 0, label: Trail, color_hex: "#1E88D4", description: d }
    """.trimIndent()

    @Before
    fun setUp() {
        dir = File(System.getProperty("java.io.tmpdir"), "profile-repo-${System.nanoTime()}").apply { mkdirs() }
        repository = ProfileRepository(
            userFile = File(dir, "profiles.yaml"),
            builtInYaml = builtInMtb,
            difficultyMappingsYaml = "",
        )
    }

    @Test
    fun `imported profiles are stored together in one file and export round trips`() = runTest {
        assertThat(repository.catalog.value.profiles.map { it.key }).containsExactly("mtb")
        val roadYaml = profileYaml("road", "Road cycling")

        val imported = repository.importProfiles(roadYaml).getOrThrow()
        assertThat(imported.single().title).isEqualTo("Road cycling")
        assertThat(repository.catalog.value.profiles.map { it.key }).containsExactly("mtb", "road").inOrder()
        assertThat(repository.importedKeys.value).containsExactly("road")

        val userFile = File(dir, "profiles.yaml")
        assertThat(userFile.isFile).isTrue()
        assertThat(File(dir, "profiles").exists()).isFalse()
        val exported = repository.exportProfile("road")!!
        val parsed = SportProfileCatalog.parseYaml(exported).profiles.single()
        assertThat(parsed.key).isEqualTo("road")
        assertThat(parsed.title).isEqualTo("Road cycling")
        assertThat(parsed.layers.map { it.id }).containsExactly("basemap")

        val replaced = repository.importProfiles(profileYaml("road", "Gravel roads")).getOrThrow()
        assertThat(replaced.single().title).isEqualTo("Gravel roads")
        assertThat(repository.catalog.value.profile("road").title).isEqualTo("Gravel roads")
    }

    @Test
    fun `legacy separate profile files migrate into one profiles file`() = runTest {
        val legacyDir = File(dir, "profiles").apply { mkdirs() }
        File(legacyDir, "road.yaml").writeText(profileYaml("road", "Legacy road"))
        val migrated = ProfileRepository(
            userFile = File(dir, "profiles.yaml"),
            builtInYaml = builtInMtb,
            difficultyMappingsYaml = "",
        )
        assertThat(migrated.catalog.value.profiles.map { it.key }).containsExactly("mtb", "road").inOrder()
        assertThat(migrated.importedKeys.value).containsExactly("road")
        assertThat(File(dir, "profiles.yaml").isFile).isTrue()
        assertThat(legacyDir.exists()).isFalse()
    }

    @Test
    fun `profiles can be created renamed and removed in profiles yaml`() = runTest {
        val created = repository.createProfile("Weekend loop", "mtb").getOrThrow()
        assertThat(created.key).isEqualTo("custom-1")
        assertThat(created.title).isEqualTo("Weekend loop")
        assertThat(repository.createProfile("  ", "mtb").isFailure).isTrue()
        assertThat(repository.renameProfile("custom-1", "Sunday rides")).isTrue()
        assertThat(repository.catalog.value.profile("custom-1").title).isEqualTo("Sunday rides")
        assertThat(repository.importedKeys.value).containsExactly("custom-1")

        assertThat(repository.deleteProfile("custom-1")).isTrue()
        assertThat(repository.catalog.value.profiles.map { it.key }).containsExactly("mtb")
        assertThat(File(dir, "profiles.yaml").exists()).isFalse()
    }

    @Test
    fun `built-in profiles can be renamed and removed while one profile remains`() = runTest {
        assertThat(repository.deleteProfile("mtb")).isFalse()
        repository.createProfile("Second profile", "mtb").getOrThrow()

        assertThat(repository.renameProfile("mtb", "Trail bike")).isTrue()
        assertThat(repository.catalog.value.profile("mtb").title).isEqualTo("Trail bike")
        assertThat(repository.importedKeys.value).containsExactly("custom-1")

        assertThat(repository.deleteProfile("mtb")).isTrue()
        assertThat(repository.catalog.value.profiles.map { it.key }).containsExactly("custom-1")
        assertThat(repository.catalog.value.defaultKey).isEqualTo("custom-1")
        assertThat(File(dir, "profiles.yaml").readText()).contains("hidden_profiles")
        assertThat(repository.renameProfile("mtb", "Nope")).isFalse()
        assertThat(repository.deleteProfile("custom-1")).isFalse()
    }

    @Test
    fun `replaceProfileYaml updates a built-in override and supports map source fields`() = runTest {
        val edited = """
            key: mtb
            title: Trail bike
            tagline: Edited profile
            map:
              basemap_attribution: "© Custom basemap"
              terrain_url: "https://tiles.example.com/dem/{z}/{x}/{y}.png"
            layers:
              - id: basemap
                kind: basemap
                settings:
                  tile_url: "https://tiles.example.com/planet"
            legends:
              - title: Class
                attribute: class
                grades:
                  - { level: 0, label: Trail, color_hex: "#4FAF38", description: d }
        """.trimIndent()
        repository.replaceProfileYaml("mtb", edited).getOrThrow()
        val profile = repository.catalog.value.profile("mtb")
        assertThat(profile.title).isEqualTo("Trail bike")
        assertThat((profile.layers.first().config as com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig).tileUrl)
            .isEqualTo("https://tiles.example.com/planet")
        assertThat(profile.mapTheme.basemapAttribution).isEqualTo("© Custom basemap")
        assertThat(profile.mapTheme.terrainUrl).isEqualTo("https://tiles.example.com/dem/{z}/{x}/{y}.png")
        assertThat(File(dir, "profiles.yaml").readText()).contains("tile_url")

        val wrongKey = repository.replaceProfileYaml("hiking", edited)
        assertThat(wrongKey.isFailure).isTrue()
        assertThat(wrongKey.exceptionOrNull()?.message).contains("key must remain")
        val invalidUrl = repository.replaceProfileYaml("mtb", edited.replace("https://tiles.example.com/planet", "ftp://tiles.example.com/planet"))
        assertThat(invalidUrl.isFailure).isTrue()
    }

    @Test
    fun `user profile document exports and restores for backup`() = runTest {
        repository.createProfile("Trip profile", "mtb").getOrThrow()
        val exported = repository.exportUserYaml()!!
        assertThat(exported).contains("custom-1")

        repository.deleteProfile("custom-1")
        assertThat(repository.exportUserYaml()).isNull()
        assertThat(repository.catalog.value.profiles.map { it.key }).containsExactly("mtb")

        repository.restoreUserYaml(exported).getOrThrow()
        assertThat(repository.catalog.value.profiles.map { it.key }).containsExactly("mtb", "custom-1")
        assertThat(repository.catalog.value.profile("custom-1").title).isEqualTo("Trip profile")

        val before = repository.exportUserYaml()
        assertThat(repository.restoreUserYaml("  ").isFailure).isTrue()
        assertThat(repository.restoreUserYaml("profiles:\n  - key: broken\n").isFailure).isTrue()
        assertThat(repository.exportUserYaml()).isEqualTo(before)
    }

    @Test
    fun `built-in profiles can be overridden by import while custom profiles remain deletable`() = runTest {
        val override = repository.importProfiles(profileYaml("mtb", "Override")).getOrThrow()
        assertThat(override.single().title).isEqualTo("Override")
        assertThat(repository.catalog.value.profile("mtb").title).isEqualTo("Override")
        assertThat(repository.importedKeys.value).isEmpty()
        assertThat(File(dir, "profiles.yaml").readText()).contains("version: 2")

        repository.importProfiles(profileYaml("road", "Road")).getOrThrow()
        assertThat(repository.deleteImportedProfile("mtb")).isFalse()
        assertThat(repository.deleteImportedProfile("road")).isTrue()
        assertThat(repository.catalog.value.profile("mtb").title).isEqualTo("Override")
        assertThat(repository.exportProfile("road")).isNull()
    }

    @Test
    fun `old built-in overrides gain bundled layers on schema migration`() {
        val oldProfile = SportProfileCatalog.parseYaml(profileYaml("mtb", "Old override")).profiles.single()
        File(dir, "profiles.yaml").writeText(ProfilesYaml.encode(listOf(oldProfile), version = 1))

        val migrated = ProfileRepository(
            userFile = File(dir, "profiles.yaml"),
            builtInYaml = builtInMtb,
            difficultyMappingsYaml = "",
        )
        val mtb = migrated.catalog.value.profile("mtb")
        assertThat(mtb.title).isEqualTo("Old override")
        assertThat(mtb.layers.map { it.id }).containsExactly("basemap", "new-layer").inOrder()
        assertThat(File(dir, "profiles.yaml").readText()).contains("version: 2")
    }
}
