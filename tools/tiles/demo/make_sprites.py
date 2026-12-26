#!/usr/bin/env python3
"""Generates the bundled MapLibre waypoint sprite sheet.

Icon keys and GPX symbol names mirror gpx.studio's symbol set
(https://github.com/gpxstudio/gpx.studio/blob/main/website/src/lib/data/symbols.ts),
rendered from Lucide (ISC) SVGs into rose pins matching the map palette.
Requires Pillow, svg.path, and Lucide SVGs in $LUCIDE_DIR (default .cache/lucide);
set $SVGPATH_SRC to the svg.path src directory when it is not installed.
"""
import json, math, os, sys
_here = os.path.dirname(os.path.abspath(__file__))
_out = os.path.abspath(os.path.join(_here, "..", "..", "..", "apps", "android", "core", "map", "src", "main", "assets", "map_style", "sprites"))
_out = os.environ.get("MAPAPP_SPRITE_OUT", _out)
if os.environ.get("SVGPATH_SRC"):
    sys.path.insert(0, os.environ["SVGPATH_SRC"])
from svg.path import parse_path
from PIL import Image, ImageDraw, ImageFilter
import xml.etree.ElementTree as ET

OUT = _out
SVG_DIR = os.environ.get('LUCIDE_DIR', os.path.join(_here, '.cache', 'lucide'))
os.makedirs(OUT, exist_ok=True)
ROSE = (214, 51, 108, 255)
WHITE = (255, 255, 255, 255)

# gpx.studio symbol key -> lucide-static icon name (matching website/src/lib/data/symbols.ts)
LUCDE = {
    'alert': 'triangle-alert', 'anchor': 'anchor', 'bank': 'landmark', 'beach': 'shell',
    'bike_trail': 'bike', 'binoculars': 'binoculars', 'building': 'building-2',
    'campground': 'tent', 'car': 'car', 'car_repair': 'wrench',
    'convenience_store': 'shopping-basket', 'crossing': 'x', 'department_store': 'shopping-basket',
    'drinking_water': 'droplet', 'exit': 'door-open', 'lodge': 'house', 'lodging': 'bed',
    'forest': 'trees', 'gas_station': 'fuel', 'ground_transportation': 'train-front',
    'hotel': 'bed', 'house': 'house', 'information': 'info', 'park': 'tree-deciduous',
    'parking_area': 'circle-parking', 'pharmacy': 'cross', 'picnic_area': 'utensils',
    'restaurant': 'utensils', 'restricted_area': 'construction', 'restroom': 'toilet',
    'road': 'brick-wall', 'scenic_area': 'binoculars', 'shelter': 'tent',
    'shopping_center': 'shopping-basket', 'shower': 'shower-head', 'summit': 'mountain',
    'telephone': 'phone', 'water_source': 'droplet',
}
SPRITE_KEYS = ['waypoint-pin'] + [f'wpt-{k}' for k in sorted(LUCDE)]

def add_round_caps(draw, pts, fill, width):
    r = width / 2
    for (x, y) in (pts[0], pts[-1]):
        draw.ellipse([x - r, y - r, x + r, y + r], fill=fill)

def render_svg_icon(name, px, stroke_w):
    path = os.path.join(SVG_DIR, f'{name}.svg')
    root = ET.parse(path).getroot()
    scale = px / 24.0
    img = Image.new('RGBA', (px, px), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    line_w = max(1, round(stroke_w))

    def P(x, y):
        return (x * scale, y * scale)

    for el in root.iter():
        tag = el.tag.split('}')[-1]
        if tag == 'path':
            dstr = el.attrib.get('d', '')
            if not dstr: continue
            subpaths = []
            cur = []
            for seg in parse_path(dstr):
                cls = seg.__class__.__name__
                if cls == 'Move':
                    if cur: subpaths.append(cur)
                    cur = [P(seg.end.real, seg.end.imag)]
                elif cls == 'Close':
                    if cur:
                        cur.append(P(seg.end.real, seg.end.imag))
                        subpaths.append(cur)
                        cur = []
                else:
                    if not cur:
                        cur = [P(seg.start.real, seg.start.imag)]
                    n = 18 if cls in ('CubicBezier', 'QuadraticBezier', 'Arc') else 2
                    for i in range(1, n + 1):
                        z = seg.point(i / n)
                        cur.append(P(z.real, z.imag))
            if cur: subpaths.append(cur)
            for sp in subpaths:
                if len(sp) >= 2:
                    d.line(sp, fill=WHITE, width=line_w, joint='curve')
                    add_round_caps(d, sp, WHITE, line_w)
        elif tag == 'circle':
            cx = float(el.attrib['cx']); cy = float(el.attrib['cy']); r = float(el.attrib['r'])
            d.ellipse([P(cx - r, cy - r), P(cx + r, cy + r)], outline=WHITE, width=line_w)
        elif tag == 'line':
            x1 = float(el.attrib['x1']); y1 = float(el.attrib['y1'])
            x2 = float(el.attrib['x2']); y2 = float(el.attrib['y2'])
            d.line([P(x1, y1), P(x2, y2)], fill=WHITE, width=line_w)
            add_round_caps(d, [P(x1, y1), P(x2, y2)], WHITE, line_w)
        elif tag == 'rect':
            x = float(el.attrib.get('x', 0)); y = float(el.attrib.get('y', 0))
            w = float(el.attrib['width']); h = float(el.attrib['height'])
            rx = float(el.attrib.get('rx', 0))
            if rx > 0:
                d.rounded_rectangle([P(x, y), P(x + w, y + h)], radius=rx * scale, outline=WHITE, width=line_w)
            else:
                d.rectangle([P(x, y), P(x + w, y + h)], outline=WHITE, width=line_w)
        elif tag in ('polyline', 'polygon'):
            vals = [float(v) for v in el.attrib['points'].replace(',', ' ').split()]
            pts = [P(vals[i], vals[i + 1]) for i in range(0, len(vals) - 1, 2)]
            if tag == 'polygon': pts.append(pts[0])
            if len(pts) >= 2:
                d.line(pts, fill=WHITE, width=line_w, joint='curve')
                add_round_caps(d, pts, WHITE, line_w)
    return img

def render_pin(scale, icon_name=None):
    ss = 4
    k = scale * ss
    w, h = 40 * k, 52 * k
    img = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    def p(x, y): return (x * k, y * k)
    shadow = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    sd.ellipse([p(10.5, 46.8), p(29.5, 50.6)], fill=(20, 22, 18, 70))
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=1.2 * k))
    img.alpha_composite(shadow)
    d = ImageDraw.Draw(img)
    d.ellipse([p(4.5, 4.5), p(35.5, 35.5)], fill=WHITE)
    d.polygon([p(6.0, 26.0), p(34.0, 26.0), p(20.0, 51.2)], fill=WHITE)
    d.ellipse([p(7.6, 7.6), p(32.4, 32.4)], fill=ROSE)
    d.polygon([p(10.0, 27.2), p(30.0, 27.2), p(20.0, 47.7)], fill=ROSE)
    if icon_name is None:
        d.ellipse([p(15.4, 15.4), p(24.6, 24.6)], fill=WHITE)
    else:
        icon_px = int(15 * k)
        icon = render_svg_icon(icon_name, icon_px, 1.5 * k)
        # icon_px is supersampled; paste centered on pin head (20,20)
        ix = int(20 * k - icon_px / 2)
        iy = int(20 * k - icon_px / 2)
        img.alpha_composite(icon, (ix, iy))
    return img.resize((40 * scale, 52 * scale), Image.Resampling.LANCZOS)

COLS = 8
ROWS = math.ceil(len(SPRITE_KEYS) / COLS)
for scale, suffix in ((1, ''), (2, '@2x')):
    sheet = Image.new('RGBA', (COLS * 40 * scale, ROWS * 52 * scale), (0, 0, 0, 0))
    entries = {}
    for i, key in enumerate(SPRITE_KEYS):
        col, row = i % COLS, i // COLS
        icon_name = None if key == 'waypoint-pin' else LUCDE[key.removeprefix('wpt-')]
        pin = render_pin(scale, icon_name)
        sheet.alpha_composite(pin, (col * 40 * scale, row * 52 * scale))
        entries[key] = {'x': col * 40 * scale, 'y': row * 52 * scale, 'width': 40 * scale, 'height': 52 * scale, 'pixelRatio': scale}
    sheet.save(os.path.join(OUT, f'mapapp{suffix}.png'))
    with open(os.path.join(OUT, f'mapapp{suffix}.json'), 'w') as f:
        json.dump(entries, f, separators=(',', ':'))
    print('wrote', suffix or '1x', sheet.size, len(entries))
