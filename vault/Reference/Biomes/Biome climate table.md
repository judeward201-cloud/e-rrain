---
tags: [reference, biomes]
updated: 2026-12-29
---
# Biome climate table

Every biome `gen.core.BiomeId` can place, where our code puts it, and where it belongs in reality. `t` → C = t × 50 − 15; `r` → mm ≈ 2800 × r^1.5 (rough). Grid bins: t 0.2 / 0.38 / 0.58 / 0.72 (−5 / 4 / 14 / 21 C), r 0.18 / 0.33 / 0.5 / 0.7 (~210 / 530 / 990 / 1,640 mm). Check ranges: `biome-rules.json` → `climate_ranges`; rules: [[How to check biomes]].

## Climate-grid biomes
| Biome | Our rule (Biomes.java) | Real climate | Köppen |
|---|---|---|---|
| snowy plains | t < 0.2, r < 0.33 | MAT < −5 C, < 400 mm (tundra) | ET |
| snowy taiga | t < 0.2, r ≥ 0.33 | −10..−3 C, 300-800 mm | Dfc/Dfd |
| taiga | t 0.2-0.38, r ≥ 0.33 | −5..5 C, 400-1,200 mm | Dfc |
| plains | t 0.2-0.58, r < 0.33 (cold steppe takes t < 0.38) | 0..15 C, 250-600 mm | BSk, Dfa dry |
| forest | t 0.38-0.72, r 0.33-0.7 (also t > 0.58 r 0.33-0.5) | 4..20 C, 500-1,500 mm | Cfb, Dfb, Cfa |
| birch forest | t 0.38-0.58, r 0.5-0.7 | 2..10 C, 600-1,200 mm | Dfb |
| dark forest | t 0.38-0.58, r ≥ 0.7 | 6..14 C, 1,200-2,500 mm | Cfb wet |
| desert | t ≥ 0.58, r < 0.18, height ≤ 250 | > 18 C, < 250 mm | BWh |
| badlands | desert cell above height 250 (smoothed) | dry upland < 400 mm, soft rock | BWh/BWk |
| savanna | t ≥ 0.66, r 0.18-0.33 (scrub below); t ≥ 0.72, r 0.33-0.5 | > 18 C, 400-1,200 mm, dry season | Aw, BSh |
| sparse jungle | t 0.58-0.72 r ≥ 0.7; t ≥ 0.72 r 0.5-0.7 | > 20 C, 1,000-2,000 mm | Am |
| jungle | t ≥ 0.72, r ≥ 0.7 | > 22 C, > 1,800 mm | Af |

## E-rrain biomes (namespace `earth_terrain`)
| Biome | Our rule | Real place and climate |
|---|---|---|
| cold steppe | t 0.2-0.38, r < 0.33 | Mongolia, Patagonia, Great Basin: −5..8 C, 150-450 mm |
| boreal bog | t 0.2-0.38, r ≥ 0.5, slope < 0.04, height < 120 | W Siberia, Hudson Bay lowlands: flat, wet, −5..3 C |
| temperate rainforest | t 0.2-0.58, r ≥ 0.7, ≤ 3,000 blocks from the sea | Pacific NW, S Chile, W Norway, NZ: 4..14 C, > 1,400 mm, coastal |
| mediterranean scrub | t 0.58-0.66, r 0.18-0.33 | California, Mediterranean, Cape, central Chile: 12..19 C, 300-700 mm, dry summer |
| cloud forest | t ≥ 0.58, r ≥ 0.7, height > 250, slope > 0.4 | tropical mountains 1,000-3,500 m, mist most days |
| floodplain forest | t ≥ 0.38, r ≥ 0.33, flat, height < 80, ≤ 96 blocks from water | river flood plains, any tree climate |
| alpine tundra | t < 0.33, height > 300, slope < 0.7 | above the treeline, below snow |
| salt marsh | ≤ 48 blocks from sea, height < 4, flat, t ≥ 0.38 | temperate tidal coasts (Wadden Sea) |
| kelp shelf | sea 8-45 deep, t 0.22-0.55 | cool coasts, water 5-20 C (California, Norway, Chile) |
| coral shelf | sea 2-20 deep, t > 0.75 | tropical shallows, water > ~20 C (between ~30 N and 30 S) |

## Height, wet and water biomes
| Biome | Our rule | Real |
|---|---|---|
| jagged / stony peaks | slope > 1.25 (jagged if t < 0.15) | bare steep rock; jagged above the snow line |
| frozen peaks / snowy slopes | t < 0.15, height > 200 (frozen if slope > 0.7) | above the snow line |
| grove | t 0.15-0.3, height > 200, r > 0.35 | subalpine spruce below the treeline |
| meadow | t 0.3-0.38, height > 300, r > 0.22 | subalpine/alpine grassland around the treeline |
| windswept hills / forest | upland plains/savanna, height > 200 or slope > 0.5 | exposed uplands (Scottish Highlands) |
| swamp / mangrove swamp | height < 40, flat, r > 0.45, near water; mangrove if t ≥ 0.72 | lowland wetland; mangrove only in the frost-free tropics |
| beach / stony shore | ≤ 48 blocks from sea, height < 25 (stony if slope > 0.5) | coast belt |
| river | lakes and rivers with flow ≥ 7 | |
| ocean / deep / frozen / warm | sea; frozen if t < 0.22, warm if t > 0.8, deep below −110 | |

## Where the code and reality differ (for the board)
- Desert starts at 14 C mean (t 0.58), savanna at 18 C (t 0.66, scrub below it); real hot desert and savanna are ~18 C+. Measured in [[Biomes#Where desert starts (G1.4.8.2, 2026-12-28)]]: desert hardly changes at 18 C, badlands shrink. Plausible as game balance, but it puts desert one bin from birch forest.
- Snowy plains take all of t < 0.2 with r < 0.33: real tundra yes; no cold desert biome.
- Plains covers both cold steppe (t < 0.38 is taken by cold steppe) and warm dry grassland up to 14 C; fine.
- Mediterranean scrub only at t 0.58-0.66 and r bin 1: real range is wider (to ~19 C).

Go back: [[Biome reference bank]].
