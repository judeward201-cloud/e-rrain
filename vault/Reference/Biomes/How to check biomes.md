---
tags: [reference, biomes, checklist]
updated: 2026-12-12
---
# How to check biomes

Rules a checker or `gradlew runBiomeAudit` can test generated biomes against. All numbers are also in `biome-rules.json` (same folder) so a tool can load them. Background for every rule: [[Biome borders]], [[How biomes form]], [[Biome climate table]].

**Units.** `t` = `RegionMaps.temp` 0..1, shown as C = t × 50 − 15. `r` = calibrated rain 0..1; rough annual mm ≈ 2800 × r^1.5 (matched by quantile to real land rain, not a physical unit). 1 block = 1 m, 1 cell = 32 blocks. "Touch" means sharing a side or a corner of a cell (or of a 16-block audit sample).

## 1. Never touching (error)
These pairs never meet on Earth without a band of something else in between, so in game they must never touch:

| Pair | Why not in reality |
|---|---|
| desert / badlands / savanna / mediterranean scrub **beside** spruce taiga, snowy taiga, grove, boreal bog, cold steppe, any snowy biome | 15-30 C of mean temperature apart. Only meet across a mountain side, with 1,500-2,500 m of height and 10-30 km of woodland, oak/pine forest and spruce between ([[Biome borders#Sky islands]]) |
| jungle / sparse jungle / mangrove / cloud forest **beside** taiga or anything snowy | same: tropical lowland and boreal are 20+ C apart; Andes and Kilimanjaro go through 3-5 belts |
| desert **beside** jungle, dark forest, temperate rainforest, swamp, mangrove | 1,500+ mm of rain apart: the change needs savanna or steppe and scrub (50-100 km even in a rain shadow) |
| badlands **beside** jungle, temperate rainforest, swamp, dark forest | same, badlands are a dry-land form |
| jungle **beside** plains, birch forest, meadow | temperature: these are cool-temperate; tropical grassland is savanna |
| temperate rainforest **beside** savanna | temperature and rain both two classes apart |
| mangrove swamp **beside** salt marsh | they replace each other with latitude (~30°) and almost never meet |

Exceptions: rivers, lakes and oceans may touch anything (the Nile through the Sahara). Stony peaks may touch any land biome. Floodplain forest may touch desert or savanna along a river (gallery forest).

## 2. Distance between far-apart biomes (warn; error below half)
Even with a middle biome in between, some pairs need room. Shortest distance in blocks:

| Pair | Game minimum | Narrowest on Earth |
|---|---|---|
| desert - taiga | 1,024 | ~15 km (Arizona sky islands) |
| badlands - taiga | 768 | ~10 km (Colorado Plateau rims) |
| desert - snowy biome | 1,536 | ~25 km (Death Valley to Telescope Peak) |
| jungle - snowy biome | 2,048 | ~50 km (east Andes, Ecuador) |
| jungle - desert | 1,024 | ~50 km (across the Andes crest) |
| savanna - taiga | 768 | ~20 km |

Game minimums are far below real ones on purpose: players see a ~1-2 km radius, and the world is not a 1:1 Earth. Below the minimum it reads as "badlands next to spruce", the user's report.

## 3. Climate ranges (warn outside allowed + 0.05; error outside hard)
Each land biome has a `t` and `r` range in `biome-rules.json` → `climate_ranges` (summary in [[Biome climate table]]). Hard limits that are errors:
- Snowy plains / snowy taiga with t > 0.30; any snowy biome with t > 0.45 below y140 (already in BiomeAudit as `warmSnow`).
- Desert, badlands, savanna with t < 0.30 (`coldHot`); jungle with t < 0.55; sparse jungle t < 0.45.
- Desert or badlands with r > 0.33 (that is ~530 mm: real deserts get under 250).
- Taiga, cold steppe, boreal bog with t > 0.50 (≈ 10 C mean: too warm for boreal).
- Badlands below height 150; peaks/slopes/grove/meadow/alpine tundra below their `min_height`.
- Temperate rainforest more than 3,000 blocks from the sea; floodplain forest more than 96 blocks from water; swamp and mangrove above height 40; salt marsh above height 4.

## 4. Patch size (connected cells of one biome)
| Kind | Warn below | Error below |
|---|---|---|
| Zonal biomes (deserts, forests, taiga, grassland, savanna, jungle, scrub, rainforest) | 0.25 km² (~244 cells, ~500×500 blocks) | 0.05 km² (49 cells, ~220×220) |
| Belt and wet-spot biomes (floodplain forest, swamp, mangrove, bog, salt marsh, meadow, grove, alpine tundra, cloud forest, windswept, snowy slopes) | 0.02 km² (20 cells) | 0.008 km² (8 cells, today's `mergeTinyPatches` limit) |
| Rivers, shores, oceans, peaks | not checked | |

Why: a real biome is a region tens to thousands of km across ([[Biome regions]]); something under ~0.5 km wide is a stand or a clearing inside a biome, not a biome of its own. A desert or badlands patch the size of a field inside forest has no real counterpart, unless it is a dune field or eroded slope inside an already dry region.

Also check **islands**: a patch of a zonal biome fully surrounded by a biome two or more climate classes away is an error at any size (a desert spot in taiga).

## 5. Transitions
- Between climate classes two steps apart in the lowlands, at least **256 blocks** of the middle class (real forest-steppe and steppe-desert belts are 100-500 km).
- Boreal to tundra: at least 128 blocks of sparse/snowy taiga.
- Rainforest to savanna: at least 128 blocks of sparse jungle or a mosaic.
- Mountain treeline: grove/taiga → meadow/alpine tundra → snowy slopes in that order going up; each belt at least 32 blocks wide on slopes under 45°. Real treeline ecotone: 100-300 m of height.
- Coast belt (beach, salt marsh, stony shore) at most 48 blocks wide; river floodplain forest at most 96 blocks from water.

## 6. Shares of land (warn outside, per seed over ≥ 20×20 km)
Desert 2-12%, all jungle 3-15%, all snowy 5-25%, all taiga 8-25%, temperate forest 15-40%, grassland + steppe + savanna 15-35%. Real ice-free land for comparison: desert ~19%, tropical forest ~14%, boreal ~11%, temperate forest ~8%, grassland and savanna ~25%, tundra ~8%. Our world is cooler and wetter on purpose (more forest, less desert).

## 7. Lines with height
- Treeline (last trees): ~3,500-4,000 m at the equator, ~2,000 m at 45° (Alps), ~1,000 m at 60° (Norway), sea level near 70°. Cause: growing season mean ≈ 6.4 C.
- Snow line: ~4,700-5,100 m at the equator, highest (~6,000 m) in the dry subtropics, ~2,800-3,000 m in the Alps, ~1,500 m at 60°, ~600 m at 70°.
- Temperature falls ~6.5 C per km of height (0.13 t per km). In game the climate already includes height, so the check is: going uphill the order must be lowland → forest → spruce/grove → meadow/alpine tundra → snowy slopes → peaks, never skipping back.

## How to run a check
1. `gradlew runBiomeAudit --args="42 12345 8675309 777"` (see [[Biomes#Audit 2026-12-12 (G1.4.7)]]) for climate-range and neighbour counts, and for sections 2, 4, 5 and 6 from `biome-rules.json` ([[Biomes#Audit against the biome rules (G1.4.8.1, 2026-12-20)]]).
2. To look closer at a reported point, use `-PauditMain=com.earthterrain.gen.chunk.BiomePeek --args="<seed> <x> <z>"`.
3. In game (a test slot): fly over each reported point, screenshot from 120 m up, compare against [[Biome regions]].
4. Report each break with seed, x, z, the two biomes and the rule number from this page.

Go back: [[Biome reference bank]].
