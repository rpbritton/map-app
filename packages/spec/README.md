# packages/spec

Shared, data-driven contracts for map-app. The Android app reads these at runtime; tests and the
tile/demo tools validate them. Adding a profile, layer instance or map feature does not require
Kotlin branching in the UI.

- `profiles.yaml` — **the single built-in profiles file**. It declares:
  - top-level `version`, optional `default` profile key, shared `raster_presets`
    (colour presets: `key`, `title`, swatch `colors`, raster tuning
    `hue_rotate` / `saturation` / `contrast`), and shared `poi_categories` (category key/title,
    matched OSM `kinds`, icon key, default colour). A profile may override either list.
  - a `profiles` list. Each profile declares metadata (`key`, `title`, `tagline`, `icon`,
    `map_hint`), optional profile customisation blocks, an ordered `layers` stack (bottom to top,
    each with `enabled`), and `legends`.
    - `map`: `base_style` (MapLibre base JSON asset), `sprite`, `basemap_url` (OpenFreeMap/
      OpenMapTiles TileJSON or XYZ template; defaults to `https://tiles.openfreemap.org/planet`),
      `overlay_url` (custom OSM overlay pack TileJSON or XYZ template), `terrain_url` /
      `contours_url` XYZ templates, optional `basemap_attribution` / `overlay_attribution` /
      `terrain_attribution` / `contours_attribution`, hillshade tuning
      (`hillshade_flat`, `hillshade_tilted`, `hillshade_reference_tilt`), `max_tilt`,
      selected-trail styling, marker/route-preview/trail fallback colours, and optional
      `waypoint_icons` overrides. Imported MBTiles take precedence over profile URLs, which take
      precedence over bundled sample data.
    - `offline`: `buffer_min_km` / `buffer_max_km` / `buffer_default_km`, per-source zoom ranges
      (`base_*`, `osm_*`, `terrain_*`, `contours_*`) and size estimates.
  - Current layer kinds (each kind has one model/parser, one style renderer and one settings
    editor module):
    - `basemap`: OpenMapTiles-compatible basemap (terrain shading, contours and labels toggles).
      Reads the `basemap` vector source; OpenFreeMap is a source default, not a hard-coded provider.
    - `trails`: trail rendering from a `style_asset` fragment plus automatic difficulty mapping.
      Reads the custom `osm` overlay source (`trail` source-layer), separate from the basemap.
    - `pois`: a generic POI group reading `poi`/`water_point` from the custom `osm` overlay
      source. Settings: `categories` (keys from the profile's
      `poi_categories`), `icon` (icon key from the POI icon set), `color` (`#RRGGBB`, colour
      picker), and `show_labels`. The layer's title is its label; add multiple POI layers for
      different groups/icons/colours. Bundled profiles configure `water-sources` with the water
      category/icon; custom categories map any OSM `kind` values to an icon and colour.
    - `raster`: a generic XYZ raster overlay (PNG or MVT) with optional cookie-auth page and colour
      filter preset. All settings are inline: `tile_url` (XYZ template), optional `login_url` and
      `cookie_domain` for authenticated tiles, optional `tile_format` (`png` default or `mvt`),
      optional `color_preset` (key from `raster_presets`), `opacity`, `min_zoom` / `max_zoom`,
      `tile_size` (256 or 512), `offline_min_zoom` / `offline_max_zoom` (used by corridor caching),
      `request_interval_ms` and optional `request_headers`. There are no provider
      objects, no fixed source names and no URL key: cache/source identity is derived from the
      full `tile_url` hash, so identical URLs share cached tiles and distinct URLs never collide.
      When `login_url` is present, the WebView page is also used as the `Referer` and native tile
      requests use the WebView UA plus image/Sec-Fetch headers, with per-session throttling. The
      bundled profiles include disabled Strava yearly/weekly examples using the authenticated
      `content-a.strava.com` endpoints and `https://www.strava.com/maps/global-heatmap`.
    - `segments`: **disabled in code** for now. The model/renderer/editor/cleaner modules remain
      dormant for a future iteration; YAML with `kind: segments` is rejected and legacy saved
      stacks drop the layer.
    - `route`: selected-route highlight and arrows; stack position decides whether trails draw
      above or below. Settings: `opacity`, `dimmed_opacity`, `show_arrows`, `color`,
      `width_scale`, `arrow_spacing_px`, `arrow_color`, `arrow_outline_color`, `arrow_opacity`,
      `arrow_size_scale`, plus route preview `casing_color`, `casing_width`, `preview_width`.
    - `arrows`: vector one-way direction chevrons (`source: osm_oneway`, reading the custom
      `osm` overlay source) with `vector_layer`,
      `attribute`, `color`, `outline_color`, `opacity`, `spacing_px`, `icon_size_scale`.
- `difficulty-mappings.yaml` — regional difficulty colour mappings used automatically by location:
  `global` (STS), `us` (green / blue / black / double black), `nz` (six grades: white / green /
  blue / dark blue / black / double black), with geographic bounds for automatic selection. There
  is no manual local-colour selector; the map always uses auto-selection. Purple is reserved for
  **Access Road/Trail**, not a difficulty grade.
- `tile-schema.json` — vector tile layers/attributes emitted by the Planetiler profile, including
  `mtb:scale`, `mtb:scale:imba`, `sac_scale`, `oneway`, water points and POIs.
- `segments.schema.json` — trail segment GeoJSON contract kept for the future segments layer
  iteration (the layer kind is currently disabled).
- GPX arrives via Android Open with / Share or the local picker; there is no Drive integration.

Example raster layers sharing auth with a YAML anchor:

```yaml
raster_presets:
  - key: blue
    title: Blue
    colors: ["#D6E9FF", "#3B82F6", "#0B2E6F"]
    hue_rotate: 215
    saturation: 0.35
    contrast: 0.10
  - key: weekly
    title: Weekly rainbow
    colors: ["#0033A0", "#00EEFF", "#44FF67", "#FFE100", "#FF2700"]
    gradient:  # grayscale intensity -> RGBA; empty means normal colored tiles
      - { offset: 0.0, color: "#FFFFFF", alpha: 0.0 }
      - { offset: 0.5, color: "#44FF67", alpha: 0.63 }
      - { offset: 1.0, color: "#DF0000", alpha: 0.63 }

layers:
  - id: strava-yearly
    kind: raster
    title: Strava yearly
    enabled: false
    settings: &strava_auth
      login_url: "https://www.strava.com/maps/global-heatmap"
      cookie_domain: strava.com
      tile_format: png
      color_preset: orange
      opacity: 0.62
      tile_url: "https://content-a.strava.com/identified/globalheat/sport_MountainBikeRide/hot/{z}/{x}/{y}.png?v=19"
  - id: strava-weekly
    kind: raster
    title: Strava weekly
    enabled: false
    settings:
      <<: *strava_auth
      color_preset: weekly
      opacity: 1.0
      tile_url: "https://content-a.strava.com/weeklyheat/{z}/{x}/{y}?sport_types=sport_MountainBikeRide&format=png&colormap=grayscale&missing=empty"
  - id: water-sources
    kind: pois
    title: Water sources
    enabled: true
    settings:
      categories: [water]
      icon: water
      color: "#0F7FA8"
      show_labels: true
```

`raster_presets` entries may define a `gradient` (sorted `offset` + `color` + `alpha` stops).
When present, the local tile server colorizes PNG intensity tiles (red channel) with that ramp;
this is how Strava's grayscale weekly heatmap gets its transparent rainbow rendering. Presets
without `gradient` keep normal colored tiles and apply `hue_rotate`/`saturation`/`contrast`.

Auth is deduplicated internally, not declared as a provider: equal normalized cookie domains
(explicit `cookie_domain`, otherwise the `login_url` host) map to one internal auth id and share
one WebView sign-in session and auth status. Layers without login/cookie settings use direct
unauthenticated tile requests. `demo://` templates remain supported for tests/local fixtures via
`assets/demo/`.

## Profiles are portable

The app loads the bundled `profiles.yaml` plus user-imported profiles stored together in one
app-private `profiles.yaml` file. Settings → **Profiles** → **Import profiles.yaml** validates one
or more profiles and switches to the first; **Export** saves the active profile as YAML. Imported
profiles can be deleted; built-in keys are reserved for import. At the bottom of Layer settings,
the active profile selector has **New profile / Rename / Remove** (removing a built-in writes its
key to `hidden_profiles` in the app-private `profiles.yaml`; the last profile cannot be removed).
The layer stack is first: tap a row to expand it, hold and drag a row to reorder, and use the
switch to enable/disable. Duplicate and delete (with confirmation) live inside the expanded panel;
layer names are editable there too. A sign-in expired prompt on the map only appears when an
*enabled* layer in the active profile uses a session that needs reconnecting.

## Settings ownership

- **Global settings**: active profile key, tile storage/cache, last route/map camera/tab, and
  profile import/export. The selected route, camera and tab are persisted so relaunching returns
  to the same Map view.
- **Profile settings** (stored per profile key; edited in Map → Layer settings): custom layer stack,
  offline corridor buffer, generic POI groups, route placement/styling/preview, inline raster
  settings (URL, auth, format, preset, opacity, zoom/tile size, offline zoom, request interval).
  Profile YAML owns map theme/base style, remote map source URLs, hillshade/camera limits,
  marker/waypoint/preview colours, offline zoom ranges and default buffer. The active profile YAML
  can be edited directly in Settings (profile-level presets/map/offline/POI categories/layers) with
  validation before saving. Difficulty colours are always selected automatically from the map location.
  A blank/unknown stored active profile key resolves to the YAML `default:` profile.
- **Shared sign-in is automatic.** Raster layers with the same normalized cookie
  domain show one shared session card (`Signed in`, `Not signed in`, `Reconnect needed`). When
  signed in only **Forget session** is shown; otherwise Sign in/Reconnect is available.
- **Tile URLs are layer settings.** Editing a layer's `tile_url` changes only that layer's tile
  source/cache key.

Offline routes are saved for **all installed profiles**: the worker uses the largest configured
profile corridor buffer and includes every raster source across every profile, regardless of layer
visibility. Settings lists
offline routes with Retry/Clear, Clear all, stale-data cleanup and a browse-cache limit. Routes can
be renamed or deleted (and their offline files/pins released) from the library card menu.

Style fragments live in `apps/android/core/map/src/main/assets/map_style/`: a pale
OpenMapTiles-schema base plus per-profile trail layer fragments (`osm` source). `MapStyleComposer`
compiles the active profile's YAML layer stack into MapLibre style JSON; each layer kind has its
own renderer under `core/map/.../layers/`. The basemap layer emits its underlay at its stack
position, base labels after data layers, trail labels next, arrow overlays and POIs above,
preserving the trail-first map look.
The `route` layer controls where the selected route highlight lands; legacy stacks without a route
layer keep the old under-trails placement. Waypoint, scrub-marker, user-location, selected-trail
highlight and preview colours come from the profile `map:` block.

Profile-level customisation example:

```yaml
map:
  base_style: map_style/base.json
  sprite: mapapp
  basemap_url: "https://tiles.example.com/basemap/{z}/{x}/{y}.pbf"
  overlay_url: "https://tiles.example.com/osm/{z}/{x}/{y}.pbf"
  terrain_url: "https://tiles.example.com/dem/{z}/{x}/{y}.png"
  contours_url: "https://tiles.example.com/contours/{z}/{x}/{y}.png"
  basemap_attribution: "© Custom basemap"
  overlay_attribution: "© Custom overlay"
  hillshade_flat: 0.12
  hillshade_tilted: 0.46
  max_tilt: 58
  selected_trail_opacity: 0.38
  user_location_color: "#1E6C88"
  trail_access_color: "#854E85"
  waypoint_icons: { summit: terrain, trailhead: parking }
offline:
  buffer_min_km: 2
  buffer_max_km: 5
  buffer_default_km: 3
  base_min_zoom: 10
  base_max_zoom: 14
  osm_min_zoom: 10
  osm_max_zoom: 15
poi_categories:
  - { key: cafe, title: Cafe, kinds: [cafe, bakery], icon: parking, color: "#6C4D38" }
```

The bundled demo segments fixture is retained for the future segments-layer iteration (the layer
kind is currently disabled):

```bash
python3 tools/tiles/demo/make_demo_segments.py
```
