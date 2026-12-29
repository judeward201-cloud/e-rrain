"""Particles the wind carries: a soft dot (snow, dust) and a leaf, grey, coloured when drawn. Run from the repository root: python tools/textures/wind.py"""
import math
import os
from PIL import Image

out = os.path.join("src", "main", "resources", "assets", "earth_terrain", "textures", "particle")
dot = Image.new("RGBA", (16, 16), (255, 255, 255, 0))
for y in range(16):
    for x in range(16):
        r = math.hypot(x - 7.5, y - 7.5) / 8
        dot.putpixel((x, y), (255, 255, 255, int(255 * max(0, 1 - r * r) ** 1.3) if r < 1 else 0))
dot.save(os.path.join(out, "soft_dot.png"))
LEAF = ["........", ".....33.", "...2333.", "..22312.", ".223122.", ".21222..", ".1222...", "1......."]
GREY = {"1": 150, "2": 205, "3": 240}
leaf = Image.new("RGBA", (8, 8))
for y, row in enumerate(LEAF):
    for x, c in enumerate(row):
        if c != ".":
            leaf.putpixel((x, y), (GREY[c],) * 3 + (255,))
leaf.save(os.path.join(out, "blown_leaf.png"))
print("wrote", out)
