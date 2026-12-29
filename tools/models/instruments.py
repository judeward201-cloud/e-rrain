"""Block models, blockstates and item models for the weather instruments. Run: python tools/models/instruments.py
Front of each model is the north face; blockstates rotate it by `facing`."""
import json, os

ROOT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "earth_terrain")
FACES = ["north", "south", "east", "west", "up", "down"]


def box(frm, to, tex, front=None):
    faces = {f: {"texture": "#" + tex} for f in FACES}
    if front:
        faces["north"] = {"texture": "#" + front, "uv": [0, 0, 16, 16]}  # whole dial/screen, not the face's slice
    return {"from": frm, "to": to, "faces": faces}


T = {"metal": "earth_terrain:block/instrument_metal", "dark": "earth_terrain:block/instrument_dark",
     "red": "earth_terrain:block/instrument_red", "brass": "earth_terrain:block/instrument_brass",
     "dial": "earth_terrain:block/instrument_dial", "scale": "earth_terrain:block/instrument_scale",
     "screen": "earth_terrain:block/instrument_screen"}

MODELS = {
    "barometer": [  # dial on a short stand
        box([4, 0, 4], [12, 2, 12], "dark"),
        box([7, 2, 7], [9, 6, 9], "metal"),
        box([3, 6, 7], [13, 16, 9], "brass", front="dial"),
    ],
    "anemometer": [  # cup anemometer on a mast
        box([5, 0, 5], [11, 2, 11], "dark"),
        box([7, 2, 7], [9, 12, 9], "metal"),
        box([6, 12, 6], [10, 14, 10], "metal"),
        box([2, 12.5, 7.5], [14, 13.5, 8.5], "metal"),
        box([7.5, 12.5, 2], [8.5, 13.5, 14], "metal"),
        box([1, 11.5, 6], [3, 14.5, 8], "red"),
        box([13, 11.5, 8], [15, 14.5, 10], "red"),
        box([8, 11.5, 1], [10, 14.5, 3], "red"),
        box([6, 11.5, 13], [8, 14.5, 15], "red"),
    ],
    "thermometer": [  # scale board with a glass tube
        box([5, 0, 5], [11, 2, 11], "dark"),
        box([5, 2, 7], [11, 16, 9], "metal", front="scale"),
        box([7, 3, 6], [9, 5, 7], "red"),
        box([7.5, 5, 6.5], [8.5, 14, 7], "red"),
    ],
    "rain_gauge": [  # cylinder with a funnel rim
        box([5, 0, 5], [11, 8, 11], "metal"),
        box([4, 8, 4], [12, 10, 12], "brass"),
        box([6, 9.5, 6], [10, 10, 10], "dark"),
    ],
    "weather_station": [  # cabinet with a screen, mast and vane
        box([0, 0, 0], [16, 9, 16], "metal", front="screen"),
        box([1, 9, 1], [15, 10, 15], "dark"),
        box([7, 10, 7], [9, 16, 9], "metal"),
        box([3, 14, 7.5], [13, 15, 8.5], "red"),
        box([3, 13, 7], [5, 16, 9], "red"),
    ],
    "storm_siren": [  # horn on a post
        box([4, 0, 4], [12, 2, 12], "dark"),
        box([7, 2, 7], [9, 7, 9], "metal"),
        box([4, 7, 5], [12, 13, 12], "red"),
        box([3, 6, 3], [13, 14, 5], "dark"),
    ],
}

for name, elements in MODELS.items():
    used = sorted({f["texture"][1:] for e in elements for f in e["faces"].values()})
    textures = {k: T[k] for k in used}
    textures["particle"] = T["metal"]
    model = {"parent": "minecraft:block/block", "textures": textures, "elements": elements}
    for sub in ("models/block", "models/item", "blockstates"):
        os.makedirs(os.path.join(ROOT, sub), exist_ok=True)
    json.dump(model, open(os.path.join(ROOT, "models/block", name + ".json"), "w"), indent=2)
    json.dump({"parent": "earth_terrain:block/" + name}, open(os.path.join(ROOT, "models/item", name + ".json"), "w"), indent=2)
    variants = {f"facing={f}": {"model": "earth_terrain:block/" + name, **({"y": y} if y else {})}
                for f, y in [("north", 0), ("east", 90), ("south", 180), ("west", 270)]}
    json.dump({"variants": variants}, open(os.path.join(ROOT, "blockstates", name + ".json"), "w"), indent=2)
print("wrote", len(MODELS), "models")
