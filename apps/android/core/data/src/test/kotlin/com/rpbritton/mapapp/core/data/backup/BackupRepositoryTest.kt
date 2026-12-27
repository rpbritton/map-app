package com.rpbritton.mapapp.core.data.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.data.db.RoutesDatabase
import com.rpbritton.mapapp.core.data.gpx.GpxCodec
import com.rpbritton.mapapp.core.data.offline.OfflineScheduler
import com.rpbritton.mapapp.core.data.overlay.InMemoryCookieStore
import com.rpbritton.mapapp.core.data.overlay.OverlayRepository
import com.rpbritton.mapapp.core.data.profile.ProfileRepository
import com.rpbritton.mapapp.core.data.route.RouteRepository
import com.rpbritton.mapapp.core.data.tiles.InMemoryTileStore
import com.rpbritton.mapapp.core.model.GpxPoint
import com.rpbritton.mapapp.core.model.GpxTrack
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class BackupFakeScheduler : OfflineScheduler {
    override fun enqueue(routeId: String) = Unit
    override fun cancel(routeId: String) = Unit
}

@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: RoutesDatabase
    private lateinit var workDir: File
    private lateinit var routeRepository: RouteRepository
    private lateinit var profileRepository: ProfileRepository
    private lateinit var backupRepository: BackupRepository

    private val builtInYaml = """
        version: 1
        default: mtb
        profiles:
          - key: mtb
            title: Mountain bike
            layers:
              - id: basemap
                kind: basemap
            legends:
              - title: Class
                attribute: class
                grades:
                  - { level: 0, label: Trail, color_hex: "#4FAF38", description: d }
    """.trimIndent()

    private val gpx = GpxCodec.write(
        GpxTrack(
            name = "GPX name",
            description = "GPX description",
            points = listOf(
                GpxPoint(43.7, -70.3, 100.0),
                GpxPoint(43.71, -70.31, 110.0),
            ),
        ),
    ).toByteArray()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, RoutesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workDir = File(context.cacheDir, "backup-test-${System.nanoTime()}").apply { mkdirs() }
        val overlay = OverlayRepository(context, InMemoryCookieStore(), OkHttpClient(), File(workDir, "hints"))
        routeRepository = RouteRepository(
            dao = database.routeDao(),
            gpxDir = File(workDir, "gpx"),
            tileStore = InMemoryTileStore(),
            overlayRepository = overlay,
            scheduler = BackupFakeScheduler(),
        )
        profileRepository = ProfileRepository(
            userFile = File(workDir, "profiles.yaml"),
            builtInYaml = builtInYaml,
            difficultyMappingsYaml = "",
        )
        backupRepository = BackupRepository(routeRepository, profileRepository)
    }

    @After
    fun tearDown() {
        database.close()
        workDir.deleteRecursively()
    }

    @Test
    fun `backup exports routes and profiles yaml and restores them`() = runTest {
        val route = routeRepository.importLocalFile(
            fileName = "ride.gpx",
            bytes = gpx,
            name = "Renamed ride",
            description = "Saved description",
            createdAtEpochMs = 987654L,
        )
        profileRepository.createProfile("Backup profile", "mtb").getOrThrow()

        val archive = backupRepository.export()
        assertThat(archive).isNotEmpty()

        routeRepository.delete(route.id)
        profileRepository.deleteProfile("custom-1")
        assertThat(routeRepository.routes.first()).isEmpty()
        assertThat(profileRepository.catalog.value.profiles.map { it.key }).containsExactly("mtb")

        val result = backupRepository.restore(archive).getOrThrow()
        assertThat(result.routesRestored).isEqualTo(1)
        assertThat(result.profilesRestored).isTrue()

        val restored = routeRepository.routes.first().single()
        assertThat(restored.id).isEqualTo(route.id)
        assertThat(restored.name).isEqualTo("Renamed ride")
        assertThat(restored.description).isEqualTo("Saved description")
        assertThat(restored.createdAtEpochMs).isEqualTo(987654L)
        assertThat(File(restored.localPath).exists()).isTrue()
        assertThat(profileRepository.catalog.value.profiles.map { it.key }).containsExactly("mtb", "custom-1")
        assertThat(profileRepository.catalog.value.profile("custom-1").title).isEqualTo("Backup profile")
    }

    @Test
    fun `invalid backup fails without deleting existing data`() = runTest {
        val route = routeRepository.importLocalFile("ride.gpx", gpx)
        profileRepository.createProfile("Keep me", "mtb").getOrThrow()

        assertThat(backupRepository.restore(byteArrayOf(1, 2, 3)).isFailure).isTrue()
        assertThat(routeRepository.routes.first().map { it.id }).containsExactly(route.id)
        assertThat(profileRepository.catalog.value.profiles.map { it.key }).containsExactly("mtb", "custom-1")
    }
}
