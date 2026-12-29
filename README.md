# map-app

Minimal, offline-first Android outdoor map and GPX viewer driven by YAML profiles in one
`profiles.yaml` file (Mountain bike, Hiking, Gravel; adding a profile is a YAML entry plus a
trail style fragment).

The app is trail-first and local: no cloud account or Drive integration. GPX arrives through
Android **Open with / Share** or the local file picker, opens focused on the map, and can be
cached offline per corridor. Optional raster overlays (including authenticated Strava global and
weekly heatmaps) are configured entirely in `profiles.yaml` or Map → Layer settings.

## Screenshots

| Profiles/settings | Layer list (hold + drag) | POI group editor |
| --- | --- | --- |
| ![Settings](docs/screenshots/34-settings-clean.png) | ![Layers](docs/screenshots/35-layer-drag-list.png) | ![POI editor](docs/screenshots/36-poi-group-editor.png) |

| Color picker (HSV + raw hex) | Full-screen sign-in | Back to layer settings |
| --- | --- | --- |
| ![Color picker](docs/screenshots/37-color-picker.png) | ![Login](docs/screenshots/38-login-fullscreen.png) | ![Return](docs/screenshots/39-login-returns-layers.png) |

| Production settings | Route actions menu | Profile YAML editor |
| --- | --- | --- |
| ![Settings](docs/screenshots/41-settings-production.png) | ![Route menu](docs/screenshots/42-route-actions-menu.png) | ![YAML editor](docs/screenshots/43-profile-yaml-editor.png) |

Earlier captures remain in `docs/screenshots/` (routes, trails, segments, offline, legends).

## Highlights

- **Profiles and layers are YAML, not code.** `packages/spec/profiles.yaml` holds `profiles`,
  shared `raster_presets`, legends and each profile's ordered layer stack. Every layer kind has
  its own model/parser (`core/model/.../layer/`), style renderer (`core/map/.../layers/`) and
  settings editor (`feature/map/.../layers/`). Adding a kind or changing settings stays local to
  that kind's files.
- **Layer stack editing.** Map → **Layer settings** opens on the layer stack. Tap a layer row to
  expand it; hold and drag anywhere on a row to reorder; the switch enables/disables it. Expanded
  settings rename the layer, configure its kind, and host Duplicate/Delete (with confirmation) so
  deletion is not accidental. Profile selection and **New profile / Rename / Remove** live at the
  bottom of the same sheet. Layer `enabled` state and serialized defaults live in `profiles.yaml`.
- **Generic raster layers.** `kind: raster` is a plain XYZ raster overlay (PNG or MVT) with
  optional cookie-auth page and colour-preset filters — suitable for Strava heatmaps or any other
  authenticated/plain tile source. Settings: `tile_url`, optional `login_url` /
  `cookie_domain`, `tile_format`, `color_preset`, `opacity`, zoom range, tile size, offline zoom
  range, request interval/headers. Presets can also define a `gradient` so grayscale intensity
  tiles (e.g. Strava's weekly heatmap) are colorized with transparency instead of painted opaque.
  No provider objects and no `url_key`:
  cache/source identity is derived from the tile URL hash, so equal URLs share cached tiles and
  distinct URLs never collide. Bundled profiles define disabled **Strava yearly** and **Strava
  weekly** raster layers (`sport_MountainBikeRide`, `sport_Hike`, `sport_GravelRide`) using the
  authenticated `content-a.strava.com` endpoints and `https://www.strava.com/maps/global-heatmap`.
  A disabled **Strava personal** layer uses `url_variables: { athlete_id: "" }` with
  `https://personal-heatmaps-external.strava.com`; enter your Strava athlete id in Layer settings.
  Layers with unfilled URL variables stay hidden and show a prompt instead of requesting broken tiles.
- **Auth without special cases.** Raster layers sharing a normalized cookie domain
  automatically share one WebView session and auth status. The WebView is full-screen (bottom
  navigation hidden), supports reload, merges cookies from the configured URL/domain/current page,
  and returns to the layer settings sheet after Done/Cancel. Signed-in cards show only **Forget
  session**; otherwise Sign in/Reconnect. Authenticated tile requests send the WebView UA,
  Referer, image/Sec-Fetch headers and are throttled per session(unofficial integration for
  personal offline caching; do not redistribute tiles).
- **Generic POI groups.** Profiles declare `poi_categories` (key, title, matched OSM `kinds`,
  icon, colour); a `pois` layer selects categories and renders them with one `icon` and `color`
  (`#RRGGBB`, HSV/hex picker) plus optional labels. Layer title is the group label; add multiple
  POI layers for different groups; tapping a POI marker or label opens a compact POI card.
  Bundled profiles use `water-sources`; custom categories can map any tile `kind` values without
  Kotlin changes.
- **Trail, route and arrows layers.** `route` places the selected route highlight in the stack
  with configurable colour, opacity, width, arrows and preview casing. `trails` draws OSM
  MTB/hiking/gravel grades with automatic regional difficulty mapping (no manual local selector).
  `arrows` configures vector layer, attribute, colours, spacing, opacity and size. The `segments`
  layer kind is currently disabled in code (its model/renderer/editor modules are kept for a later
  iteration); YAML with `kind: segments` is rejected and legacy saved stacks drop it.
- **OpenFreeMap source.** The `basemap` layer renders the OpenMapTiles schema from its `tile_url`
  (default `https://tiles.openfreemap.org/planet` TileJSON, or any compatible XYZ/TileJSON URL).
- **OSM US Sourdough trails.** The `trails` layer has its own `tile_url` (default OSM US
  Sourdough `https://tiles.openstreetmap.us/vector/sourdough.json`) whose `highways` layer carries
  trail names plus `mtb:scale`, `mtb:scale:imba` and `sac_scale`. `arrows` and `pois` stay on
  the basemap source. All tiles go through the local tile server and are cached/offline-pinned
  like other sources. Attribution: **Tiles by OSM US** / © OpenStreetMap contributors.
 - **Profile units.** Profile YAML may set `units: imperial` (bundled profiles default to miles/feet)
  and Map → Layer settings has a Metric/Imperial override per profile. Distance, elevation,
  ascent/descent, trail cards, route cards and the elevation scrubber all use it.
- **Profile map/offline theme.** Profile YAML owns `map:` (base style asset, sprite,
  optional `terrain_url`, attributions, hillshade and tilt limits, selected-trail highlight,
  marker/trail/waypoint/preview colours, waypoint icon overrides) and `offline:` (buffer
  range/default, basemap/terrain zoom ranges and size estimates). Changing a layer/map URL revises
  style URLs and resets stale offline caches. Settings → **Edit active profile YAML** edits profile
  presets, map/offline blocks, POI categories and layers with validation before saving.
 - **Map state persists.** The selected route, map camera (target/zoom/bearing/tilt), last tab and
  last map-source revision are saved; relaunching returns to the same Map view (or tab). Changing a
  map source URL preserves offline-enabled routes and re-queues their corridor downloads instead of
  silently turning them off.
 - **Offline corridors.** Toggle a route offline to cache basemap, trails, terrain and every raster
  source across all profiles regardless of layer visibility using the largest profile buffer and
  configured core/raster zoom ranges. One SQLite tile store is shared with ref-counted pins, so
  overlapping routes reuse cached tiles instead of storing copies; LRU browse-cache cleanup never
  evicts pinned tiles.
  Settings shows offline routes with retry/cancel/clear, a **Clear all** action, stale-data cleanup
  and a 64/128/256 MB browse-cache limit.
- **Backup / restore.** Settings → **Backup** exports one `.zip` containing `profiles.yaml` and
  every route GPX with its display metadata. Restoring keeps existing routes and replaces the
  app-private `profiles.yaml`; offline caches are device-local and are not included.
- **One profiles file.** Settings is concise and global: `profiles.yaml` shows counts/active
  profile with **Import profiles.yaml** / **Export** / **Edit active profile YAML**, imported
  profiles are listed with delete, plus tile storage stats and about info. Built-ins live in the
  bundled `profiles.yaml`; custom profiles, built-in overrides
  and removals are stored together in one app-private `profiles.yaml`, never separate files.
  Profiles can also be added, renamed or removed at the bottom of Map → Layer settings.
  Built-in keys may be overridden by **Import profiles.yaml**; old overrides are migrated to gain
  newly bundled layers on update.
- **Trails, routes, GPX waypoints and elevation.** Trail tap stitches OSM ways and samples
  terrain elevation; route cards show distance/ascent with a scrubbable/zoomable elevation profile;
  waypoints render as small symbol-only pins; selected trails get a translucent rating-colour
  halo and a compact card; POI markers/labels open a POI card.
 - **Map chrome.** The map renders edge-to-edge under a floating pill navigation bar. Right-side
  controls: layers, compass/north reset, a **2D** button while tilted, my-location. Tilt with two
  fingers; hillshade relief strengthens with tilt and buildings extrude at high zoom.

## GPX workflow

1. Save/export a `.gpx` on device or open it via **Open with → map-app**.
2. The GPX is copied to app storage immediately, deduplicated by SHA-256, and opened focused on
   the map with the amber route highlight.
3. Scrub the elevation profile on the map card; toggle offline on the route's library card. The
   route menu supports **Share GPX**, **Rename** and **Delete** (deleting releases its pins/file).
4. Relaunching the app restores the last tab, route and camera.

## Architecture

```text
apps/android/
  app/                 MainActivity, Open-with handling, navigation, GpxShare
  core/model/          geo/tile math, routes, settings, profiles, layer types, offline specs
  core/data/           Room routes DB, GPX, tile server/store, DEM, offline worker, overlay
                       repository, profiles repository, settings repository, DataGraph
  core/designsystem/   Material 3 theme/components, elevation chart, legends
  core/map/            MapLibre Compose wrapper, MapController, style composer + layer renderers
  feature/map/         Map screen, layer settings sheet + per-kind editors, login WebView
  feature/routes/      Routes library, import, offline controls, share
  feature/settings/    Global settings: profiles.yaml, storage/cache, about
packages/spec/         profiles.yaml, difficulty-mappings.yaml, segments schema
tools/tiles/           Optional legacy tile/sprite build scripts
```

`core/data/DataGraph.kt` is the composition root. `TileUpstream` and
`OverlayTileSourceProvider` isolate tile sources. No map tiles, routes or sample data are bundled
in the APK; all map data comes from the configured URLs.

## Verification

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest :app:assembleDebug :app:assembleRelease`

 CI runs the same checks in `.github/workflows/android.yml`. Release builds enable R8/resource
 shrinking and use `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`)
 or `MAPAPP_STORE_FILE` / `MAPAPP_STORE_PASSWORD` / `MAPAPP_KEY_ALIAS` / `MAPAPP_KEY_PASSWORD` when
 present; otherwise they produce an unsigned release APK. See `apps/android/keystore.properties.example`;
 keep the release keystore and passwords backed up because future APK updates must use the same
 signing key (switching keys requires uninstalling and loses local app data).

### Releasing

Release workflow: `.github/workflows/release.yml`. Add repository secrets
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and
`ANDROID_KEY_PASSWORD`, then push a `v*` tag:

```bash
git tag v0.3.0
git push origin v0.3.0
```

 The workflow builds/tests the signed release APK, verifies the signature with `apksigner`, and
 publishes `map-app-<tag>.apk` plus its SHA-256 to a GitHub Release. Version name comes from the
 tag; `versionCode` is `1000 +` the commit count of the tagged revision.

- Unit tests cover model/map/data: profile parsing/anchors, profile YAML replacement, map source
  resolution/revision and imported data, generic raster URL-derived cache keys, POI colours,
  segments cleanup/auth behavior for the dormant code, style composition, offline planning,
   route rename/delete/cache reset, backup archive round trips, Room v1→v2 migration, and settings
   persistence.
- Instrumented Compose smoke test: `apps/android/app/src/androidTest/.../AppSmokeTest.kt`.
- Emulator (API 35, SwiftShader):
  - Relaunch restored the Map tab, `Blackstrap Updraft Loop` route and saved camera.
  - Layer rows show a switch only; tapping expands; hold-drag moved `OpenFreeMap` from
    index 0 to 2; expanded settings contain rename, kind controls, Duplicate and Delete.
  - Strava yearly/weekly live raster rows replace demo heatmap layers; sign-in hides the bottom
    navigation and Cancel/Done returns to the same expanded layer settings sheet.
  - POI editor is generic (categories, icon key, colour picker with HSV sliders + raw `#FF0000`
    entry); profile `water-sources` renders with the water icon/colour.
  - Settings is concise: `profiles.yaml` + 3 profiles/active profile, Import/Export, storage stats
    and about with no demo text.

## Limitations

- Basemap tiles come from OpenFreeMap (`https://tiles.openfreemap.org/planet`), trail vectors from
  OSM US Sourdough (`https://tiles.openstreetmap.us/vector/sourdough.json`), and terrain from AWS
  Terrarium tiles. Sourdough `highways` carries `mtb:scale`, `mtb:scale:imba` and `sac_scale`;
  difficulty coverage still depends on OSM contributors tagging trails. Change `tile_url` on the
  `trails`/`basemap` layers or `terrain_url` in `map:` to use another compatible source.
- Strava heatmap access is an unofficial personal integration and can change; cached tiles are for
  personal offline use only, not redistribution. Public low-res Strava tiles stop at z11;
  authenticated tiles use z11–15 and are overzoomed above z15.
- The segments layer kind is disabled pending a later design pass.
- MapLibre Native Android has no DEM terrain mesh; tilt uses stronger hillshade relief plus
  building extrusions. Camera zoom caps at z15, matching the configured source ceilings.
