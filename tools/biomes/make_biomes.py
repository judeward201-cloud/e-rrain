"""Generates E-rrain's custom biomes from their vanilla parents.

Each custom biome copies its parent's features, carvers and spawns exactly (so feature order can never clash), then
changes temperature, downfall and colours. It joins every biome tag its parent is in (vanilla and NeoForge "c:"),
minus the ones listed in `drop_tags`, plus `add_tags`. Surface blocks are E-rrain's own (gen/chunk/Surface.java).

Run from the repo root:  python tools/biomes/make_biomes.py
"""
import json
import os
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
VANILLA = os.path.join(ROOT, "build/moddev/artifacts/neoforge-21.1.268-client-extra-aka-minecraft-resources.jar")
NEOFORGE = os.path.join(ROOT, "build/moddev/artifacts/neoforge-21.1.268.jar")
OUT = os.path.join(ROOT, "src/main/resources")


def rgb(h):
    return int(h.lstrip("#"), 16)


BIOMES = {
    "alpine_tundra": dict(parent="meadow", name="Alpine Tundra", temperature=0.1, downfall=0.4,
                          grass="#93A86A", foliage="#7F9B5A", drop_tags=["has_structure/village_plains"]),
    "temperate_rainforest": dict(parent="old_growth_spruce_taiga", name="Temperate Rainforest", temperature=0.4,
                                 downfall=0.95, grass="#5E9A3A", foliage="#3F8A2C"),
    "cold_steppe": dict(parent="plains", name="Cold Steppe", temperature=0.3, downfall=0.15,
                        grass="#A8A86A", foliage="#9A9C5C"),
    "floodplain_forest": dict(parent="forest", name="Floodplain Forest", temperature=0.7, downfall=0.85,
                              grass="#6FA048", foliage="#5A9A3A"),
    "mediterranean_scrub": dict(parent="savanna", name="Mediterranean Scrub", temperature=1.0, downfall=0.15,
                                grass="#A9B56A", foliage="#8FA04E"),
    "boreal_bog": dict(parent="taiga", name="Boreal Bog", temperature=0.1, downfall=0.9, grass="#7A8A4A",
                       foliage="#6A7E40", water="#4A5A3A", water_fog="#2A3420", add_tags=["c:is_swamp", "c:is_wet"]),
    "salt_marsh": dict(parent="swamp", name="Salt Marsh", temperature=0.7, downfall=0.8, grass="#7C9A5A",
                       foliage="#6A8A48", water="#3D6E6A", water_fog="#1E3A38",
                       drop_tags=["has_structure/swamp_hut"], add_tags=["minecraft:is_beach"]),
    "kelp_shelf": dict(parent="cold_ocean", name="Kelp Forest Shelf", temperature=0.4, downfall=0.5),
    "coral_shelf": dict(parent="warm_ocean", name="Coral Shelf", temperature=0.9, downfall=0.6),
    "cloud_forest": dict(parent="jungle", name="Cloud Forest", temperature=0.75, downfall=0.95, grass="#4E9A40",
                         foliage="#3A8A30", fog="#D0DCE0"),
}


def biome_tags(jar, namespace):
    """{tag path: [values]} for every worldgen/biome tag in the jar under the namespace."""
    out = {}
    prefix = f"data/{namespace}/tags/worldgen/biome/"
    with zipfile.ZipFile(jar) as z:
        for n in z.namelist():
            if n.startswith(prefix) and n.endswith(".json"):
                out[n[len(prefix):-5]] = json.loads(z.read(n))["values"]
    return out


def main():
    with zipfile.ZipFile(VANILLA) as z:
        parents = {k: json.loads(z.read(f"data/minecraft/worldgen/biome/{v['parent']}.json")) for k, v in BIOMES.items()}
    tag_sources = {"minecraft": biome_tags(VANILLA, "minecraft"), "c": biome_tags(NEOFORGE, "c")}
    new_tags = {}  # (namespace, path) -> [ids]
    lang = {}
    for key, spec in BIOMES.items():
        b = json.loads(json.dumps(parents[key]))
        b["temperature"] = spec["temperature"]
        b["downfall"] = spec["downfall"]
        fx = b["effects"]
        if "grass" in spec: fx["grass_color"] = rgb(spec["grass"])
        if "foliage" in spec: fx["foliage_color"] = rgb(spec["foliage"])
        if "water" in spec: fx["water_color"] = rgb(spec["water"])
        if "water_fog" in spec: fx["water_fog_color"] = rgb(spec["water_fog"])
        if "fog" in spec: fx["fog_color"] = rgb(spec["fog"])
        # Vanilla jungle lists ocelots under "monster"; NeoForge warns about that for mod biomes. Move them to "creature".
        sp = b["spawners"]
        moved = [e for e in sp.get("monster", []) if e["type"] == "minecraft:ocelot"]
        if moved:
            sp["monster"] = [e for e in sp["monster"] if e["type"] != "minecraft:ocelot"]
            sp.setdefault("creature", []).extend(moved)
        fx.pop("grass_color_modifier", None) if key != "boreal_bog" else fx.__setitem__("grass_color_modifier", "swamp")
        path = os.path.join(OUT, "data/earth_terrain/worldgen/biome", key + ".json")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w") as f:
            json.dump(b, f, indent=2)
        bid = "earth_terrain:" + key
        parent_id = "minecraft:" + spec["parent"]
        drop = set(spec.get("drop_tags", []))
        for ns, tags in tag_sources.items():
            for tag, values in tags.items():
                if parent_id in values and tag not in drop and f"{ns}:{tag}" not in drop:
                    new_tags.setdefault((ns, tag), []).append(bid)
        for t in spec.get("add_tags", []):
            ns, tag = t.split(":")
            if bid not in new_tags.setdefault((ns, tag), []):
                new_tags[(ns, tag)].append(bid)
        lang["biome.earth_terrain." + key] = spec["name"]
    for (ns, tag), ids in sorted(new_tags.items()):
        path = os.path.join(OUT, f"data/{ns}/tags/worldgen/biome/{tag}.json")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w") as f:
            json.dump({"replace": False, "values": sorted(set(ids))}, f, indent=2)
    lang_path = os.path.join(OUT, "assets/earth_terrain/lang/en_us.json")
    with open(lang_path) as f:
        existing = json.load(f)
    existing.update(lang)
    with open(lang_path, "w") as f:
        json.dump(existing, f, indent=2)
    print(f"{len(BIOMES)} biomes, {len(new_tags)} tag files")


if __name__ == "__main__":
    main()
