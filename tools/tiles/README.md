# Optional tile and sprite tools

The app does not bundle tile data. Runtime map data comes from OpenFreeMap
(`https://tiles.openfreemap.org/planet`) and terrain from AWS Terrarium tiles, configured in
`packages/spec/profiles.yaml`.

These scripts are optional development helpers (sprite regeneration and legacy Planetiler/contour
experiments) and are not used by the app build or bundled profiles.

Regenerate the bundled MapLibre sprite sheets with:

```bash
python3 tools/tiles/demo/make_sprites.py
```
