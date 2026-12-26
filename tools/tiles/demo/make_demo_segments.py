#!/usr/bin/env python3
"""Generate bundled demo trail segments for the Blackstrap / Updraft demo area.

Reads the bundled vector MBTiles, pulls real named trail geometries near the Blackstrap Updraft
Loop, and writes raw `segments.geojson` with realistic dirty input:
  - Raven Trail has several overlapping pseudo-DH segments so the app's cleaner/deduper works.
  - Greenline Trail has forward and reverse copies so bidirectional dedupe is exercised.

Output: apps/android/core/data/src/main/assets/demo/segments.geojson
"""
from __future__ import annotations

import gzip
import json
import math
import sqlite3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
MBTILES = ROOT / "apps/android/core/data/src/main/assets/demo/tiles/vector.mbtiles"
OUT = ROOT / "apps/android/core/data/src/main/assets/demo/segments.geojson"
ZOOM = 14
EARTH_RADIUS_M = 6371008.8

# Trails that cross or connect to the Blackstrap Updraft Loop.
TARGET_TRAILS = [
    "Greenline Trail",
    "Raven Trail",
    "Updraft Trail",
    "Flow Creek",
    "Bustamove",
]


def read_varint(data: bytes, index: int) -> tuple[int, int]:
    shift = 0
    value = 0
    while True:
        byte = data[index]
        index += 1
        value |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return value, index
        shift += 7


def parse_fields(data: bytes):
    index = 0
    fields = []
    while index < len(data):
        key, index = read_varint(data, index)
        field = key >> 3
        wire = key & 7
        if wire == 0:
            value, index = read_varint(data, index)
        elif wire == 1:
            value = data[index:index + 8]
            index += 8
        elif wire == 2:
            length, index = read_varint(data, index)
            value = data[index:index + length]
            index += length
        elif wire == 5:
            value = data[index:index + 4]
            index += 4
        else:
            raise ValueError(f"unsupported protobuf wire type {wire}")
        fields.append((field, wire, value))
    return fields


def zigzag(value: int) -> int:
    return (value >> 1) ^ -(value & 1)


def parse_layer(data: bytes):
    name = ""
    keys: list[str] = []
    values: list[str] = []
    raw_features = []
    extent = 4096
    for field, _wire, value in parse_fields(data):
        if field == 1:
            name = value.decode()
        elif field == 2:
            raw_features.append(value)
        elif field == 3:
            keys.append(value.decode())
        elif field == 4:
            text = None
            for inner_field, _inner_wire, inner_value in parse_fields(value):
                if inner_field == 1:
                    text = inner_value.decode(errors="ignore")
            values.append(text)
        elif field == 5:
            extent = value
    features = []
    for raw in raw_features:
        tags: list[int] = []
        feature_type = 0
        geometry: list[int] = []
        for field, _wire, value in parse_fields(raw):
            if field == 2:
                index = 0
                while index < len(value):
                    tag, index = read_varint(value, index)
                    tags.append(tag)
            elif field == 3:
                feature_type = value
            elif field == 4:
                index = 0
                while index < len(value):
                    command, index = read_varint(value, index)
                    geometry.append(command)
        props: dict[str, str] = {}
        for i in range(0, len(tags) - 1, 2):
            if tags[i] < len(keys) and tags[i + 1] < len(values):
                props[keys[tags[i]]] = values[tags[i + 1]]
        if feature_type != 2:  # LineString
            continue
        points = []
        x = y = 0
        index = 0
        while index < len(geometry):
            command = geometry[index]
            index += 1
            command_id = command & 7
            count = command >> 3
            if command_id in (1, 2):
                for _ in range(count):
                    x += zigzag(geometry[index])
                    y += zigzag(geometry[index + 1])
                    index += 2
                    points.append((x, y))
        if len(points) >= 2:
            features.append((props, points))
    return name, extent, features


def tile_to_lonlat(tx: int, ty_tms: int, z: int, px: int, py: int, extent: int) -> tuple[float, float]:
    ty = (1 << z) - 1 - ty_tms
    n = 1 << z
    lon = ((tx + px / extent) / n) * 360.0 - 180.0
    lat = math.degrees(math.atan(math.sinh(math.pi * (1.0 - 2.0 * ((ty + py / extent) / n)))))
    return lon, lat


def load_named_trails() -> dict[str, list[tuple[float, float]]]:
    con = sqlite3.connect(MBTILES)
    rows = con.execute(
        "select zoom_level, tile_column, tile_row, tile_data from tiles where zoom_level = ?",
        (ZOOM,),
    ).fetchall()
    con.close()
    pieces: dict[str, list[list[tuple[float, float]]]] = {}
    for z, tx, ty_tms, data in rows:
        if data[:2] == b"\x1f\x8b":
            data = gzip.decompress(data)
        for field, _wire, value in parse_fields(data):
            if field != 3:
                continue
            layer_name, extent, features = parse_layer(value)
            if layer_name != "trail":
                continue
            for props, points in features:
                name = props.get("name", "")
                if name not in TARGET_TRAILS:
                    continue
                coords = [tile_to_lonlat(tx, ty_tms, z, px, py, extent) for px, py in points]
                pieces.setdefault(name, []).append(coords)

    stitched: dict[str, list[tuple[float, float]]] = {}
    for name in TARGET_TRAILS:
        if name in pieces:
            stitched[name] = stitch(pieces[name])[0]
    return stitched


def dist(a: tuple[float, float], b: tuple[float, float]) -> float:
    lat1, lat2 = math.radians(a[1]), math.radians(b[1])
    d_lat = lat2 - lat1
    d_lon = math.radians(b[0] - a[0])
    h = math.sin(d_lat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(d_lon / 2) ** 2
    return 2 * EARTH_RADIUS_M * math.asin(min(1.0, math.sqrt(h)))


def stitch(pieces: list[list[tuple[float, float]]], tolerance_m: float = 25.0):
    chains = [list(p) for p in pieces if len(p) >= 2]
    changed = True
    while changed:
        changed = False
        for i in range(len(chains)):
            if changed:
                break
            for j in range(i + 1, len(chains)):
                a = chains[i]
                b = chains[j]
                if dist(a[-1], b[0]) <= tolerance_m:
                    merged = a + b[1:]
                elif dist(a[-1], b[-1]) <= tolerance_m:
                    merged = a + list(reversed(b))[1:]
                elif dist(a[0], b[-1]) <= tolerance_m:
                    merged = b + a[1:]
                elif dist(a[0], b[0]) <= tolerance_m:
                    merged = list(reversed(b)) + a[1:]
                else:
                    continue
                chains[i] = merged
                del chains[j]
                changed = True
                break
    return chains


def jitter(points: list[tuple[float, float]], index: int) -> list[tuple[float, float]]:
    # Small lateral/along-track noise (~2-5 m) for realistic duplicate GPS traces.
    if len(points) < 2:
        return points
    amp = 0.00002 + 0.000012 * (index % 3)
    out = []
    for i, (lon, lat) in enumerate(points):
        phase = math.sin((i + index * 3) * 0.7)
        out.append((lon + amp * phase, lat + amp * 0.6 * math.cos((i + index) * 0.5)))
    return out


def main() -> int:
    trails = load_named_trails()
    features = []

    def add(feature_id: str, name: str, coords: list[tuple[float, float]]):
        if len(coords) < 2:
            return
        features.append(
            {
                "type": "Feature",
                "properties": {"id": feature_id, "name": name},
                "geometry": {
                    "type": "LineString",
                    "coordinates": [[round(lon, 6), round(lat, 6)] for lon, lat in coords],
                },
            }
        )

    for name in TARGET_TRAILS:
        coords = trails.get(name)
        if not coords:
            print(f"warning: no trail geometry found for {name}")
            continue
        slug = name.lower().replace("/", "-").replace(" ", "-")
        add(slug, name, coords)
        if name == "Raven Trail":
            # Six overlapping DH-style variants; the app's cleaner should keep one Raven line.
            n = len(coords)
            variants = [
                (0.00, 1.00),
                (0.03, 0.96),
                (0.08, 0.92),
                (0.01, 0.90),
                (0.12, 0.98),
                (0.05, 0.85),
            ]
            for i, (start, end) in enumerate(variants[1:], start=1):
                lo = int(n * start)
                hi = max(lo + 2, int(n * end))
                add(f"raven-dh-{i}", f"Raven DH {i}", jitter(coords[lo:hi], i))
        if name == "Greenline Trail":
            # Same trail mapped both ways; dedupe should produce one bidirectional segment.
            add("greenline-return", "Greenline Trail", list(reversed(coords)))

    OUT.write_text(json.dumps({"type": "FeatureCollection", "features": features}, separators=(",", ":")))
    print(f"Wrote {len(features)} raw segments to {OUT}")
    for f in features:
        print(f"  {f['properties']['id']}: {f['properties']['name']} ({len(f['geometry']['coordinates'])} pts)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
