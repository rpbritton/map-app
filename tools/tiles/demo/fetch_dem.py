#!/usr/bin/env python3
"""Downloads Mapzen terrarium elevation tiles and packs them into an MBTiles archive.

Also keeps the raw z14 PNGs on disk so contours/ContourTiles.java can sample them.

Usage:
  python3 fetch_dem.py --dem demo/dem --output demo/out/dem.mbtiles \
      --west 9.44 --south 47.02 --east 9.68 --north 47.30

Tiles come from https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png
(Mapzen / AWS Open Data terrain tiles). z8..z14 are fetched; the MBTiles archive keeps z8..z13
because MapLibre upsamples raster-dem tiles above maxzoom.
"""
import argparse
import concurrent.futures
import math
import os
import sqlite3
import time
import urllib.request

URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"


def lon_to_x(lon, z):
    return int((lon + 180.0) / 360.0 * (1 << z))


def lat_to_y(lat, z):
    r = math.radians(lat)
    return int((1.0 - math.log(math.tan(r) + 1.0 / math.cos(r)) / math.pi) / 2.0 * (1 << z))


def fetch_tile(dem_dir, z, x, y):
    path = os.path.join(dem_dir, str(z), str(x), f"{y}.png")
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return True
    os.makedirs(os.path.dirname(path), exist_ok=True)
    url = URL.format(z=z, x=x, y=y)
    for _ in range(3):
        try:
            with urllib.request.urlopen(url, timeout=30) as r:
                data = r.read()
            with open(path, "wb") as f:
                f.write(data)
            return True
        except Exception:
            time.sleep(0.5)
    return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dem", default="demo/dem")
    ap.add_argument("--output", default="demo/out/dem.mbtiles")
    ap.add_argument("--west", type=float, required=True)
    ap.add_argument("--south", type=float, required=True)
    ap.add_argument("--east", type=float, required=True)
    ap.add_argument("--north", type=float, required=True)
    ap.add_argument("--fetch-maxzoom", type=int, default=14)
    ap.add_argument("--pack-maxzoom", type=int, default=13)
    args = ap.parse_args()

    tiles = []
    for z in range(8, args.fetch_maxzoom + 1):
        for x in range(lon_to_x(args.west, z), lon_to_x(args.east, z) + 1):
            for y in range(lat_to_y(args.north, z), lat_to_y(args.south, z) + 1):
                tiles.append((z, x, y))
    print(f"Fetching {len(tiles)} terrarium tiles (z8..z{args.fetch_maxzoom})...")
    failed = 0
    with concurrent.futures.ThreadPoolExecutor(16) as pool:
        for ok in pool.map(lambda t: fetch_tile(args.dem, *t), tiles):
            if not ok:
                failed += 1
    if failed:
        raise SystemExit(f"{failed} tiles failed to download")

    os.makedirs(os.path.dirname(os.path.abspath(args.output)), exist_ok=True)
    if os.path.exists(args.output):
        os.remove(args.output)
    con = sqlite3.connect(args.output)
    con.execute("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
    con.execute("CREATE UNIQUE INDEX tile_index ON tiles (zoom_level, tile_column, tile_row)")
    con.execute("CREATE TABLE metadata (name TEXT, value TEXT)")
    written = 0
    for z, x, y in tiles:
        if z > args.pack_maxzoom:
            continue
        with open(os.path.join(args.dem, str(z), str(x), f"{y}.png"), "rb") as f:
            data = f.read()
        con.execute("INSERT OR REPLACE INTO tiles VALUES (?, ?, ?, ?)", (z, x, (1 << z) - 1 - y, data))
        written += 1
    for k, v in [
        ("name", "map-app demo terrain"),
        ("format", "png"),
        ("type", "baselayer"),
        ("bounds", f"{args.west},{args.south},{args.east},{args.north}"),
        ("minzoom", "8"),
        ("maxzoom", str(args.pack_maxzoom)),
        ("attribution", "Terrain: Mapzen / AWS Elevation Tiles (terrarium)"),
    ]:
        con.execute("INSERT OR REPLACE INTO metadata VALUES (?, ?)", (k, v))
    con.commit()
    con.close()
    print(f"Wrote {written} tiles to {args.output} ({os.path.getsize(args.output)} bytes)")
    print(f"Raw z{args.fetch_maxzoom} PNGs remain in {args.dem} for contour generation.")


if __name__ == "__main__":
    main()
