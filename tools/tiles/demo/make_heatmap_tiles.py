#!/usr/bin/env python3
"""Generate deterministic mock heatmap raster tiles from the bundled demo GPX routes.

Output: apps/android/core/data/src/main/assets/demo/heatmap/<period>/<z>/<x>/<y>.png

The tiles are bundled mock data for the `demo-heatmap` provider in the sample profiles. They let
the heatmap layers, layer settings, offline caching and provider plumbing be exercised without a
third-party account or network access. Real providers remain configured in YAML.
"""
from __future__ import annotations

import math
import shutil
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[3]
GPX_DIR = ROOT / "apps/android/core/data/src/main/assets/demo/gpx"
OUT_DIR = ROOT / "apps/android/core/data/src/main/assets/demo/heatmap"

ZOOMS = range(10, 16)
TILE_SIZE = 256

PERIOD_FILES = {
    "yearly": [
        "demo-blackstrap-updraft.gpx",
        "demo-blackstrap-hike.gpx",
        "demo-greenline-flow.gpx",
        "demo-happy-cats-ridge.gpx",
        "demo-stone-ridge.gpx",
        "demo-highland-park-loop.gpx",
    ],
    "monthly": [
        "demo-blackstrap-updraft.gpx",
        "demo-greenline-flow.gpx",
        "demo-highland-park-loop.gpx",
    ],
}


def load_tracks(files: list[str]) -> list[list[tuple[float, float]]]:
    tracks = []
    for name in files:
        path = GPX_DIR / name
        if not path.exists():
            continue
        root = ET.parse(path).getroot()
        points = []
        for node in root.iter():
            if node.tag.rsplit("}", 1)[-1] != "trkpt":
                continue
            try:
                points.append((float(node.attrib["lat"]), float(node.attrib["lon"])))
            except (KeyError, ValueError):
                continue
        if len(points) >= 2:
            tracks.append(points)
    return tracks


def tile_xy(lat: float, lon: float, z: int) -> tuple[float, float]:
    n = 2 ** z
    x = (lon + 180.0) / 360.0 * n
    lat_rad = math.radians(lat)
    y = (1.0 - math.log(math.tan(lat_rad) + 1.0 / math.cos(lat_rad)) / math.pi) / 2.0 * n
    return x, y


def ramp(t: float) -> tuple[int, int, int]:
    t = max(0.0, min(1.0, t))
    stops = [
        (0.00, (30, 95, 255)),
        (0.28, (0, 210, 135)),
        (0.52, (250, 232, 20)),
        (0.76, (255, 135, 0)),
        (1.00, (255, 45, 45)),
    ]
    for (t0, c0), (t1, c1) in zip(stops, stops[1:]):
        if t <= t1:
            f = (t - t0) / (t1 - t0) if t1 > t0 else 0.0
            return tuple(int(round(c0[i] + (c1[i] - c0[i]) * f)) for i in range(3))
    return stops[-1][1]


def render_tile(tracks: list[list[tuple[float, float]]], z: int, x: int, y: int, line_width: int) -> Image.Image:
    density = Image.new("L", (TILE_SIZE, TILE_SIZE), 0)
    draw = ImageDraw.Draw(density)
    ox, oy = x * TILE_SIZE, y * TILE_SIZE
    for track in tracks:
        pts = []
        for lat, lon in track:
            gx, gy = tile_xy(lat, lon, z)
            pts.append((gx * TILE_SIZE - ox, gy * TILE_SIZE - oy))
        if len(pts) >= 2:
            draw.line(pts, fill=190, width=line_width, joint="curve")
    density = density.filter(ImageFilter.GaussianBlur(radius=3.2))

    out = Image.new("RGBA", (TILE_SIZE, TILE_SIZE), (0, 0, 0, 0))
    src = density.load()
    dst = out.load()
    for py in range(TILE_SIZE):
        for px in range(TILE_SIZE):
            value = src[px, py]
            if value <= 10:
                continue
            t = min(1.0, value / 225.0)
            r, g, b = ramp(t)
            alpha = int(20 + 205 * min(1.0, t * 1.25))
            dst[px, py] = (r, g, b, min(225, alpha))
    return out


def main() -> int:
    if OUT_DIR.exists():
        shutil.rmtree(OUT_DIR)
    total = 0
    for period, files in PERIOD_FILES.items():
        tracks = load_tracks(files)
        if not tracks:
            print(f"No GPX tracks available for {period}", file=sys.stderr)
            return 1
        all_points = [p for track in tracks for p in track]
        line_width = 6 if period == "yearly" else 4
        for z in ZOOMS:
            tiles = {tuple(int(math.floor(v)) for v in tile_xy(lat, lon, z)) for lat, lon in all_points}
            for x, y in sorted(tiles):
                image = render_tile(tracks, z, x, y, line_width)
                target = OUT_DIR / period / str(z) / str(x) / f"{y}.png"
                target.parent.mkdir(parents=True, exist_ok=True)
                image.save(target, optimize=True)
                total += 1
            print(f"{period} z{z}: {len(tiles)} tiles")
    print(f"Wrote {total} mock heatmap tiles to {OUT_DIR}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
