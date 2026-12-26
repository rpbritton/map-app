#!/usr/bin/env python3
"""Builds the bundled demo GPX routes + directional hint GeoJSON from OSM + terrarium DEM.

Inputs:
  --ways  Overpass JSON for `way["mtb:scale"]` + named paths/tracks in the demo region bbox
  --dem   directory of Mapzen terrarium tiles (z14: <dem>/14/<x>/<y>.png)
  --out   directory for demo GPX files
  --hints output path for hints.geojson

The script stitches connected OSM ways into routes near known trail centres and samples
elevations from the DEM so elevation profiles are realistic. It is a demo-data tool only; the
app itself never runs Python.
"""
import argparse
import json
import math
import os
import struct
import zlib

DEM_ZOOM = 14
EARTH = 6371008.8


# ---------------------------------------------------------------------------------------------
# PNG / terrarium helpers (pure stdlib)
# ---------------------------------------------------------------------------------------------
def read_png_rgb(path):
    with open(path, "rb") as f:
        data = f.read()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", "not a png"
    pos = 8
    width = height = None
    color_type = None
    bit_depth = None
    idat = []
    while pos < len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        ctype = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if ctype == b"IHDR":
            width, height, bit_depth, color_type, _, _, _ = struct.unpack(">IIBBBBB", chunk)
        elif ctype == b"IDAT":
            idat.append(chunk)
        elif ctype == b"IEND":
            break
    assert bit_depth == 8 and color_type in (2, 6), f"unsupported png {bit_depth}/{color_type}"
    bpp = 3 if color_type == 2 else 4
    raw = zlib.decompress(b"".join(idat))
    stride = width * bpp
    rows = []
    prev = bytearray(stride)
    idx = 0
    for _ in range(height):
        ftype = raw[idx]
        idx += 1
        line = bytearray(raw[idx:idx + stride])
        idx += stride
        if ftype == 1:
            for i in range(bpp, stride):
                line[i] = (line[i] + line[i - bpp]) & 0xFF
        elif ftype == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif ftype == 3:
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                line[i] = (line[i] + ((a + prev[i]) >> 1)) & 0xFF
        elif ftype == 4:
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                b = prev[i]
                c = prev[i - bpp] if i >= bpp else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pr) & 0xFF
        rows.append(line)
        prev = line
    return width, height, bpp, rows


class Dem:
    def __init__(self, root):
        self.root = root
        self.cache = {}

    def _tile(self, tx, ty):
        key = (tx, ty)
        if key in self.cache:
            return self.cache[key]
        path = os.path.join(self.root, str(DEM_ZOOM), str(tx), f"{ty}.png")
        if not os.path.exists(path):
            self.cache[key] = None
            return None
        w, h, bpp, rows = read_png_rgb(path)
        elev = []
        for row in rows:
            out = []
            for px in range(w):
                r, g, b = row[px * bpp], row[px * bpp + 1], row[px * bpp + 2]
                out.append((r * 256.0 + g + b / 256.0) - 32768.0)
            elev.append(out)
        self.cache[key] = (w, h, elev)
        return self.cache[key]

    def elevation(self, lat, lon):
        n = 1 << DEM_ZOOM
        x = (lon + 180.0) / 360.0 * n
        lat_r = math.radians(max(-85.05, min(85.05, lat)))
        y = (1.0 - math.log(math.tan(lat_r) + 1.0 / math.cos(lat_r)) / math.pi) / 2.0 * n
        tx, ty = int(x), int(y)
        px = min(255, max(0, int((x - tx) * 256)))
        py = min(255, max(0, int((y - ty) * 256)))
        tile = self._tile(tx, ty)
        if tile is None:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                tile = self._tile(tx + dx, ty + dy)
                if tile:
                    break
        if tile is None:
            return 1200.0
        w, h, elev = tile
        return elev[min(h - 1, py)][min(w - 1, px)]


# ---------------------------------------------------------------------------------------------
# Geometry helpers
# ---------------------------------------------------------------------------------------------
def dist(a, b):
    r = math.radians(1.0)
    dlat = (b[0] - a[0]) * r
    dlon = (b[1] - a[1]) * r
    sa = math.sin(dlat / 2)
    sb = math.sin(dlon / 2)
    h = sa * sa + math.cos(a[0] * r) * math.cos(b[0] * r) * sb * sb
    return 2 * EARTH * math.asin(min(1.0, math.sqrt(h)))


def line_len(pts):
    return sum(dist(pts[i], pts[i + 1]) for i in range(len(pts) - 1))


def nearest_point_dist(pts, center):
    return min(dist(p, center) for p in pts)


def way_points(way):
    return [(p["lat"], p["lon"]) for p in way["geometry"]]


def key(p):
    # Shared OSM nodes have identical coordinates; snapping to ~10 m also joins
    # ways whose junction nodes differ slightly between extracts.
    return (round(p[0] * 10000), round(p[1] * 10000))


def parse_scale(v):
    if v is None:
        return None
    try:
        return int(str(v).strip()[0])
    except Exception:
        return None


# ---------------------------------------------------------------------------------------------
# Route builder
# ---------------------------------------------------------------------------------------------
def build_route(ways, center, mode, target_km, seed_filter=None):
    entries = []
    for w in ways:
        t = w.get("tags", {})
        if "geometry" not in w or len(w["geometry"]) < 2:
            continue
        hw = t.get("highway")
        if hw not in ("path", "track", "footway", "bridleway", "steps", "cycleway", "pedestrian"):
            continue
        pts = way_points(w)
        length = line_len(pts)
        if length < 30:
            continue
        if mode == "mtb" and hw in ("footway", "steps"):
            continue
        if mode == "mtb" and t.get("sac_scale") in ("demanding_alpine_hiking", "difficult_alpine_hiking", "alpine_hiking") and "mtb:scale" not in t:
            continue
        entries.append({"way": w, "pts": pts, "len": length, "tags": t})

    if not entries:
        raise SystemExit("no candidate ways for mode " + mode)

    endpoints = {}
    for idx, e in enumerate(entries):
        endpoints.setdefault(key(e["pts"][0]), []).append((idx, 0))
        endpoints.setdefault(key(e["pts"][-1]), []).append((idx, 1))

    def seed_score(entry):
        t = entry["tags"]
        d = nearest_point_dist(entry["pts"], center)
        has_tag = ("mtb:scale" in t) if mode == "mtb" else ("sac_scale" in t)
        if seed_filter and not seed_filter(entry):
            return 1e18
        return d - (150 if has_tag else 0) - min(entry["len"], 800) * 0.2

    target = target_km * 1000.0
    seeds = sorted(entries, key=seed_score)[:15]

    for seed in seeds:
        seed_scale = parse_scale(seed["tags"].get("mtb:scale"))
        seed_sac = seed["tags"].get("sac_scale")
        expansions = [0]

        def compatible(e):
            t = e["tags"]
            if mode == "mtb":
                scale = parse_scale(t.get("mtb:scale"))
                if seed_scale is not None and scale is not None and abs(scale - seed_scale) > 3:
                    return False
                if "mtb:scale" not in t and t.get("sac_scale") in ("demanding_alpine_hiking", "difficult_alpine_hiking", "alpine_hiking"):
                    return False
                return True
            sac = t.get("sac_scale")
            if seed_sac and sac and sac != seed_sac:
                return True if t.get("highway") == "track" else False
            return t.get("highway") in ("path", "track", "bridleway", "footway")

        best = {"pts": None, "len": 0.0}

        def extend(pts, used):
            if expansions[0] > 8000:
                return pts
            expansions[0] += 1
            total = line_len(pts)
            if total >= target:
                if total > best["len"]:
                    best["pts"], best["len"] = pts, total
                return pts
            if total > best["len"]:
                best["pts"], best["len"] = pts, total
            cur = pts[-1]
            cands = []
            for idx, end in endpoints.get(key(cur), []):
                if idx in used:
                    continue
                e = entries[idx]
                if not compatible(e):
                    continue
                p = list(e["pts"])
                if key(p[0]) != key(cur):
                    p.reverse()
                if key(p[-1]) == key(cur):
                    continue  # closed loop way; not useful as continuation
                score = e["len"] + (250 if e["tags"].get("name") else 0)
                cands.append((score, idx, p))
            cands.sort(reverse=True, key=lambda c: c[0])
            for _, idx, p in cands[:5]:
                new_pts = list(pts)
                for q in p:
                    if not new_pts or dist(new_pts[-1], q) > 0.4:
                        new_pts.append(q)
                res = extend(new_pts, used | {idx})
                if line_len(res) >= target:
                    return res
            return best["pts"]

        spts = list(seed["pts"])
        if dist(spts[0], center) < dist(spts[-1], center):
            spts.reverse()
        result = extend(spts, {entries.index(seed)})
        if result and line_len(result) >= target * 0.6:
            out = []
            for p in result:
                if not out or dist(out[-1], p) > 0.4:
                    out.append(p)
            return out

    raise SystemExit(f"could not build a {target_km} km {mode} route near {center}")


# ---------------------------------------------------------------------------------------------
# Hints builder
# ---------------------------------------------------------------------------------------------
def build_hints(ways, clusters, max_per_cluster=28):
    features = []
    for name, (s, w, n, e) in clusters.items():
        count = 0
        for way in ways:
            t = way.get("tags", {})
            if "geometry" not in way:
                continue
            hw = t.get("highway")
            if hw not in ("path", "track"):
                continue
            # Only real one-way OSM tags carry direction; way digitization order is not a hint.
            if t.get("oneway") not in ("yes", "1", "-1"):
                continue
            if "mtb:scale" not in t and "sac_scale" not in t and not t.get("name"):
                continue
            pts = way_points(way)
            if len(pts) < 3:
                continue
            clat = (s + n) / 2
            clon = (w + e) / 2
            if not (s <= pts[0][0] <= n and w <= pts[0][1] <= e):
                continue
            # Split the way into ~350m chunks so chevrons appear along the trail.
            chunk = [pts[0]]
            chunk_len = 0.0
            chunks = []
            for i in range(1, len(pts)):
                d = dist(pts[i - 1], pts[i])
                if chunk_len + d > 350 and len(chunk) >= 2:
                    chunks.append(chunk)
                    chunk = [pts[i - 1], pts[i]]
                    chunk_len = d
                else:
                    chunk.append(pts[i])
                    chunk_len += d
            if len(chunk) >= 2:
                chunks.append(chunk)
            for ci, c in enumerate(chunks):
                if len(c) < 2 or line_len(c) < 60:
                    continue
                features.append({
                    "type": "Feature",
                    "properties": {
                        "id": f"way-{way['id']}-{ci}",
                        "name": t.get("name") or ("MTB trail" if "mtb:scale" in t else "Hiking trail"),
                        "mtb_scale": t.get("mtb:scale"),
                        "sac_scale": t.get("sac_scale"),
                    },
                    "geometry": {
                        "type": "LineString",
                        "coordinates": [[round(lon, 6), round(lat, 6)] for lat, lon in c],
                    },
                })
                count += 1
                if count >= max_per_cluster:
                    break
            if count >= max_per_cluster:
                break
    return {"type": "FeatureCollection", "features": features}


def write_gpx(path, name, desc, points, dem):
    lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        '<gpx version="1.1" creator="map-app demo" xmlns="http://www.topografix.com/GPX/1/1">',
        "  <metadata>",
        f"    <name>{xml_escape(name)}</name>",
        f"    <desc>{xml_escape(desc)}</desc>",
        "  </metadata>",
        "  <trk>",
        f"    <name>{xml_escape(name)}</name>",
        f"    <desc>{xml_escape(desc)}</desc>",
        "    <trkseg>",
    ]
    for lat, lon in points:
        ele = dem.elevation(lat, lon)
        lines.append(f'      <trkpt lat="{lat:.6f}" lon="{lon:.6f}"><ele>{ele:.1f}</ele></trkpt>')
    lines += ["    </trkseg>", "  </trk>", "</gpx>", ""]
    with open(path, "w") as f:
        f.write("\n".join(lines))


def xml_escape(s):
    return (s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;"))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ways", required=True)
    ap.add_argument("--dem", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--hints", required=True)
    args = ap.parse_args()

    data = json.load(open(args.ways))
    ways = [e for e in data["elements"] if e["type"] == "way"]
    dem = Dem(args.dem)
    os.makedirs(args.out, exist_ok=True)

    specs = [
        {
            "id": "demo-blackstrap-updraft",
            "name": "Blackstrap Updraft Loop",
            "desc": "Blackstrap Hill Preserve singletrack: Greenline and Updraft climbs into flowing descents.",
            "center": (43.7785, -70.3220),
            "mode": "mtb",
            "target_km": 4.8,
            "exclude": [],
        },
        {
            "id": "demo-greenline-flow",
            "name": "Greenline Flow",
            "desc": "Fast, rolling loop through Blackstrap Hill's central trail network.",
            "center": (43.7766, -70.3230),
            "mode": "mtb",
            "target_km": 4.2,
            "exclude": [],
        },
        {
            "id": "demo-happy-cats-ridge",
            "name": "Happy Cats Ridge",
            "desc": "Northern ridge circuit linking Happy Cats, Raven and Rocky Ridge trails.",
            "center": (43.7885, -70.3240),
            "mode": "mtb",
            "target_km": 5.5,
            "exclude": [],
        },
        {
            "id": "demo-stone-ridge",
            "name": "Stone Ridge Traverse",
            "desc": "Longer southern traverse across Stone Ridge and the Falmouth conservation corridor.",
            "center": (43.7590, -70.3340),
            "mode": "mtb",
            "target_km": 6.0,
            "exclude": [],
        },
        {
            "id": "demo-blackstrap-hike",
            "name": "Blackstrap Hill Preserve Loop",
            "desc": "Family-friendly hiking loop through Blackstrap Hill Preserve and Hadlock Community Forest.",
            "center": (43.7656, -70.3272),
            "mode": "hike",
            "target_km": 4.5,
            "exclude": [],
        },
    ]

    for spec in specs:
        excluded = set(spec.get("exclude", []))
        pts = build_route(
            ways,
            spec["center"],
            spec["mode"],
            spec["target_km"],
            seed_filter=(lambda e, ex=excluded: e["way"]["id"] not in ex) if excluded else None,
        )
        length = line_len(pts)
        out = os.path.join(args.out, spec["id"] + ".gpx")
        write_gpx(out, spec["name"], spec["desc"], pts, dem)
        print(f"{spec['id']}: {len(pts)} pts, {length / 1000:.1f} km, ele {dem.elevation(*pts[0]):.0f}-{max(dem.elevation(*p) for p in pts):.0f} m")
        spec["pts"] = pts

    hints = build_hints(
        ways,
        {
            "blackstrap": (43.720, -70.370, 43.800, -70.290),
        },
        max_per_cluster=48,
    )
    with open(args.hints, "w") as f:
        json.dump(hints, f, separators=(",", ":"))
    print(f"hints: {len(hints['features'])} features -> {args.hints}")


if __name__ == "__main__":
    main()
