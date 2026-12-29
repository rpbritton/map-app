package com.rpbritton.mapapp.core.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.DistanceUnits
import com.rpbritton.mapapp.core.model.MapCameraState
import com.rpbritton.mapapp.core.model.ProfileSettings
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsRepositoryTest {
    private lateinit var context: Context
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.filesDir.resolve("datastore").deleteRecursively()
        repository = SettingsRepository(context)
    }

    @Test
    fun `defaults and profile-scoped updates round trip`() = runTest {
        val defaults = repository.settings.first()
        assertThat(defaults.activeProfileKey).isEmpty()
        assertThat(defaults.profileSettings).isEmpty()
        assertThat(defaults.settingsFor("mtb").offlineBufferKm).isNull()

        repository.setActiveProfileKey("hiking")
        repository.setOfflineBufferKm("hiking", 99)
        repository.setOfflineBufferKm("mtb", 2)
        repository.setUnits("hiking", DistanceUnits.METRIC)

        val updated = repository.settings.first()
        assertThat(updated.activeProfileKey).isEqualTo("hiking")
        assertThat(updated.settingsFor("hiking").offlineBufferKm).isEqualTo(50)
        assertThat(updated.settingsFor("mtb").offlineBufferKm).isEqualTo(2)
        assertThat(updated.settingsFor("hiking").units).isEqualTo(DistanceUnits.METRIC)
    }

    @Test
    fun `layer stacks persist per profile and deserialize typed configs`() = runTest {
        val stack = listOf(
            MapLayerInstance(
                id = "basemap",
                title = "OpenFreeMap",
                config = BasemapLayerConfig(hillshade = false),
            ),
            MapLayerInstance(
                id = "water",
                title = "Water sources",
                config = PoiLayerConfig(
                    categories = listOf("water", "viewpoint"),
                    icon = "water",
                    color = "#00AAFF",
                    showLabels = false,
                ),
            ),
            MapLayerInstance(
                id = "heat",
                title = "Raster tiles",
                enabled = false,
                config = RasterLayerConfig(
                    tileUrl = "https://example.com/monthly/{z}/{x}/{y}.png",
                    opacity = 0.4,
                    loginUrl = "https://example.com/login",
                    cookieDomain = "example.com",
                    tileFormat = TileFormat.MVT,
                ),
            ),
        )
        repository.setLayerStack("mtb", stack)
        repository.setLayerStack("hiking", stack.take(1))

        val settings = repository.settings.first()
        assertThat(settings.profileSettings.keys).containsExactly("mtb", "hiking")
        assertThat(settings.profileSettings.getValue("mtb").layerStack).isEqualTo(stack)
        assertThat(settings.profileSettings.getValue("hiking").layerStack).isEqualTo(stack.take(1))

        repository.setLayerStack("mtb", stack.drop(1))
        assertThat(repository.settings.first().profileSettings.getValue("mtb").layerStack).isEqualTo(stack.drop(1))
    }

     @Test
     fun `layer stack migration adds newly bundled layers once`() {
        val catalog = SportProfileCatalog.parseYaml(
            """
            profiles:
              - key: a
                title: A
                layers:
                  - id: basemap
                    kind: basemap
                  - id: new-layer
                    kind: raster
                    settings:
                      tile_url: "https://example.com/{z}/{x}/{y}.png"
                legends: []
            """.trimIndent(),
        )
        val repository = SettingsRepository(context, catalog)
        val old = AppSettings(
            layerMigrationVersion = 3,
            profileSettings = mapOf(
                "a" to ProfileSettings(
                    layerStack = listOf(
                        MapLayerInstance(id = "basemap", title = "Basemap", config = BasemapLayerConfig()),
                    ),
                ),
            ),
        )
        val migrated = repository.migrateLegacyLayers(old)
        assertThat(migrated.layerMigrationVersion).isEqualTo(AppSettings.LAYER_MIGRATION_VERSION)
        assertThat(migrated.profileSettings.getValue("a").layerStack!!.map { it.id })
            .containsExactly("basemap", "new-layer").inOrder()
    }

    @Test
    fun `browse cache limit persists and clamps`() = runTest {
        repository.setBrowseCacheLimitMb(256)
        assertThat(repository.settings.first().browseCacheLimitMb).isEqualTo(256)
        repository.setBrowseCacheLimitMb(1)
        assertThat(repository.settings.first().browseCacheLimitMb).isEqualTo(32)
    }

    @Test
    fun `map source revision persists`() = runTest {
        assertThat(repository.settings.first().mapSourceRevision).isNull()
        repository.setMapSourceRevision("abc123def456")
        assertThat(repository.settings.first().mapSourceRevision).isEqualTo("abc123def456")
        repository.setMapSourceRevision("fed654cba321")
        assertThat(repository.settings.first().mapSourceRevision).isEqualTo("fed654cba321")
    }

    @Test
    fun `last route camera and tab persist`() = runTest {
        val camera = MapCameraState(latitude = 43.76, longitude = -70.32, zoom = 14.5, bearing = 12f, tilt = 28f)
        repository.setLastRouteId("route-1")
        repository.setMapCamera(camera)
        repository.setLastTab("map")

        val updated = repository.settings.first()
        assertThat(updated.lastRouteId).isEqualTo("route-1")
        assertThat(updated.mapCamera).isEqualTo(camera)
        assertThat(updated.lastTab).isEqualTo("map")
    }
}
