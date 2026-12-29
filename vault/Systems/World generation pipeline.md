---
status: done
tasks: [G1.2, G1.3, G1.4]
code: [gen.core.RegionPipeline, Terrain, ClimateModel, Erosion, Drainage, Hydrology, Biomes, WorldNoise]
spec: ["Generation pipeline", "Erosion loop, rivers, lakes and floodplains"]
updated: 2026-12-29
---
# World generation pipeline

## What it does
Turns the seed into finished 2D maps of one region: height, climate, water and biomes. Everything the world looks
like comes from these maps; blocks are only placed later, in [[Chunk filling]].

## How it works
`RegionPipeline` runs the stages in order on a grid of 32-block cells (inner area plus an overlap margin, see
[[Regions and borders]]):
1. **Base terrain** (`Terrain`): continents, mountains, ridges and detail noise from `WorldNoise` (one seeded noise
   per purpose). Mountain height uses a fixed normaliser (`MOUNTAIN_NORM`, 0.57 since G1.9.1) so regions agree.
   **Mountain ranges (G1.9.1, `RangeField`):** belts along the borders where two plates collide, see
   [[Tectonic plates]]. Each point gets `core` (the high range, a few km wide), `foothill` (a wider band, rising as
   foothill^1.6 to about 30% of peak height) and `strike` (range direction). A "presence" noise opens gaps along belts.
   Peak crests are ridged noise turned to the strike and stretched along it (`RANGE_STRETCH`); the turn is done per
   0.35-unit cell about the cell centre and the 4 cells blended (`Terrain.alignedRidges`), because one rotation with a
   varying angle shreds the noise far from the origin.
   **Ranges at the sea (G1.9.37, `Terrain.shoreRise`)** get their foothills first: foothills and peaks are held back by the
   distance to the sea, peaks for longer. Numbers and exceptions: [[Tectonic plates]].
2. **Oceans**: sea floor shaping, see [[Oceans]].
3. **Plan rivers carved** into the height before erosion, from the [[Continental plan]].
4. **Climate** (`ClimateModel`), see [[Climate]].
5. **Erosion loop** (`Erosion`, `Drainage`): rockfall, Priority-Flood drainage, flow, river incision, glacial
   carving, diffusion.
6. **Hydrology** (`Hydrology`, `RiverNetwork`): lakes, sources, region rivers, HAND, see [[Rivers and lakes]].
7. **Biomes** (`Biomes`), see [[Biomes]].

Pure Java and deterministic. About 0.8 s of CPU per region (G5.2.6, mean of 7, plan tiles not counted; 1.9 s before): terrain 0.24 (0.52), plan rivers 0.10 (0.11),
erosion 0.36 (0.98), climate 0.04 (0.16), hydrology 0.02, biomes 0.06. Spec target 5 s.

   - **Glacial carving** (`Erosion.glacial`, G1.3.4, 2026-12-13): ice gathers on cold cells (t < 0.32) and flows down the drainage tree, melting on warm cells. Where ice flux >= 4 cells' worth a glacier runs: the bed is cut along it (more with more ice), may dip up to 6 x glacier x min(1.5, q/3) below its outlet (over-deepening -> long trough lakes), and land on both sides is pulled each pass towards a parabola bed `floor + depth*(d/half)^2` around the nearest glacier cell (two-pass chamfer), faded out by 2 half-widths: a U-trough. Glacier heads get a 1.6x wider, 1.4x deeper bowl (cirque); ridges where two troughs' parabolas meet stay uncut (aretes).
   **Rolling hills (G1.9.3, `Terrain.hills`):** rounded relief of 20-120 blocks (wavelength ~1.6 km, noise
   `hills`) where hill country lies: patches from the `hillMask` noise, and the outer foothill band of every range
   (`foothill * (1 - core)`). Only raises the ground and fades out toward the coast (continent value 0.03..0.3),
   so no land goes below sea level. Constants `HILL_MIN/MAX/FREQ/PATCH_FREQ/PATCH_LO`; GenTool `--hillMax 0`
   turns hills off for before/after maps. Test: `RollingHillsTest`.
   **Plateaus and escarpments (G1.9.4, `Terrain.plateaus`):** lowlands stand at the plain plus up to three raised
   levels. A slow noise (`levels`, 4 octaves, ~9 km) leaning upward inland is cut at `PLATEAU_EDGES`; each edge
   passed adds a step of `STEP_MIN..STEP_MAX` (35-85) blocks, its height varying slowly from place to place.
   Distance to an edge = noise difference / gradient, so steps are equally steep however slowly the noise changes
   (`STEP_HALF` 56 blocks half width); the `levelShape` noise widens some stretches into ramps (`RAMP_HALF` 320),
   the ways up. Only raises the ground: pushed under the first edge near the coast, faded out in the inner foothills
   (foothill 0.25..0.7). Rolling hills lose `PLATEAU_FLAT` 60% of their relief on raised levels so tops stay flat.
   GenTool `--stepMax 0` turns the steps off for before/after maps. Test: `PlateauTest`.

## Talks to
- **Reads from** [[Continental plan]]: big river paths and levels. `GenSettings`: the world-creation settings (hashed into region files).
- **Feeds** [[Regions and borders]] (stores the maps), then [[Chunk filling]], [[Biomes]] in game, [[Weather engine]] (mean climate).

## State
- Works: milestones 1-4, most of 5.

## Gotchas
- **Speed without changing the world (G5.2.6):** `LoadCheck` (test sources, plain Java) hashes every map of 8 plan tiles and 9 regions and times the stages; run it on
  the old and the new code. Floating-point sums must keep their order: `Grid.boxBlur` adds whole rows at a time for that reason, no running sum.
- `ClimateModel` runs once per erosion pass: `Need` says which maps a run is for, and rows of the rain grid that stand still are skipped.
- `Plates.belts` leaves out strike and crust (NaN). Ask `Plates.at` for those, `cellStrike` for the crests.
- `Helpers.rows` shares rows between threads (terrain, rocks, climate edge): rows must not depend on each other.
- Plateaus: the edge gradient must include the coast lean (continent value at both neighbours). With the noise gradient alone, or a short coast lean, the three steps pile up into one 200-block wall just inland of the coast.
- Fixed-spot tests move when the terrain moves: after G1.9.1 the old user-seed river window (-2300,1000) is hills (y 122..528, gorge banks stand high) and the seed-8675309 lake window (3700,500) has no lakes. BanksCheckTest/BanksTest now use (-1700,1800) and (3000,800). Re-pick windows (scan 600x600 for edge counts) after any base-heightmap change; do not loosen the limits.

- `RangeField`: never rotate noise coordinates by a position-dependent angle around the origin; rotate about a nearby centre (see `alignedRidges`). `MOUNTAIN_NORM` must be re-measured (GenTool `--world` prints the raw max) after any change to the mountain term.
- Any change to the output must bump `RegionStore.GENERATOR_VERSION`.
- See all layers with `runGenTool` ([[Debug commands and tools]]).
- Lake rims must stay flush a whole block plus the edge wobble out (`ColumnSampler.LAKE_RIM_FLUSH` 1.5). `lakeEdgeDist` has a noisy radius, so it changes by up to ~1.3 per block: a dry column beside lake water can be >1 block from the drawn edge. At 0.75 it floored one block under the water and the lake spilled (seed 8675309 (3001,1158), seen after G1.3.4 + G1.9.1 merged). `sample()`'s raise-the-bank pass does not catch it: rim columns outside the drawn area have `nearLake` false and skip it.
- `LakeShoreTest.riverReachesLake` now walks z 1090 west from x 3084 (seed 8675309, river from the east at (3076,1090)); the x 3032 river was moved by the glacial troughs. `BanksTest.waterNeverSpillsOverABank` asserts it found water (>1000 wet columns) so a moved window can't pass empty. `SampleSkipTest`'s first area moved from (3700,500) (no water left, so skip and full tied on time) to (3000,900,3400,1300). To re-pick: list lake columns with a 4-neighbour river column in a 1024x1024 window.

## History
- 2026-12-29 G1.9.37: gentler foothills where ranges meet the sea (needs the batch's generator bump)
- 2026-12-22 region build about 55% less CPU, same maps to the bit (G5.2.6, feat/faster-load)
- 2026-12-07 plan rivers carved before erosion; ocean geography (343191f)
- 2026-12-13: G1.9.1 long mountain ranges with wide foothills (`RangeField`); GenTool `--world` writes a hillshaded preview and a `_mountain.png` layer.
- 2026-12-13 G1.3.4: glacial carving follows ice flow (troughs, U-walls, cirques, over-deepening) instead of per-cell scoops plus 4-neighbour widening. Strong settings (wall rate 0.35+0.5g, half-width 0.9 cell) cut narrow trenches that broke river tests; kept to 0.15+0.25g per pass and >= 1.5 cells.

- Glacial gotchas (checker, 2026-12-13): `Erosion.glacial` skips cells within ~96 blocks of a plan-river (trunk) cell, so banks and lake shores stay level with the held water; over-deepening only starts under big ice flux (q > 3). Riverscan counts (steps3) swing a lot between runs of any terrain change (even with no over-deepening it was 57), so judge by walls5 and the lake tests, not steps3 alone. `LakeShoreTest.riverReachesLake` walks x 4670 (the river moved 2-4 blocks west when the lake changed).
- 2026-12-13: G1.9.3 rolling hills between plains and ranges (`Terrain.hills`, noises 19/20).

- Gotcha (G1.9.3 check): hills move every fixed-spot chunk test (lakes, rivers, border windows, cave guard); re-pick by scanning. `LAKE_RIM_FLUSH` went 1.5 to 2.0 so a dry column beside lake water on hill ground is not floored one block under the water. WaterGuard's 4-block lattice missed some shores and narrow streams; fixed in G1.9.13, see [[Underground]].
- 2026-12-17: G1.9.10 ranges follow colliding plate borders ([[Tectonic plates]]).
- 2026-12-17: G1.9.4 plateaus and escarpments (`Terrain.plateaus`, noises 21/22).
