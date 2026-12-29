"""Hailstone particle: an 8x8 icy pellet. Run from the repository root: python tools/textures/hail.py"""
import os
from PIL import Image

ROWS = ["........",
        "..1221..",
        ".123321.",
        ".233322.",
        ".233221.",
        ".122211.",
        "..1110..",
        "........"]
COLOUR = {"0": (150, 170, 190, 255), "1": (190, 206, 220, 255), "2": (222, 234, 242, 255), "3": (250, 253, 255, 255), ".": (0, 0, 0, 0)}
img = Image.new("RGBA", (8, 8))
for y, row in enumerate(ROWS):
    for x, c in enumerate(row):
        img.putpixel((x, y), COLOUR[c])
out = os.path.join("src", "main", "resources", "assets", "earth_terrain", "textures", "particle", "hailstone.png")
img.save(out)
print("wrote", out)
