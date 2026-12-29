"""Builds the height maps and cross-sections in vault/Reference/images/ from open DEM tiles.

Data: AWS Terrain Tiles (Mapzen "terrarium" encoding), s3://elevation-tiles-prod, open data.
Sources inside: SRTM (NASA/USGS, public domain), GMTED2010 (USGS), ETOPO1 (NOAA), and national DEMs.
Attribution: see https://github.com/tilezen/joerd/blob/master/docs/attribution.md

Usage: python tools/reference/make_reference_maps.py <tile cache dir> <out dir>
Prints a markdown block with the measured numbers (paste into the notes).
"""
import io, json, math, os, sys, urllib.request
import numpy as np
from PIL import Image, ImageDraw, ImageFont

URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
CACHE, OUT = sys.argv[1], sys.argv[2]
os.makedirs(CACHE, exist_ok=True); os.makedirs(OUT, exist_ok=True)

def tile(z, x, y):
    p = os.path.join(CACHE, f"{z}_{x}_{y}.png")
    if not os.path.exists(p):
        with urllib.request.urlopen(URL.format(z=z, x=x, y=y), timeout=60) as r:
            open(p, "wb").write(r.read())
    a = np.asarray(Image.open(p).convert("RGB")).astype(np.float64)
    return a[..., 0] * 256 + a[..., 1] + a[..., 2] / 256 - 32768

def lonlat_to_px(lon, lat, z):
    n = 256 * 2 ** z
    x = (lon + 180) / 360 * n
    y = (1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n
    return x, y

def mosaic(lon0, lat0, lon1, lat1, z):
    x0, y0 = lonlat_to_px(lon0, lat1, z); x1, y1 = lonlat_to_px(lon1, lat0, z)
    tx0, ty0, tx1, ty1 = int(x0 // 256), int(y0 // 256), int(x1 // 256), int(y1 // 256)
    rows = [np.hstack([tile(z, tx, ty) for tx in range(tx0, tx1 + 1)]) for ty in range(ty0, ty1 + 1)]
    m = np.vstack(rows)
    return m[int(y0) - ty0 * 256:int(y1) - ty0 * 256, int(x0) - tx0 * 256:int(x1) - tx0 * 256]

# colour ramp: (elevation m, rgb)
RAMP = [(-6000, (8, 30, 80)), (-200, (40, 90, 160)), (-1, (120, 170, 220)), (0, (40, 110, 50)),
        (200, (110, 160, 70)), (600, (200, 200, 110)), (1200, (190, 140, 70)), (2500, (140, 90, 60)),
        (4000, (180, 170, 170)), (6000, (255, 255, 255))]

def colour(h):
    e = np.array([r[0] for r in RAMP], float); c = np.array([r[1] for r in RAMP], float)
    return np.stack([np.interp(h, e, c[:, i]) for i in range(3)], -1)

def hillshade(h, px_m):
    gy, gx = np.gradient(h, px_m)
    slope = np.arctan(np.hypot(gx, gy)); asp = np.arctan2(-gx, gy)
    az, alt = math.radians(315), math.radians(45)
    s = np.sin(alt) * np.cos(slope) + np.cos(alt) * np.sin(slope) * np.cos(az - asp)
    return np.clip(s, 0, 1)

try:
    FONT = ImageFont.truetype("arial.ttf", 14); FONT_S = ImageFont.truetype("arial.ttf", 12)
except OSError:
    FONT = FONT_S = ImageFont.load_default()

def heat_map(name, title, lon0, lat0, lon1, lat1, z):
    h = mosaic(lon0, lat0, lon1, lat1, z)
    lat_c = (lat0 + lat1) / 2
    px_m = 40075016 * math.cos(math.radians(lat_c)) / (256 * 2 ** z)
    rgb = colour(h) * (0.45 + 0.55 * hillshade(h, px_m))[..., None]
    img = Image.fromarray(rgb.clip(0, 255).astype(np.uint8))
    scale = min(1.0, 900 / max(img.size)); img = img.resize((int(img.width * scale), int(img.height * scale)), Image.LANCZOS)
    px_m /= scale
    W, H = img.width, img.height + 60
    canvas = Image.new("RGB", (W, H), (255, 255, 255)); canvas.paste(img, (0, 0))
    d = ImageDraw.Draw(canvas)
    d.text((6, img.height + 4), title, fill=(0, 0, 0), font=FONT)
    # scale bar
    km = [10, 20, 50, 100, 200, 500][np.searchsorted([10, 20, 50, 100, 200, 500], W * px_m / 1000 / 5)]
    bl = km * 1000 / px_m
    d.rectangle([6, img.height + 26, 6 + bl, img.height + 32], fill=(0, 0, 0))
    d.text((12 + bl, img.height + 22), f"{km} km = {km*1000:,} blocks", fill=(0, 0, 0), font=FONT_S)
    # legend ramp
    lx = W - 260
    for i in range(200):
        e = -500 + i / 199 * 6500
        d.line([lx + i, img.height + 24, lx + i, img.height + 36], fill=tuple(int(v) for v in colour(np.array(e))))
    d.text((lx, img.height + 40), "-500", fill=0, font=FONT_S); d.text((lx + 175, img.height + 40), "6000 m", fill=0, font=FONT_S)
    canvas.save(os.path.join(OUT, f"map-{name}.jpg"), quality=82, optimize=True)
    land = h[h > 0]
    return dict(name=name, km_w=round(h.shape[1] * px_m * scale / 1000), km_h=round(h.shape[0] * px_m * scale / 1000),
                min=int(h.min()), max=int(h.max()), p50_land=int(np.percentile(land, 50)) if land.size else 0,
                p95_land=int(np.percentile(land, 95)) if land.size else 0)

def section(name, title, a, b, z=9, n=900, labels=()):
    (lat0, lon0), (lat1, lon1) = a, b
    lats = np.linspace(lat0, lat1, n); lons = np.linspace(lon0, lon1, n)
    cache = {}; hs = []
    for la, lo in zip(lats, lons):
        x, y = lonlat_to_px(lo, la, z); k = (int(x // 256), int(y // 256))
        if k not in cache: cache[k] = tile(z, *k)
        hs.append(cache[k][int(y) % 256, int(x) % 256])
    h = np.array(hs)
    # distance along (equirectangular is fine at this scale)
    dy = (lats - lat0) * 111.2; dx = (lons - lon0) * 111.2 * np.cos(np.radians((lat0 + lat1) / 2))
    dist = np.hypot(dx, dy)
    hs_ = np.convolve(np.pad(h, 7, mode="edge"), np.ones(15) / 15, mode="valid")  # ~15-sample smoothing
    # chart
    W, H, L, R, T, B = 1000, 420, 70, 20, 40, 50
    img = Image.new("RGB", (W, H), "white"); d = ImageDraw.Draw(img)
    top = max(1000, math.ceil(h.max() / 1000) * 1000); bot = min(0, math.floor(h.min() / 500) * 500)
    X = lambda km: L + km / dist[-1] * (W - L - R); Y = lambda m: T + (top - m) / (top - bot) * (H - T - B)
    for m in range(int(bot), int(top) + 1, 1000 if top > 3000 else 500):
        d.line([L, Y(m), W - R, Y(m)], fill=(225, 225, 225)); d.text((6, Y(m) - 7), f"{m} m", fill=0, font=FONT_S)
    step = [50, 100, 200, 250][np.searchsorted([500, 1000, 2000], dist[-1])]
    for k in range(0, int(dist[-1]) + 1, step):
        d.line([X(k), H - B, X(k), H - B + 4], fill=0); d.text((X(k) - 10, H - B + 6), f"{k} km", fill=0, font=FONT_S)
    poly = [(X(dist[0]), Y(bot))] + [(X(a_), Y(max(b_, bot))) for a_, b_ in zip(dist, h)] + [(X(dist[-1]), Y(bot))]
    d.polygon(poly, fill=(200, 180, 140))
    d.line([(X(a_), Y(b_)) for a_, b_ in zip(dist, hs_)], fill=(120, 60, 20), width=2)
    d.line([L, Y(0), W - R, Y(0)], fill=(40, 90, 160))
    for km, txt in labels:
        d.line([X(km), T, X(km), H - B], fill=(150, 150, 255)); d.text((X(km) + 3, T + 2), txt, fill=(30, 30, 150), font=FONT_S)
    d.text((L, 10), title + f"   (vertical exaggeration ~{(dist[-1]*1000)/(top-bot)*(H-T-B)/(W-L-R):.0f}x)", fill=0, font=FONT)
    img.save(os.path.join(OUT, f"section-{name}.png"), optimize=True)
    # slope table: per 50 km window, gain of the smoothed line
    rows = []
    for k in range(0, int(dist[-1]), 50):
        i0 = np.searchsorted(dist, k); i1 = min(np.searchsorted(dist, k + 50), n - 1)
        seg = h[i0:i1 + 1]
        rows.append((k, int(hs_[i0]), int(hs_[i1]), round((hs_[i1] - hs_[i0]) / 50, 1), int(seg.max() - seg.min())))
    return dict(name=name, km=round(dist[-1]), max=int(h.max()), rows=rows)

MAPS = [
    ("himalaya", "Himalaya and Tibetan Plateau (76-96E, 25-37N)", 76, 25, 96, 37, 6),
    ("alps", "Alps (5-16E, 43.5-48.5N)", 5, 43.5, 16, 48.5, 7),
    ("andes", "Central Andes and Altiplano (76-60W, 30-15S)", -76, -30, -60, -15, 6),
    ("rockies-plains", "Rockies and Great Plains (115-95W, 35-45N)", -115, 35, -95, 45, 6),
    ("appalachians", "Appalachians (85-74W, 34-42N)", -85, 34, -74, 42, 7),
    ("scotland", "Scottish Highlands (7.5-1.5W, 55.5-58.7N)", -7.5, 55.5, -1.5, 58.7, 8),
    ("iceland", "Iceland (24.5-13W, 63.2-66.6N)", -24.5, 63.2, -13, 66.6, 7),
    ("norway", "Western Norway fjords (4.5-9E, 60-62.5N)", 4.5, 60, 9, 62.5, 8),
    ("east-african-rift", "East African Rift, Kenya-Tanzania (33-40E, 6S-2N)", 33, -6, 40, 2, 7),
    ("colorado-plateau", "Colorado Plateau and Grand Canyon (114-107W, 35-39N)", -114, 35, -107, 39, 7),
    ("netherlands", "Netherlands and Rhine-Meuse delta (3-7.5E, 50.7-53.6N)", 3, 50.7, 7.5, 53.6, 8),
    ("ganges-delta", "Ganges-Brahmaputra delta (87-92.5E, 21-25.5N)", 87, 21, 92.5, 25.5, 7),
    ("japan-arc", "Japan island arc (129-142E, 31-41N)", 129, 31, 142, 41, 6),
]
SECTIONS = [
    ("india-tibet", "Ganges plain -> Himalaya -> Tibet (26.0N 80.0E to 33.0N 86.5E)", (26.0, 80.0), (33.0, 86.5), ()),
    ("andes", "Pacific -> Andes -> Chaco, along 23.6S (70.8W to 62W)", (-23.6, -70.8), (-23.6, -62.0), ()),
    ("plains-rockies-utah", "Kansas -> Denver -> Rockies -> Utah, along 39.7N (100W to 111W)", (39.7, -100.0), (39.7, -111.0), ()),
    ("france-alps-italy", "Lyon -> Alps (Mont Blanc area) -> Po plain (45.8N 4.8E to 45.3N 9.5E)", (45.8, 4.8), (45.3, 9.5), ()),
    ("scotland", "Scotland west to east, along 56.8N (6.2W to 2.0W)", (56.8, -6.2), (56.8, -2.0), ()),
    ("norway", "Sognefjord -> Jotunheimen -> Sweden, along 61.3N (4.8E to 13E)", (61.3, 4.8), (61.3, 13.0), ()),
    ("east-african-rift", "Lake Victoria -> Rift -> Kilimanjaro side, along 2.5S (33E to 38.5E)", (-2.5, 33.0), (-2.5, 38.5), ()),
]

if __name__ == "__main__":
    res = {"maps": [heat_map(*m) for m in MAPS], "sections": [section(*s[:4], labels=s[4]) for s in SECTIONS]}
    json.dump(res, open(os.path.join(OUT, "..", "measurements.json"), "w"), indent=1)
    for m in res["maps"]:
        print(f"{m['name']}: {m['km_w']}x{m['km_h']} km, min {m['min']} max {m['max']} m, land median {m['p50_land']} p95 {m['p95_land']}")
    for s in res["sections"]:
        print(f"\n## {s['name']} ({s['km']} km, max {s['max']} m)")
        print("| km | start m | end m | m per km | relief in window m |\n|---|---|---|---|---|")
        for r in s["rows"]: print("| %d-%d | %d | %d | %s | %d |" % (r[0], r[0] + 50, r[1], r[2], r[3], r[4]))
