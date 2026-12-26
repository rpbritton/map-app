# Demo tile pipeline

Builds the bundled Blackstrap Hill / Falmouth and East Windham, Maine, plus Highland Mountain Bike Park (Northfield, New Hampshire) demo assets under
`apps/android/core/data/src/main/assets/demo/tiles/`:

| Asset | Source | Notes |
| ----- | ------ | ----- |
| `vector.mbtiles` | OSM Maine/New Hampshire extracts + `profile/MtbProfile.java` (Planetiler) | z8–z15, 300 tiles, gzipped MVT; layers documented in `packages/spec/tile-schema.json` |
| `dem.mbtiles` | Mapzen / AWS terrarium tiles (`demo/fetch_dem.py`) | z8–13 PNG raster-dem for hillshade (36 tiles, 3.5 MB) |
| `contours.mbtiles` | `contours/ContourTiles.java` sampled from the z14 DEM | z11–z14 transparent PNG overlay, 20 m contours / 100 m index (90 tiles, ~0.8 MB) |
| `heatmap/{yearly,monthly}/…` | `demo/make_heatmap_tiles.py` | 65 mock PNG raster tiles generated from the bundled demo GPX routes for the `demo-heatmap` provider |

 Demo GPX routes and `hints.geojson` live next to the tiles in `assets/demo/` and are built by
 `demo/build_demo_routes.py` from OSM ways + the same DEM. Regenerate the bundled mock heatmap
 raster tiles (used by the `demo-heatmap` YAML provider) with:

```bash
python3 demo/make_heatmap_tiles.py
```

The app itself never runs this pipeline; it is a PC-side build step for the bundled sample data.
`vector.mbtiles` is loaded as the custom `osm` overlay pack (`trail`, `poi`, `water_point`); the
default basemap comes from OpenFreeMap's OpenMapTiles tiles. Build a regional pack with the same
profile and import it under Settings → Map data as the OSM overlay (or host it as `overlay_url`).
`demo/blackstrap-difficulty.tsv` and `demo/highland-difficulty.tsv` are bundled-sample-only
enrichments: OSM has very few `mtb:scale` tags in these extracts, so the sample builds pass
`-Dmapapp.overrides=...` to add Trailforks-like variety; real OSM builds omit them and stay untouched.
For named trails the TSV values replace both `mtb:scale` and `mtb:scale:imba` (not just missing
tags), so partial OSM IMBA tags cannot conflict with the curated demo grades. The Highland ratings
were checked against the 2026 trail map and 2024 XC map (e.g. ODB/ODC/Maiden Voyage/Faux Pine are
double black).

The current demo archives contain both regions (merge Highland z9+ tiles into the Falmouth
archives; the z8 overview tile stays Falmouth). `demo/make_sprites.py` regenerates the bundled
MapLibre waypoint sprite sheet under `core/map/src/main/assets/map_style/sprites/`. It mirrors
the gpx.studio symbol set (`symbols.ts`) and renders Lucide (ISC) glyphs into rose pins;
it requires Pillow, `svg.path`, and Lucide SVGs in `$LUCIDE_DIR`.

## Prerequisites

- JDK 25 (Planetiler 0.11.2 requires it). JDK 17 is enough for the Android app and `ContourTiles`.
- Python 3 + Pillow for heatmap and sprite generation.
- Network access for Geofabrik, S3 terrain tiles and Overpass.

## 1. Vector tiles (Planetiler)

```bash
mkdir -p work/sources work/out
curl -L -o work/planetiler.jar \
  https://github.com/onthegomap/planetiler/releases/download/v0.11.2/planetiler.jar
curl -L -o work/sources/maine.osm.pbf \
  https://download.geofabrik.de/north-america/us/maine/maine-latest.osm.pbf

javac -proc:none -sourcepath /tmp -cp work/planetiler.jar -d work/classes profile/MtbProfile.java
java -Xmx4g -Dmapapp.overrides=demo/blackstrap-difficulty.tsv \
  -cp work/planetiler.jar:work/classes com.rpbritton.mapapp.tiles.MtbProfile \
  --osm-path=work/sources/maine.osm.pbf --bounds=-70.38,43.71,-70.24,43.81 \
  --output=work/out/vector.mbtiles --maxzoom=15 --threads=8
```

`MtbProfile` writes `land`, `water`, `waterway`, `trail` (with `mtb_scale`, `imba`, `sac`),
`road`, `building`, `water_point`, `poi`, `peak`, `place`. Swap the PBF for any region; the
schema stays the same. `demo/fetch_dem.py` + `ContourTiles` also take a bbox if you change region.

## 2. Terrain + contours

```bash
python3 demo/fetch_dem.py --dem work/dem --output work/out/dem.mbtiles \
  --west -70.38 --south 43.71 --east -70.24 --north 43.81

javac -d work/classes-contours contours/ContourTiles.java
java -Xmx4g -cp work/classes-contours:work/planetiler.jar \
  com.rpbritton.mapapp.tiles.ContourTiles \
  --dem-dir=work/dem --output=work/out/contours.mbtiles \
  --west=-70.38 --south=43.71 --east=-70.24 --north=43.81
```

`ContourTiles` needs a SQLite JDBC driver on the classpath; `planetiler.jar` bundles one, which is
why it is added above.

## 3. Demo GPX routes and directional hints

```bash
curl -s --data-urlencode data@demo/overpass-query.overpassql \
  https://overpass-api.de/api/interpreter > work/out/overpass.json

python3 demo/build_demo_routes.py --ways work/out/overpass.json --dem work/dem \
  --out ../../apps/android/core/data/src/main/assets/demo/gpx \
  --hints ../../apps/android/core/data/src/main/assets/demo/hints.geojson
```

The script stitches connected OSM ways into sample tracks (Blackstrap Updraft Loop, Greenline Flow,
Happy Cats Ridge, Stone Ridge Traverse, Blackstrap Hike, plus Highland Park Loop in the Highland
build) and samples elevations from the DEM. Hints are chunks of OSM `oneway=yes` trails (5 features)
used to exercise the chevron layer and offline hint caching.

## 4. Copy assets into the app

```bash
cp work/out/vector.mbtiles   ../../apps/android/core/data/src/main/assets/demo/tiles/vector.mbtiles
cp work/out/dem.mbtiles      ../../apps/android/core/data/src/main/assets/demo/tiles/dem.mbtiles
cp work/out/contours.mbtiles ../../apps/android/core/data/src/main/assets/demo/tiles/contours.mbtiles
```

`DemoMbtilesUpstream` copies these from `assets/demo/tiles` into `filesDir/demo` on first launch
(asset version is stamped in `.assets-version`). `app/build.gradle.kts` marks `*.mbtiles` as
`noCompress` so SQLite can open the copies efficiently.

## Attribution

- OSM data © OpenStreetMap contributors (ODbL).
- Terrain: Mapzen / AWS Elevation Tiles (terrarium dataset).
- Glyphs: Noto Sans Regular/Bold from the MapLibre demo font server (SIL OFL).
