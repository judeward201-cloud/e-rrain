"""Biome bank charts (G1.4.8): our climate grid drawn in real units, with Whittaker's real biome zones.
Run: python tools/reference/make_biome_charts.py vault/Reference/Biomes/images"""
import sys, os
from PIL import Image, ImageDraw, ImageFont

out = sys.argv[1]
W, H, L, B = 900, 620, 90, 70          # image, left and bottom margins
TMIN, TMAX, MMAX = -15, 32, 3200       # axes: mean annual C, mm per year
def x(c): return L + (c - TMIN) / (TMAX - TMIN) * (W - L - 20)
def y(mm): return H - B - mm / MMAX * (H - B - 20)
def mm(r): return 2800 * r ** 1.5
def C(t): return t * 50 - 15
font = ImageFont.load_default()
img = Image.new("RGB", (W, H), "white"); d = ImageDraw.Draw(img)

tb = [0, 0.2, 0.38, 0.58, 0.72, 0.94]; rb = [0, 0.18, 0.33, 0.5, 0.7, 1.0]
grid = [["snowy plains", "snowy plains", "snowy taiga", "snowy taiga", "snowy taiga"],
        ["cold steppe", "cold steppe", "taiga", "taiga/bog", "taiga/temp.rf"],
        ["plains", "plains", "forest", "birch forest", "dark f./temp.rf"],
        ["desert", "savanna/medit.", "forest", "forest", "sparse jungle"],
        ["desert", "savanna", "savanna", "sparse jungle", "jungle"]]
cols = {"snow": (235, 240, 250), "steppe": (215, 210, 150), "taiga": (120, 160, 140), "plains": (180, 210, 120),
        "forest": (90, 160, 90), "desert": (240, 215, 130), "savanna": (205, 195, 110), "jungle": (60, 140, 50)}
def col(n):
    for k, v in cols.items():
        if k in n: return v
    return (150, 190, 120) if "birch" in n or "dark" in n else (200, 200, 200)
for i in range(5):
    for j in range(5):
        n = grid[i][j]; x0, x1 = x(C(tb[i])), x(C(tb[i + 1])); y0, y1 = y(mm(rb[j + 1])), y(mm(rb[j]))
        d.rectangle([x0, y0, x1, y1], fill=col(n), outline=(90, 90, 90))
        d.text((x0 + 4, y1 - 14), n, fill="black", font=font)
# Whittaker (1975) zones, approximate outlines, dashed boxes
zones = [("tundra", -15, -5, 0, 700), ("boreal forest", -5, 5, 300, 1500), ("temperate grassland / cold desert", -5, 20, 0, 600),
         ("temperate seasonal forest", 5, 20, 700, 2200), ("temperate rainforest", 5, 15, 1600, 3200),
         ("subtropical desert", 18, 32, 0, 400), ("savanna", 20, 32, 400, 1700), ("tropical rainforest", 22, 32, 1800, 3200)]
for n, c0, c1, m0, m1 in zones:
    x0, x1, y0, y1 = x(c0), x(c1), y(m1), y(m0)
    for k in range(int(x0), int(x1), 8): d.line([k, y0, min(k + 4, x1), y0], fill=(200, 0, 0)); d.line([k, y1, min(k + 4, x1), y1], fill=(200, 0, 0))
    for k in range(int(y0), int(y1), 8): d.line([x0, k, x0, min(k + 4, y1)], fill=(200, 0, 0)); d.line([x1, k, x1, min(k + 4, y1)], fill=(200, 0, 0))
    d.text((x0 + 4, y0 + 3), n, fill=(170, 0, 0), font=font)
d.line([L, H - B, W - 20, H - B], fill="black"); d.line([L, 20, L, H - B], fill="black")
for c in range(-15, 33, 5): d.text((x(c) - 6, H - B + 6), str(c), fill="black", font=font)
for m in range(0, 3201, 400): d.text((L - 40, y(m) - 6), str(m), fill="black", font=font)
d.text((W // 2 - 120, H - 30), "mean annual temperature, C  (C = t*50 - 15)", fill="black", font=font)
d.text((8, 4), "annual rain, mm (rough: 2800 * r^1.5).  Filled: E-rrain climate grid.  Red dashed: Whittaker real biome zones", fill="black", font=font)
os.makedirs(out, exist_ok=True); img.save(os.path.join(out, "whittaker-erraingrid.png"))
print("saved")
