# map-app

Minimal, offline-first Android outdoor map and GPX viewer, driven by **YAML profiles** in one `profiles.yaml` file (Mountain bike, Hiking, Gravel today; adding running, road cycling, etc. is a new entry in `profiles.yaml` plus a trail style fragment).

The app is deliberately **trail-first**: no cloud account or Drive integration. A GPX arrives through Android's **Open with / Share** flow (or the local file picker), opens focused on the map, can be cached offline per corridor, and can be shared to a watch app such as Coros.

## Screenshots

Representative captures from the emulator (API 35); layout has since moved to a neutral paper-and-ink UI theme:

| Routes | Selected route + waypoints | Waypoints on map |
| --- | --- | --- |
| ![Routes](docs/screenshots/01-routes.png) | ![Route on map](docs/screenshots/05-map-route.png) | ![Waypoints](docs/screenshots/20-waypoints.png) |

| Trail map | Trail card + scrubbable elevation profile | Layers |
| --- | --- | --- |
| ![MTB network](docs/screenshots/13-map-mtb.png) | ![Trail card](docs/screenshots/15-map-trail.png) | ![Layers](docs/screenshots/06-map-layers.png) |

| Hiking | Gravel | Route legend (US colours) |
| --- | --- | --- |
| ![Hiking](docs/screenshots/07-map-hiking.png) | ![Gravel](docs/screenshots/12-map-gravel.png) | ![US legend](docs/screenshots/17-legend-us.png) |

| Heatmap colour presets + opacity | Blackstrap Updraft Loop segments | Mock heatmap + segments |
| --- | --- | --- |
| ![Heatmap settings](docs/screenshots/24-heatmap-settings.png) | ![Segments](docs/screenshots/25-segments-blackstrap-updraft.png) | ![Heatmap + segments](docs/screenshots/26-blackstrap-updraft-heatmap.png) |

| profiles.yaml settings | Layer quick actions + Route layer | POI custom colours |
| --- | --- | --- |
| ![Settings profiles file](docs/screenshots/27-settings-profiles-file.png) | ![Layer quick actions](docs/screenshots/28-layer-quick-actions.png) | ![POI custom colours](docs/screenshots/29-poi-custom-color.png) |

| POI custom colour rendered on map |
| --- |
| ![Custom green parking marker](docs/screenshots/30-poi-custom-marker.png) |

Additional captures: `04-route-offline`, `08-settings`, `09-settings-offline`, `10-overlay-form`, `11-share-sheet`, `16-map-rotated`, `18-elevation-zoom`, `19-user-location`, `22-layer-config`.

## Highlights

- **Profiles and map layers are YAML, not code.** One `packages/spec/profiles.yaml` file holds the `profiles` list, shared `heatmap_presets`, legends and each profile's ordered layer stack (topo map, heatmap instances, route, trails, segments, OSM arrows, POIs), including inline per-layer heatmap settings (`tile_url`, `url_key`, optional `login_url`/`cookie_domain`, `tile_format`, `color_preset`, opacity) and POI colours (`colors`). YAML anchors work for duplicates. `packages/spec/difficulty-mappings.yaml` defines regional colour scales (`global`, `us`, `nz`) selected automatically by map location. No service endpoint, provider object or profile layer list is hard-coded in Kotlin; each layer kind has one model/parser, style renderer and settings editor module. See [`packages/spec/README.md`](packages/spec/README.md).
- **Base map and layers are one reorderable stack.** The topo basemap is itself a layer, and the selected route highlight is a `route` layer so its stack position decides whether trails draw over or under it. Each profile starts with ordered layers; Map → **Layer settings** can switch profiles at the top, and each layer row has only move up, move down, enable/disable and expand. Expanded settings rename the layer and configure its type: terrain/contours/labels, trail labels, POI categories/labels/custom marker colours, heatmap colour preset / opacity / inline tile URL / URL key / login URL / cookie domain / tile format, segments cleanup/dedupe/opacity/spacing, route opacity/arrows, OSM one-way arrows opacity/spacing. Duplicate and delete (with confirmation) live inside the expanded panel so deletion is not accidental; Add layer adds any kind. Local difficulty-colour selection was removed; profiles keep a custom stack and offline corridor buffer. Waypoints, location and scrub marker stay in fixed bands at the end of the stack.
- **Trailforks-inspired trail rendering.** Pale basemap, muted roads/water/contours, saturated green/blue/black/double-black trails, purple **Access Road/Trail** (`highway=track`), neutral gray for unrated paths. Purple is reserved for access roads and is no longer an NZ difficulty colour; NZ follows grades 1–6 with white/green/blue/dark-blue/black/double-black.
- **Routes are a strong amber/orange highlight under the trails.** `#FFB300` at 82% opacity, matching the elevation profile line, with no casing; base-map trails and their casings draw on top. Trails stay slightly thinner across all profiles. Only the currently selected route draws, and closing its card hides it.
- **Trail details are compact and scrubbable.** Tap a rendered trail; OSM ways split by tile borders or named-way fragmentation are stitched into the connected whole trail when they share an OSM way id or the same name **and** trail class, then sampled every ~12 m against the bundled Terrarium DEM (offline). The selected trail gets a wider translucent line in its rating colour drawn underneath the trail. The card shows only name, class/surface, distance, ascent/descent and the elevation profile; the difficulty badge is intentionally omitted. Drag the profile to read distance/elevation; the map shows a small amber route-coloured scrub circle at the scrubbed position on both trails and routes. The water-teal user-location marker and its halo are also smaller.
- **Routes open straight onto the map with minimal chrome.** The Routes library uses the Material 3 `SearchBar` tonal pill (no outline, tonal elevation 3dp, leading search icon, clear action) filtering by name and description (token match, clear button, no-results state). Each route card shows a real MapLibre map snapshot of its corridor with the GPX outline drawn on top (amber line), replacing the old gradient cover and elevation sparkline; a lightweight map-like GPX outline renders instantly while the snapshot loads. Tapping a route in the library or importing a GPX selects it on the map with its amber highlight and scrubbable/zoomable elevation profile. There is no separate route-detail screen. The map summary card omits source labels, waypoint counts, offline controls and explanatory rating text; offline caching stays on the Routes library cards.
- **Trail selection is transient over a route.** When a route is open, tapping trail A → B → C keeps the route active underneath; **×** or system Back closes the trail card and returns to the same route. Back on a route card clears the route.
- **Route stats stay minimal.** Route time estimates and route difficulty calculations were removed; route cards show distance and elevation gain only, from GPX data. Trail difficulty colours remain for map/trail interpretation.
- **Map chrome is minimal and edge-to-edge.** The map renders underneath the floating bottom navigation pill; cards and attribution sit above it. Only layers, compass/north reset, and my-location buttons remain on the right. Profile switching lives at the top of Map → Layer settings; Settings is global only (profile YAML import/export, storage, app info). 3D is gesture-only (two-finger tilt), with no toggle button. Both **Fit route** and **Fit trail** are icon buttons in their cards.
- **GPX waypoints.** Top-level `<wpt>` elements (name, description, type, symbol, elevation) are parsed and shown as small symbol-only rose pins for the selected route (gpx.studio icon set, no map labels or descriptions); waypoint coordinates are included in route bounds so they fit on the map. Tapping a pin opens a compact waypoint card (name, type/elevation, symbol icon); **×** or Back returns to the route. Waypoints are also projected onto the route elevation profile as small rose pins with their tip on the curve. Waypoints round-trip through `GpxCodec.write` for share fallback.
- **Elevation profiles pinch-zoom and pan.** Two fingers pinch/pan the visible range (up to 12×), a draggable viewport bar scrolls while zoomed, and reset returns to 1×. This applies to both map route cards and trail cards.
- **User location marker.** Location permission is requested on first map open; a compact water-teal dot with white ring and translucent halo marks the device position, with a locate button to recenter. Uses Android `LocationManager` (no Play Services dependency).
- **Offline corridors cover every profile.** Toggle a route offline and WorkManager caches base tiles, terrain, contours, trail segments and enabled heatmap sources across all installed profiles. The corridor uses the largest configured profile buffer (2–5 km per profile, edited in Map → Layer settings). One SQLite tile store is shared across routes with ref-counted pins and LRU cleanup.
- **Heatmap layers are fully self-contained in YAML.** There are no provider objects: each heatmap layer carries `tile_url`, `url_key`, optional `login_url`/`cookie_domain`, `tile_format`, `color_preset` and `opacity`; duplicates can share settings with YAML anchors and each layer's `enabled` state is in YAML. Strava-like colour presets (`Orange`, `Blue`, `Purple`, `Sunset`, `Pink`, `Contrast`) are defined in the profile's `heatmap_presets` and shown as swatches in layer settings alongside the opacity slider. The app deduplicates equal normalized cookie domains internally into one auth session, so shared-auth layers use one WebView sign-in and auth status automatically. 401/403 becomes a passive "Reconnect" prompt. UI names stay neutral ("Shared session · <domain>", "Segments"); no service-specific Kotlin or UI strings.
- **Segments layer with cleaning, deduplication and live endpoints.** The old trail-direction-hints layer is now `Segments`: translucent gray lines with line-placed chevrons. Raw traces are cleaned (near-duplicate points removed, jitter simplified, tiny fragments dropped) and near-overlapping traces collapse to the longest geometry so repeated DH segments no longer stack. A trail mapped in both directions merges to one line marked bidirectional and rendered with a two-way chevron. Layer settings expose optional `segments_url` (HTTP(S) GeoJSON; blank uses bundled demo, supports `{bbox}`/`{west}/{south}/{east}/{north}`), optional shared `login_url`/`cookie_domain`, cleanup, dedupe, opacity and chevron spacing.
- **Mock heatmap and segment data are bundled.** Demo heatmap layers use inline `tile_url` templates under `demo://` (for example `demo://heatmap/yearly/{z}/{x}/{y}.png`), backed by 65 generated raster tiles (`assets/demo/heatmap/{yearly,monthly}/<z>/<x>/<y>.png`) derived from the bundled demo GPX routes. `assets/demo/segments.geojson` contains raw Blackstrap/Updraft-area trails (Greenline, Raven, Updraft, Flow Creek, Bustamove), including six overlapping Raven DH traces and a bidirectional Greenline copy. Enable a Heatmap layer in Layer settings to see it; replace its inline tile URL (and optional login/cookie settings) with the real endpoint. URL names and layer names are arbitrary: naming a layer `weekly` and defining a `weekly` template containing `/weekly/` works without code changes. Regenerate with `python3 tools/tiles/demo/make_heatmap_tiles.py` and `python3 tools/tiles/demo/make_demo_segments.py`.
- **One profiles file.** Settings → **PROFILES FILE** shows `profiles.yaml`. Built-in profiles live together in the bundled `profiles.yaml`; imported profiles are saved together in one app-private `profiles.yaml`, never as separate files. **Import profiles.yaml** accepts one or more profiles (validated, reserved built-in keys, switches to the first); **Export profile** saves the active profile as YAML. Imported profiles are listed with delete actions. `ProfileRepository` composes the bundled file plus the app-private file into a live catalog observed by all ViewModels.

## GPX workflow

1. On a PC, save/export a `.gpx` route anywhere convenient (for example Google Drive or local files).
2. On Android open the `.gpx` from the Drive or Files app via **Open with → map-app**, or use **+** in the Routes tab to pick it from device storage.
3. The GPX is copied to app storage immediately, deduplicated by SHA-256 content hash, and opened focused on the map with the amber route overlay.
4. Scrub the elevation profile on the map route card to see the point on the route; toggle offline on the route's library card to cache its corridor.
5. **Share GPX** opens `ACTION_SEND` with the local GPX file via FileProvider so Coros (or any GPX app) can receive it.

`ACTION_VIEW` and `ACTION_SEND` accept GPX MIME types and `application/octet-stream` (validated by filename/`<gpx` content when read). There is no Drive browser, OAuth, or SAF folder picker. Sample routes are bundled for first launch.

## Architecture

```text
apps/android/
  app/                 MainActivity, Open-with intent handling, navigation, GpxShare
  core/model/          Geo/tile math, routes/stats, app settings, sport profiles, trail profile builder
  core/data/           Room routes DB, GPX codec, RouteRepository, tile store/server, DEM elevation,
                       corridor offline downloader/WorkManager, overlay providers, DataGraph
  core/designsystem/   Material 3 theme/components, scrubbable elevation chart, legends
  core/map/            MapLibre Compose wrapper, MapController, style composer + per-layer renderers, GeoJSON builders
  feature/map/         Map screen, trail/route selection, trail card with elevation profile, per-layer settings editors
  feature/routes/      Routes library, import, offline controls, share
  feature/settings/    Global settings: profiles.yaml import/export, storage/cache, app info
packages/spec/         profiles.yaml (all profiles), difficulty-mappings.yaml, tile schema, segments schema
tools/tiles/           Planetiler profile, DEM/contour builders, sample data scripts
```

`core/data/DataGraph.kt` is the composition root. `TileUpstream` and `OverlayTileSourceProvider` isolate tile sources; the bundled MBTiles can be replaced by a remote XYZ endpoint without changing the map or repository code.

## Sample data

The bundled demo covers **Blackstrap Hill / Falmouth and East Windham, Maine**, plus **Highland Mountain Bike Park, Northfield, New Hampshire**:

- `assets/demo/tiles/vector.mbtiles` (300 tiles, 1.6 MB) — OSM vector trails/roads/water/POIs, with `mtb:scale`/`imba`/`sac`/`oneway` preserved.
- `assets/demo/tiles/dem.mbtiles` (36 tiles, 3.5 MB, z8–13 Terrarium) + `contours.mbtiles` (90 tiles, ~0.8 MB).
- Six bundled GPX files; four seed into the Routes library (`Blackstrap Updraft Loop`, `Greenline Flow`, `Happy Cats Ridge`, `Highland Park Loop`). Updraft and Highland each include three demo waypoints. `assets/demo/segments.geojson` contains 11 raw demo segments generated from the bundled vector tiles by `tools/tiles/demo/make_demo_segments.py`; after cleaning/dedupe they become 5 trails, with Raven collapsed from 6 overlapping DH traces and Greenline marked bidirectional. `assets/demo/heatmap/` contains 65 generated mock yearly/monthly heatmap tiles built from those GPX routes by `tools/tiles/demo/make_heatmap_tiles.py`.
- OSM has almost no MTB difficulty tags in these extracts (East Windham has none at all), so the sample build uses `tools/tiles/demo/blackstrap-difficulty.tsv` and `highland-difficulty.tsv` (`-Dmapapp.overrides=...`) to add demo-only ratings for those networks, including **Bustamove → Blue**, **Saw Whet Trail → Blue** and **Updraft Trail → Blue**. The Highland table is checked against the official trail map and XC map: **ODB/ODC/Maiden Voyage/Faux Pine → double black**, **Upper Happy Hour/Hellion/Doctor's Orders/Stumpline/Hey Joe/Ye North → black**, **Freedom Trail/Meadow's End/Easy Rider → green**, and **Cat's Paw/Happy Hour/Pass the Buck/Buckshot/Moose Tracks → blue**. Demo overrides replace both STS and IMBA attributes per named trail. Real OSM builds ignore these files. Access roads (`highway=track`) get purple from the style class rule. When the bundled tile asset version changes, unpinned tile caches and MapLibre's ambient cache are cleared so updated ratings/geometry appear on existing installs.

Rebuild the sample vector tiles:

```bash
cd tools/tiles
java -cp planetiler.jar:out com.rpbritton.mapapp.tiles.MtbProfile \
  -Dmapapp.overrides=demo/blackstrap-difficulty.tsv \
  --osm-path=/path/to/maine.osm.pbf --output=vector.mbtiles \
  --maxzoom=15 --bounds=-70.38,43.71,-70.24,43.81 --force
```

## Verification

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest :app:assembleDebug`

- **128 unit tests, 0 failures** across model/map/data: style expression validation, configurable route-layer placement/opacity/arrows, layer ordering, amber route highlight with translucent gray line-placed direction chevrons / one-way trail direction arrows from OSM oneway tags / waypoints as small symbol-only rose gpx.studio sprite pins (no map labels; 38 icon types) / amber scrub marker / smaller water-teal location dot, palette/access/NZ automatic mapping, heatmap colour presets, POI custom-colour icon metadata, segments cleanup/dedupe/bidirectional handling, live segments URLs/bbox expansion/shared auth, single profiles.yaml parsing/writing, profiles.yaml import merge, legacy per-profile migration, sport profile catalog, GPX codec (tracks, route fallback, waypoint parse/write and bounds), waypoint projection onto elevation profiles, route repository (content-hash dedupe, offline state, reconcile), tile store ref-counting, loopback tile server, offline downloader, overlay providers, settings, trail-profile sampling/stats, elevation-profile interpolation/viewport slicing, trail segment stitching, and waypoint GeoJSON.
- **Emulator (API 35, SwiftShader) final build**: sample seeding; tapping a route in the library opens the map directly with the route selected (no detail page), summary card shows name + distance/ascent with icon-only fit/close buttons and the elevation profile; three rose waypoint pins appear on the route elevation profile; map waypoint pins are symbol-only with no labels; selected route is an amber/orange `#FFB300` highlight matching the elevation profile, drawn under the trails; tapping a trail over the route gives a wider translucent rating-colour halo under the trail and an icon-only **Fit trail** button that recenters the camera; tapping a waypoint pin opens its card and **×** returns to the route card; the trail card shows no difficulty badge; A → B → C trail taps followed by system Back return to the route card; trail-first map with no routes drawn by default; map renders beneath the floating bottom nav; right-side controls are layers, compass and location only (no 3D toggle, no sport pill); the route scrub marker is an amber circle and the user-location dot/halo are smaller water-teal; location permission + marker verified with `adb emu geo fix` and recenter button; multi-segment tapping stitches split OSM ways of the same class; Open-with import, share sheet, overlay WebView form.
- **Profiles/layers/inline heatmap pass (emulator)**: expanded Heatmap (yearly) in Layer settings and confirmed no provider selector, only inline Tile URL `demo://heatmap/yearly/{z}/{x}/{y}.png`, URL key `yearly`, Login URL (optional), Cookie domain (optional), Tile format PNG/Vector and Opacity. Setting Login URL `https://a.co` produced a shared session card (`Shared session · a.co`, `Not signed in`); duplicating the layer changed it to `Shared by 2 heatmap layers`, showing internal auth dedupe. With clean defaults, enabling yearly served/cached `/tiles/overlay/direct/yearly/2d494a5f1450/...` under source `overlay:direct:yearly:2d494a5f1450`; the mock heatmap rendered on the map. Offline-caching the first route finished (`Offline · 3.2 MB`) with WorkManager `SUCCESS` and 31 overlay tiles pinned. No style/crash errors.
- **Segments + heatmap presets pass (emulator)**: Layer settings has no local difficulty-colour selector; expanded Heatmap (yearly) shows six profile-defined swatches (`Orange`, `Blue`, `Purple`, `Sunset`, `Pink`, `Contrast`), opacity, inline URL/auth fields and tile format. Selecting Blue applied the preset and enabling yearly loaded/cached 9 `overlay:direct:yearly:2d494a5f1450` tiles. On Blackstrap Updraft Loop, the demo segments layer (default enabled) rendered translucent gray lines with chevrons; the bundled raw data has 11 entries (6 overlapping Raven traces + bidirectional Greenline) and cleans to 5 trails. Captures: `24-heatmap-settings.png`, `25-segments-blackstrap-updraft.png`, `26-blackstrap-updraft-heatmap.png`. No fatal/style errors.
- **profiles.yaml + layer-module pass (emulator)**: Settings shows `PROFILES FILE`, `profiles.yaml`, `3 profiles · 0 imported · active: Mountain bike`, and single-line `Import profiles.yaml` / `Export profile` buttons. Layer settings shows the built-in `Route` layer; every row has only move up/down, enable switch and expand. Expanded Route exposes layer name, Direction arrows, Opacity, Duplicate layer and Delete layer; expanded Water sources exposes categories, per-category `COLORS` with Hex input (`#FF0000` turned the water swatch red while keeping the rest of the UI unchanged), Duplicate layer and Delete layer. Setting parking to `#00FF00`, adding the category, and centring on a demo parking POI rendered a generated green `P` marker on the map (custom icon generation verified, no missing-image errors). Route/segments/map still render identically in default profile order. Captures: `27-settings-profiles-file.png`, `28-layer-quick-actions.png`, `29-poi-custom-color.png`, `30-poi-custom-marker.png`. No fatal/style errors.
- **Live overlay integration pass (emulator)**: configured Heatmap (yearly) with inline live Tile URL `https://tile.openstreetmap.org/{z}/{x}/{y}.png`, URL key `live-osm`; MapLibre fetched/cached 15 real HTTP PNG tiles under `overlay:direct:live-osm:f65928ca3a8e` with no auth/style errors. Strava's heatmap tile endpoint returns HTTP 403 without a signed-in session; Trailforks blocks unauthenticated API requests (403).
- **Live segments integration pass (emulator + local HTTP)**: served a live GeoJSON endpoint over host HTTP via `adb reverse`, configured Segments URL `http://127.0.0.1:8099/segments.geojson?bbox={bbox}`, and confirmed the app requested expanded route bounds (`-70.351711,43.757749,-70.291418,43.806084`), received the live GeoJSON, and rendered translucent gray segments with chevrons over Blackstrap Updraft Loop. MockWebServer tests cover bbox expansion, cookie forwarding and 401 → Reconnect state.
- **Known emulator caveat**: under software SwiftShader, full-map transitions can occasionally trigger an input-dispatch ANR; force-stop/relaunch recovers and no app crash/main-thread fault is logged. Real-device GPU rendering should not hit it.
- **Not verified in this VM**: the Drive app's own "Open with" content-URI grant (shell-installed content URIs lacked grants; an equivalent file-URI import path was verified), Coros receiving the share intent, and real third-party overlay cookies.

## Limitations / next steps

- Real tile hosting: bundled MBTiles cover the demo regions only; a full country/region pipeline or hosted vector endpoint is a deployment step.
- 3D view is a two-finger tilt gesture plus stronger hillshade; MapLibre Native Android 13.8 has no DEM mesh terrain.
- Bundled mock heatmap tiles and demo segments cover the demo regions only; real heatmap/segments endpoints need sign-in (WebView login from a layer's shared-session card in Layer settings). Login/cookie settings are inline per heatmap/segments layer in YAML or Layer settings; layers with the same normalized cookie domain share one session. Real Strava/Trailforks endpoint access still requires valid account credentials; public OSM raster tiles and generic GeoJSON/XYZ endpoints were tested live.
- No Drive/OAuth/SAF folder sync by design; GPX comes through Open with/Share or the local file picker.
