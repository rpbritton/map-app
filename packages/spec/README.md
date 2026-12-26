# packages/spec

Shared, data-driven contracts for map-app. The Android app reads these at runtime; tests and the
tile/demo tools validate them. Adding a profile, layer instance or map feature does not require
Kotlin branching in the UI.

- `profiles.yaml` — **the single built-in profiles file**. It declares:
  - top-level `version`, optional `default` profile key, and shared `heatmap_presets`
    (Strava-like colour presets: `key`, `title`, swatch `colors`, raster tuning
    `hue_rotate` / `saturation` / `contrast`). A profile may override them with its own list.
  - a `profiles` list. Each profile declares metadata (`key`, `title`, `tagline`, `icon`,
    `map_hint`), an ordered `layers` stack (bottom to top, each with `enabled`), and `legends`.
  - Current layer kinds (each kind has one model/parser, one style renderer and one settings
    editor module):
    - `topo`: composite basemap (terrain shading, contours and labels toggles)
    - `trails`: trail rendering from a `style_asset` fragment plus automatic difficulty mapping
    - `pois`: OSM POI categories (`water`, `parking`, `viewpoint`, `shelter`, `hut`, `picnic`,
      `camp`, `bike_repair`), optional labels, and optional per-category `colors`
      (`category: "#RRGGBB"`) rendered as generated tinted marker icons
    - `heatmap`: all settings inline: `tile_url` (XYZ template), `url_key` (source/cache name),
      optional `login_url` and `cookie_domain` for authenticated tiles, optional `tile_format`
      (`png` default or `mvt`), optional `color_preset` (key from `heatmap_presets`), and
      `opacity`. There are no provider objects and no fixed period enum: a user can name a layer
      `weekly` and set `tile_url: "https://example.com/weekly/{z}/{x}/{y}.png"` plus
      `url_key: weekly`. When `login_url` is present, the WebView page is also used as the
      `Referer` and native tile requests use the WebView UA plus image/Sec-Fetch headers, with
      per-session throttling. The bundled profiles include disabled Strava heatmap examples
      (`heatmap-strava`) that require signing in at `https://www.strava.com/maps/global-heatmap`.
    - `segments`: translucent gray trail-segment lines with chevrons. Leave `segments_url` blank
      for the bundled demo GeoJSON, or set an HTTP(S) GeoJSON endpoint with optional
      `{bbox}` / `{west}` / `{south}` / `{east}` / `{north}` placeholders; optional `login_url`
      and `cookie_domain` share the same deduplicated session mechanism as heatmaps. Other
      settings are `opacity`, `spacing_px`, `cleanup` and `dedupe`. The app cleans jitter/short
      fragments and merges overlapping or opposite-direction segments (bidirectional ones render a
      two-way chevron).
    - `route`: selected-route highlight and arrows (`opacity`, `show_arrows`); its position in
      `layers` decides whether trails draw above or below the route.
    - `arrows`: OSM one-way direction chevrons (`source: osm_oneway`), with opacity/spacing.
- `difficulty-mappings.yaml` — regional difficulty colour mappings used automatically by location:
  `global` (STS), `us` (green / blue / black / double black), `nz` (six grades: white / green /
  blue / dark blue / black / double black), with geographic bounds for automatic selection. There
  is no manual local-colour selector; the map always uses auto-selection. Purple is reserved for
  **Access Road/Trail**, not a difficulty grade.
- `tile-schema.json` — vector tile layers/attributes emitted by the Planetiler profile, including
  `mtb:scale`, `mtb:scale:imba`, `sac_scale`, `oneway`, water points and POIs.
- `segments.schema.json` — trail segment GeoJSON contract (schema only; no service names).
  Live segment endpoints are configured per layer with `segments_url` and receive the current
  route/viewport bounds when those placeholders are present.
- GPX arrives via Android Open with / Share or the local picker; there is no Drive integration.

Example heatmap layers sharing auth with a YAML anchor:

```yaml
heatmap_presets:
  - key: blue
    title: Blue
    colors: ["#D6E9FF", "#3B82F6", "#0B2E6F"]
    hue_rotate: 215
    saturation: 0.35
    contrast: 0.10

layers:
  - id: heatmap-weekly
    kind: heatmap
    title: weekly
    enabled: false
    settings: &heatmap_auth
      login_url: "https://example.com/login"
      cookie_domain: example.com
      tile_format: png
      color_preset: blue
      opacity: 0.62
      tile_url: "https://example.com/weekly/{z}/{x}/{y}.png"
      url_key: weekly             # source/cache identifier
  - id: heatmap-monthly
    kind: heatmap
    title: monthly
    enabled: false
    settings:
      <<: *heatmap_auth
      tile_url: "https://example.com/monthly/{z}/{x}/{y}.png"
      url_key: monthly
  - id: segments
    kind: segments
    title: Segments
    enabled: true
    settings:
      source: demo
      opacity: 0.62
      spacing_px: 65
      cleanup: true
      dedupe: true
```

Auth is deduplicated internally, not declared as a provider: equal normalized cookie domains
(explicit `cookie_domain`, otherwise the `login_url` host) map to one internal auth id and share
one WebView sign-in session and auth status. Layers without login/cookie settings use direct
unauthenticated tile requests.

`demo://` tile templates select the bundled mock source and map their path under
`apps/android/core/data/src/main/assets/demo/` (no login/network). The sample profiles define
`tile_url: demo://heatmap/yearly/...` and `/monthly/...` inline, with no provider configuration.

## Profiles are portable

The app loads the bundled `profiles.yaml` plus user-imported profiles stored together in one
app-private `profiles.yaml` file. Settings → **Profiles file** **Import profiles.yaml** validates
one or more profiles and switches to the first; **Export profile** saves the active profile as YAML.
Imported profiles can be deleted; built-in keys are reserved. Profile switching and editing live at
the top of Map → Layer settings. Layer names are editable there, so a user can create/duplicate a
heatmap layer and name it `weekly`. In Layer settings the row exposes only move up, move down,
enable/disable and expand; duplicate and delete (with confirmation) live inside the expanded panel.

## Settings ownership

- **Global settings**: active profile key, tile storage/cache, and profile import/export.
- **Profile settings** (stored per profile key; edited in Map → Layer settings): custom layer stack,
  offline corridor buffer, POI colours, route placement/opacity, inline heatmap settings
  (`tile_url`, `url_key`, `login_url`, `cookie_domain`, `tile_format`, `color_preset`, opacity)
  and live segments settings (`segments_url`, `login_url`, `cookie_domain`, cleanup/dedupe).
  Difficulty colours are always selected automatically from the map location.
- **Shared sign-in is automatic.** Heatmap and segments layers with the same normalized cookie
  domain show one shared session card (`Signed in`, `Not signed in`, `Reconnect needed`) and one
  Sign in / Reconnect / Forget session control. Editing another layer's URL or title does not
  affect it.
- **Tile URLs are layer settings.** Editing a layer's `tile_url`/`url_key` changes only that
  layer's tile source/cache key.

Offline routes are saved for **all installed profiles**: the worker uses the largest configured
profile corridor buffer and includes enabled heatmap sources across every profile.

Style fragments live in `apps/android/core/map/src/main/assets/map_style/`: a pale Topo-style base
plus per-profile trail layer fragments. `MapStyleComposer` compiles the active profile's YAML
layer stack into MapLibre style JSON; each layer kind has its own renderer under
`core/map/.../layers/`. The topo layer emits its underlay at its stack position, base labels after
data layers, trail labels next, arrow overlays and POIs above, preserving the trail-first map look.
The `route` layer controls where the selected route highlight lands; legacy stacks without a route
layer keep the old under-trails placement. Waypoints, scrub marker and user location stay fixed.

Mock heatmap tiles are generated deterministically from the bundled demo GPX routes. The sample
heatmap layers define inline `tile_url` templates under `demo://` with `yearly` and `monthly` URL
keys; any number of additional named layers/URLs can be added to a profile without code changes:

```bash
python3 tools/tiles/demo/make_heatmap_tiles.py
```

Demo segments are generated from the bundled vector tiles around the Blackstrap Updraft Loop and
intentionally include overlapping Raven DH traces plus a bidirectional Greenline copy so cleanup
and dedupe are exercised in the demo:

```bash
python3 tools/tiles/demo/make_demo_segments.py
```
