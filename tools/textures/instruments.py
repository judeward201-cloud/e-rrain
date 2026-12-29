"""Textures for the weather instruments (16x16, vanilla-like). Run: python tools/textures/instruments.py"""
import os, random
from PIL import Image, ImageDraw

OUT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "earth_terrain", "textures", "block")
os.makedirs(OUT, exist_ok=True)


def noisy(base, spread, seed, name, edge=None):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            d = rnd.randint(-spread, spread)
            c = tuple(max(0, min(255, v + d)) for v in base)
            if edge and (x in (0, 15) or y in (0, 15)):
                c = edge
            img.putpixel((x, y), c + (255,))
    img.save(os.path.join(OUT, name + ".png"))
    return img


noisy((112, 122, 132), 8, 1, "instrument_metal", edge=(78, 86, 96))      # galvanised steel
noisy((54, 58, 64), 6, 2, "instrument_dark")                              # painted iron
noisy((180, 40, 36), 10, 3, "instrument_red", edge=(120, 24, 22))         # siren paint
noisy((168, 110, 62), 8, 4, "instrument_brass", edge=(120, 74, 38))       # brass casing

# Dial face: cream disc, tick marks, red needle, brass rim.
dial = Image.new("RGBA", (16, 16), (120, 74, 38, 255))
d = ImageDraw.Draw(dial)
d.ellipse((1, 1, 14, 14), fill=(232, 224, 200, 255), outline=(150, 98, 52, 255))
for (x, y) in [(7, 2), (8, 2), (2, 7), (2, 8), (13, 7), (13, 8), (4, 4), (11, 4)]:
    dial.putpixel((x, y), (40, 40, 40, 255))
for i in range(5):
    dial.putpixel((7 + (i if i < 4 else 3), 8 - i), (200, 30, 30, 255))  # needle toward upper right
dial.putpixel((7, 8), (30, 30, 30, 255))
dial.save(os.path.join(OUT, "instrument_dial.png"))

# Thermometer: glass tube with red column on a white scale.
th = Image.new("RGBA", (16, 16), (225, 228, 230, 255))
for y in range(16):
    th.putpixel((4, y), (60, 60, 60, 255)) if y % 3 == 0 else None
    for x in range(7, 9):
        th.putpixel((x, y), (200, 30, 30, 255) if y > 4 else (200, 220, 230, 255))
th.save(os.path.join(OUT, "instrument_scale.png"))

# Station screen: dark panel with green readouts.
sc = Image.new("RGBA", (16, 16), (30, 34, 38, 255))
d = ImageDraw.Draw(sc)
d.rectangle((0, 0, 15, 15), outline=(90, 96, 104, 255))
for y, w in [(3, 9), (6, 6), (9, 11), (12, 4)]:
    d.line((3, y, 3 + w, y), fill=(80, 220, 110, 255))
sc.save(os.path.join(OUT, "instrument_screen.png"))
print("wrote textures to", os.path.abspath(OUT))
