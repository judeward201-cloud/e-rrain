---
status: works
tasks: [G1.2.2, G5.5.5, G1.9.1, G1.4.12]
code: [gen.core.ClimateModel, gen.core.AirTiles]
spec: ["Stage 3: climate"]
updated: 2026-12-22
---
# Climate

## What it does
The long-term climate of every place: sun, temperature, pressure, wind and rain. It decides the [[Biomes]] and is
the average the live [[Weather engine]] swings around.

## How it works
- Coarse grid, then upsampled. Sun map (base 0.86, warmer than the spec so less land is frozen), height and
  inland distance cool it; pressure gives wind; wind carries heat and moisture.
- **Rain** rises on windward slopes: +(∇h · wind), scaled by `WINDWARD_SCALE` 0.4 (the spec's sign is flipped for
  how wind is stored; see `DESIGN.md`).
- **Calibration** (`calibrate`, last step on land): raw rain has the right median but a long wet tail, so below 0.4 it is
  stretched 1.25x drier and above it squeezed towards 1.15. Rain feeds erosion, lakes, sources, biomes and the weather:
  changing the curve moves rivers and needs a generator version bump.
- Fixed normaliser `WIND_GRADIENT_FULL` 0.2 so regions agree.
- **One air for all regions** (`AirTiles`, G1.4.12): sun, sea-level temperature, pressure, wind and rain before windward slopes are worked out
  per tile (as large as a region, 64-block cells) from the ground *before erosion* and `HALO` (6016) blocks around it. Tiles blend over
  1024 blocks each side of their border, and every region reads that blend, so where two regions overlap they read the same numbers.
  Only the lapse rate and the windward factor use the region's own eroded ground, and so can still differ a little.
  Tiles and their ground are cached (40 and 128) in `WorldNoise.air`; a region needs 3x3 tiles, its neighbours reuse most of them.
- The plan's ice ([[Rivers and lakes]], `Fjords`) still runs the same model on its own coarse map (`ClimateModel.plan`, halo 3000).
- Moisture over land: up-slope air rains out (uplift), and land gives moisture back slowly (`LAND_RECHARGE` 0.011 per 64 blocks, fading to none where it is hot, `HOT_RECHARGE`;
  0.002 before G1.4.12, 0.004 before G1.9.1). Transported rain becomes the rain value through `RAIN_SCALE` (2.1; 2.0 before G1.4.12, 2.2 before G1.9.20, 2.4 before G1.9.4, 1.9 before G1.9.1).
- Moisture transport runs on a half-resolution grid (same step length in blocks).

## Talks to
- **Reads from** [[World generation pipeline]] (height), [[Oceans]].
- **Feeds** [[Biomes]], erosion (glaciers), [[Weather engine]] (via `RegionClimateSource`).

## State
- Works: median rain and temperatures on target (calibration table in `DESIGN.md`).
- Land rain q10/q50/q90/q98 0.14/0.34/0.62/0.83 since G1.4.12; 0.15/0.36/0.65/0.86 since G1.9.4 (target 0.15/0.37/0.62/0.86), guarded by `ClimateCalibrationTest`.
- Gotcha: the shared air knows no lakes and no erosion (they are each region's own). Lakes gave much of the moisture inland: without them land
  rain fell from 0.36 to 0.22, so `LAND_RECHARGE` stands in for them, and `INLAND` (5500, was 2500 to the nearest lake or sea) for their mild air. Fit cold, mild and hot land apart: a flat 0.008 matched the overall quantiles but left hardly any desert (0.3-1% of land).
  Audit shares before -> after (42 / 777 / 8675309): desert 5.8/2.9/4.3 -> 2.3/3.7/2.8%, snowy 1.6/7.4/4.1 -> 1.8/14.5/5.5%, taiga 13.5/15.5/10.8 -> 10.7/9.8/11.1%,
  temperate forest 22/16/25 -> 24/13/30% (777 is just under its 15% target). The pattern moves inland too, not only at borders: wet and mild spots round lakes are gone.
  In terrain batch 46, seeds 42 / 12345 / 8675309 / 777: snow 1.8 / 7.1 / 5.5 / 14.5% of land (before the shared air 1.6 / 2.9 / 4.1 / 7.4), desert 2.2 / 1.1 / 2.8 / 3.7% (before 5.8 / 2.5 / 4.3 / 2.9).
- The shares looked into (G1.4.14, 2026-12-23): the air without lakes, not `INLAND`; no fault, see [[Biomes]].
- CPU per region 0.94-1.8 s against 1.04-1.9 s before (`BorderClimateScan`, same machine): the air is solved about once per region instead of five times. The first region of a world
  pays for 3x3 tiles. Hollows of the uneroded ground as lakes, or smoothed ground, fitted the old rain worse.
- Gotcha: `RegionMaps.temp` is 0..1, not degrees: C = t * 50 - 15 (GenTool does this). The test's temp quantiles are in that unit.
- Gotcha: rain depends on the terrain. A terrain change that puts more land high or behind ranges (G1.9.1 long ranges: median fell 0.37 -> 0.31) needs a recalibration. `WINDWARD_SCALE` barely moves the quantiles (0.9 -> 0.75 windward factor: no change); `LAND_RECHARGE` mostly moves the dry end (q10), `RAIN_SCALE` moves all of them. Tune both against `ClimateCalibrationTest` (14 s with `testCore --tests`).
- Checked 2026-12-10 on 4 seeds: temperature unchanged, desert 2-5% of land, temperate rainforest halved, rivers no worse (see `DESIGN.md` Calibration).

## History
- 2026-12-22 one air for all regions (`AirTiles`), rain and inland distance fitted again (G1.4.12, feat/region-borders)
- 2026-12-13 rain recalibrated for the long mountain ranges: `LAND_RECHARGE` 0.004 -> 0.002, `RAIN_SCALE` 1.9 -> 2.4 (G1.9.1)
- 2026-12-10 land rain calibrated to the spec's quantiles (G5.5.5)
- 2026-12-09 climate grid with a 3000-block halo; neighbours agree in the blend band (G1.5.3.1)
- warmer sun map: base 0.86 instead of 0.6 (1a43deb)
- 2026-12-17 `RAIN_SCALE` 2.4 -> 2.2: plateau steps (G1.9.4) add windward rain (q90 had risen to 0.69)
- 2026-12-18 `RAIN_SCALE` 2.2 -> 2.0 for G1.9.20's rift shoulders and fault ridges (land rain q90 had risen to 0.68, q50 0.41) (terrain batch 4)
