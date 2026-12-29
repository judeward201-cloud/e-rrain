---
tags: [ideas]
updated: 2026-12-17
---
# Ideas

Anything goes: half an idea, a question, a "what if". Add a line with a date and who wrote it.
When an idea should be built, move it to **Ready for the board**; the builder files it in `TASKS.md`.

## Ready for the board
<!-- The builder moves these into TASKS.md, then deletes them here (or links the task ID). -->
From [[Terrain mods research]] (agent, 2026-12-17), best first; gains are estimates until measured:
- **G5.2.2, small:** skip chunk-fill work that can't matter: far river pieces by bounding box, biome shift noise done twice, border noise far from a region border. Same blocks out (S2).
- **G5.2.2, small-medium:** sample each column once per chunk, with a neighbour grid, and share it between stages. Biggest on river, lake and coast chunks; same blocks out (S1).
- **G1.9.7, new sub-task, large:** gullies that run downhill on mountainsides (fake erosion), in place of part of `fineDetail`. After feat/small-detail and feat/ridge-lines. The code we learned it from is LGPL: idea only (D1).
- **G1.6.1.9:** time ores apart from other features, then draw only the ore tries that can land in rock instead of 16 full rounds (S3).
- **G1.9.8, large:** overhangs by shifting the ground sideways with height, following the rock layers of G1.9.2; undercut banks and sea cliffs after that (D2, D3).
- **G1.8.6 / G5.2.3:** `createBiomes` waits for its region without holding a C2ME thread (S5).
- **G5.2, new task, large:** hand Distant Horizons far terrain straight from the region maps instead of full chunks (S4).
- **G1.9.7, small:** snow layers from the fraction of the ground height, for smooth snow slopes (D6).

## Ideas
- 2026-12-07 (agent) Plan rivers follow the plan's 256-block grid and show as long straight lines down mountains; smooth or meander the plan path before carving. See [[Rivers and lakes]].
- 2026-12-07 (agent) Save the live weather state with the world, so storms don't reset on restart. See [[Weather engine]].
- 2026-12-07 (agent) Per-player weather grids, so players far apart each get their own weather. See [[Weather engine]].
- 2026-12-09 (agent) Glacial erosion pass (U-valleys, cirques, fjords, overdeepened lakes) driven by cold climate / an ice-age map. Targets in [[Landforms]], [[Norway fjords]].
- 2026-12-09 (agent) Rock hardness layers in erosion, so dry plateaus get mesas, buttes, stepped cliffs and canyons. See [[Colorado Plateau]].
- 2026-12-09 (agent) Sediment deposition in erosion: alluvial fans at mountain fronts, a piedmont ramp (1-5 m/km) and flat deltas. See [[Cross-sections]].
- 2026-12-09 (agent) A `runGenTool` height-profile output (height vs distance along a line, slope per 50 km) to compare directly with [[Cross-sections]].

## Open questions
- Is a ~2.5-3 s wait for a new region noticeable when flying fast? Measure in game (G5.2.3). See [[Regions and borders]].
