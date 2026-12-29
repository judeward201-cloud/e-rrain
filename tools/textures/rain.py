"""Particles of rain close by: the ring on water and the streak on a wall. Run from the repository root: python tools/textures/rain.py"""
import math
import os
from PIL import Image

out = os.path.join("src", "main", "resources", "assets", "earth_terrain", "textures", "particle")
ring = Image.new("RGBA", (32, 32))
for y in range(32):
    for x in range(32):
        r = math.hypot(x - 15.5, y - 15.5)
        a = math.exp(-((r - 13.5) / 1.1) ** 2) + 0.35 * math.exp(-((r - 8.5) / 1.0) ** 2)
        if a > 0.03:
            ring.putpixel((x, y), (226, 238, 248, int(255 * min(1, a))))
ring.save(os.path.join(out, "ripple.png"))
streak = Image.new("RGBA", (32, 32))
for y in range(1, 31):
    along = y / 30  # the drop is at the lower end
    for x, part in ((14, 0.25), (15, 1), (16, 0.8), (17, 0.2)):
        a = part * (0.15 + 0.5 * along * along + (0.35 if y > 26 else 0))
        streak.putpixel((x, y), (214, 228, 242, int(255 * min(1, a))))
streak.save(os.path.join(out, "wall_drop.png"))
print("wrote", out)
