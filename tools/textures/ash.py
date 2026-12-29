"""Texture of volcanic ash (earth_terrain:ash): fine warm grey grain with a few dark cinders. Run: python tools/textures/ash.py"""
import os
import random

from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "earth_terrain", "textures", "block")
r = random.Random(18)
im = Image.new("RGB", (16, 16))
for y in range(16):
    for x in range(16):
        g = 92 + r.randint(-9, 9) + (6 if (x * 3 + y * 5) % 11 < 4 else 0)
        if r.random() < 0.06:
            g -= 26
        im.putpixel((x, y), (g + 2, g, g - 1))
im.save(os.path.join(OUT, "ash.png"))
