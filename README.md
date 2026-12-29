# map-app

Minimal, offline-first Android outdoor map and GPX viewer driven by YAML profiles in one
`profiles.yaml` file (Mountain bike, Hiking, Gravel). No cloud account or Drive integration: GPX
opens from **Open with / Share** or the file picker, focuses on the map, and can be cached offline
per corridor. Optional raster overlays, including authenticated heatmaps, are configured entirely
in YAML or Map → Layer settings.

## Screenshots

| Settings | Layer stack | Profile YAML |
| --- | --- | --- |
| ![Settings](docs/screenshots/41-settings-production.png) | ![Layers](docs/screenshots/35-layer-drag-list.png) | ![YAML editor](docs/screenshots/43-profile-yaml-editor.png) |

More captures (POI editor, color picker, sign-in, route actions) are in `docs/screenshots/`.

## Features

- **YAML profiles and layers.** `packages/spec/profiles.yaml` owns built-in profiles, shared
  raster presets/POI categories, legends and ordered layer stacks. Map → **Layer settings** edits
  layers (expand, hold-drag reorder, enable, rename, duplicate, delete) and profiles (add, rename,
  remove); Settings imports/exports YAML. Overrides and removals live in one app-private
  `profiles.yaml`; old overrides migrate to gain newly bundled layers.
- **Raster layers and auth.** `kind: raster` supports XYZ PNG/MVT URLs, optional cookie sign-in,
  colour presets/gradients, opacity, zoom/tile-size/offline ranges, request settings and
  `url_variables` placeholders. Cache/source identity derives from the resolved tile URL. Bundled
  profiles include disabled authenticated heatmap layers, including a personal layer with an
  `athlete_id` variable; unfilled layers stay hidden with a prompt. Layers sharing a cookie domain
  share one WebView session, cookies, headers and rate limit. Signed-in tile providers are
  unofficial personal integrations; cached tiles are for local use only—do not redistribute them.
- **POIs, trails and basemap.** Generic profile POI categories render selectable markers/labels
  with a detail card. Trails use OSM MTB/hiking/gravel grades with automatic regional difficulty
  mapping; route highlights, arrows and labels draw from configured basemap/trail sources
  (defaults: OpenFreeMap basemap, OSM US Sourdough trails). Attribution: Tiles by OSM US /
  © OpenStreetMap contributors.
- **Map experience.** Per-profile metric/imperial units and `map:`/`offline:` YAML settings control
  theme, sources, hillshade, tilt limits, colours and offline ranges. Controls: layers, north reset,
  2D reset while tilted, my-location. Two-finger tilt strengthens hillshade and shows extruded
  buildings at high zoom; camera zoom caps at z15. Route, camera, tab and map-source revision persist.
- **Offline corridors.** Offline routes cache basemap, trails, terrain and every raster source
  across all profiles regardless of visibility, using the largest profile buffer and configured
  zoom ranges. One SQLite tile store shares tiles by source/coordinate with ref-counted pins, so
  overlapping routes reuse tiles; LRU browse cleanup never evicts pinned tiles. Settings provides
  retry/cancel/clear, stale-data cleanup and browse-cache limits.
- **Routes, GPX and elevation.** Trail tap stitches OSM ways and samples terrain elevation; route
  cards show distance/ascent with a scrubbable elevation profile; waypoints render as small pins;
  selected trails get a rating-colour halo and card. Backup exports one zip of `profiles.yaml` plus
  every route GPX and metadata; restore keeps routes and replaces the app-private `profiles.yaml`.
- **Segments are dormant.** The `segments` layer kind is disabled in code; YAML with
  `kind: segments` is rejected and legacy saved stacks drop it.

## GPX workflow

1. Open a `.gpx` with **Open with → Map App** or from the Routes tab.
2. The GPX is copied immediately, deduplicated by SHA-256, and opened focused on the map.
3. Scrub the elevation profile or toggle offline from the route card. The menu offers **Share GPX**,
   **Rename** and **Delete** (releasing offline pins/files).

## Architecture

```text
apps/android/
  app/                 MainActivity, Open-with handling, navigation, GpxShare
  core/model/          geo/tile math, routes, settings, profiles, layer types, offline specs
  core/data/           Room DB, GPX, tile server/store, DEM, offline worker, overlay/profile/settings repos, DataGraph
  core/designsystem/   Material 3 theme/components, elevation chart, legends
  core/map/            MapLibre wrapper, MapController, style composer + layer renderers
  feature/map/         Map screen, layer settings sheet + editors, login WebView
  feature/routes/      Routes library, import, offline controls, share
  feature/settings/    Global settings: profiles.yaml, storage/cache, about
packages/spec/         profiles.yaml, difficulty-mappings.yaml, segments schema
tools/tiles/           Optional legacy tile/sprite build scripts
```

`core/data/DataGraph.kt` is the composition root; `TileUpstream` and
`OverlayTileSourceProvider` isolate tile sources. No map tiles, routes or sample data are bundled
in the APK. See `packages/spec/README.md` for YAML contracts and the full profile/layer reference.

## Build and test

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

CI runs the same checks in `.github/workflows/android.yml`; the instrumented Compose smoke test is
`apps/android/app/src/androidTest/.../AppSmokeTest.kt`. Releases use `keystore.properties` or
`MAPAPP_*` environment equivalents (see `apps/android/keystore.properties.example`) and otherwise
produce an unsigned APK. Keep the release keystore backed up—future updates must use the same key
or users must uninstall and lose local data. Pushing a `v*` tag runs
`.github/workflows/release.yml`, which builds/tests, verifies with `apksigner` and publishes
`map-app-<tag>.apk` plus SHA-256 using the `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` repository secrets. Version name is the tag;
`versionCode` is `1000 +` the tagged commit count.

## Limitations

- Trail difficulty coverage depends on OSM tagging and low-detail Sourdough tiles omit some
  difficulty tags. Change `tile_url` or `terrain_url` to use compatible alternative sources.
- Authenticated heatmap endpoints are unofficial and can change. Some public low-res tiles stop at
  z11; authenticated tiles use z11–15 and are overzoomed above z15.
- MapLibre Native Android has no DEM terrain mesh; tilt uses stronger hillshade relief plus
  building extrusions.
