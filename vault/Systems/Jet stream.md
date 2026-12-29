---
status: building
tasks: [G2.1.20]
code: [src/main/java/com/earthterrain/weather/core/JetStream.java]
spec: ["terrain-climate-mod-spec.md: Jet stream"]
updated: 2026-12-09
---
# Jet stream

## What it does
A fast band of upper wind that follows the seed's polar front: the line where large-scale warm air meets cold air. It moves toward warmer ground and strengthens in winter, retreats and weakens in summer, bends around big ranges and meanders slowly. It is the same in every save of a seed.

## How it works
- `JetStream` (weather.core, pure Java). Deterministic: seed, position and day only; no grid window.
- Large-scale temperature T = smoothed **unclamped** sun noise − `lapseRate`/1000 × smoothed base height (`Terrain.heightAt`, sea counted as 0). Smoothing: raw values on a world-anchored 1,024-block lattice, Gaussian σ 6,000 blocks, cached per node; read bilinearly.
- The height term is read `UPSTREAM` (3,000) blocks upstream along the jet direction from the plain T, which leaves a trough in a range's lee.
- Core = contour T = `threshold(day)` = 0.80 − 0.12 × season factor (winter higher, so the jet sits on warmer ground).
- Wind along the contour, cold side on the Coriolis spin side (spin +1: cold on the left). Speed = `CORE_SPEED` (4 ≈ 40 m/s) × strength (1 winter … 0.6 summer) × exp(−(d/2,500)²), d = (T − threshold)/|∇T|.
- Meanders: the core is shifted across the jet by up to 3,000 blocks (added to the core distance) by seeded simplex noise (~20 km waves) drifting one wavelength per 6 days in a fixed per-seed direction.
- Speed also scales with the gradient: × min(1, |∇T| / `FULL_GRADIENT` 1.6e-5) (thermal wind grows with the contrast; median core gradient over 20 seeds is 1.2e-5). The upstream and meander offsets fade the same way.
- Storm track (G2.1.20.3): `AtmosphereGrid` samples the jet at its cell centres every 0.05 day (or when it moves) and adds it to the upper wind target, so lows (steered by the upper wind) drift along it and shear rises at its edge; where a low forms, its chance is × (1 + 1.5 × jet/core speed). Since G2.1.30 (2026-12-29) lows follow the mean upper wind of the whole background grid, so the jet pushes them all alike instead of drawing them onto one track.
- Cost: ~0.07 ms per sample once the lattice is cached.

## Talks to
- **Reads from** [[World noise]] / `Terrain.heightAt` and the generator's sun noise (region-free).
- **Feeds** [[Weather engine]]: `AtmosphereGrid.jet` / `jetAt` (set by `WeatherWorld.setJet`, from `WeatherManager`); debug only so far. Upper wind, shear and low spawning (G2.1.20.3). Wind at altitude (G2.1.20.4): `AtmosphereGrid.windAt(x, y, z)` blends the surface wind into the upper wind (which holds the jet) between Y 900 and Y 1,500 (smoothstep); used by the client sync (player height), instruments (block height, `Instruments.Reading.of(g, x, y, z)`) and a "wind at Y" line in `/tc weather`. Summit blizzards come from the existing blizzard fog and warnings.

## Debug
- `/tc weather` adds a jet line: speed, direction, distance to the core and which side it lies.
- `/tc map weather jet [background]`: speed colours, the core in white, arrows along the jet.
- Headless: `gradlew runWeatherTool --args="--jet 1 --seed 42 [--x --z --size 64000] --out maps/jet"` writes `jet_<seed>_<season>.png` (spring/summer/autumn/winter) and prints the share of map with jet over 10 m/s.

## State
- Works: the field, its debug views and unit tests (`JetStreamTest`).
- G2.1.20 complete on the feature branches (being checked).
- Tuning (2026-12-09, 20 seeds × summer/winter, 32 km square at 0,0): a core crosses the square in 32 of 40; jet over 10 m/s covers ~8% on average. σ 3 km gave too many jets (25% cover); σ ≥ 8 km left the threshold out of reach for most seeds.
- Known problems: there are several jets in a 64 km area, not one (the sun noise has no single warm/cold divide), and a few close into rings around warm or cold spots. Summer jets are rare (2% of seed 42's map) because the threshold drops to 0.68, below most ground.

## Gotchas
- Meanders drift in a fixed per-seed direction (not the local jet direction: that made the noise argument jump late in the year). The meander shifts the signed distance (d = (t - thr)/g + shift), the sample point is not moved.
- Meander shift, upstream offset and speed fade with the temperature gradient (FULL_GRADIENT = 1.6e-5): a flat field gives a weak, calm jet.
- Tests use a field gradient of 2e-5 so the fade is 1.
- Never multiply a local direction by a large distance inside a noise coordinate (the first meander drift did: day/6 × 20 km along the jet direction tore the late-year jet into speckles). Never move the sample point by a turning direction either; offset the result.
- Seed 42 before/after (spring, x 5500 z -2000, 6 days): rain share and stuck rain in the same range with and without the jet, no hail either way; step +0.08 ms. Hail threshold (shear > 0.6) left as is.
- Checked in game (seed 42, -5250 3500, spring day 0): `/tc weather` shows jet 19 m/s toward 272 and wind at Y 1600 = 100% upper wind. The grid's `shear` and `uUp` print in grid units (x10 = m/s). `/tc weather` run as `execute as <player> run` reports at spawn; use `execute as <player> at @s run`.
- First `/tc weather` after a far teleport or `/tc season set` says "Weather is updating" for minutes on a busy machine (the worker recentres and refills the jet's smoothed-lattice cache, `JetStream.node`: ~600 weighted reads per cold node); steady step is a few ms.
- Static tuning constants (like `Terrain`); tests that change them must restore them.

- Long jumps (/tc season set, sleeping): the grid resamples the jet once a day until the last quarter day (`JET_REFRESH_JUMP`); every 0.05 day made a 48-day jump cost 5.0 s instead of 1.5 s (now 2.0 s). A cold jet for a whole grid costs only ~50 ms, so the minutes-long stall seen after a teleport is the region wait of G2.1.13, not the jet.

## History
- 2026-12-09 field built (feat/jet-stream, G2.1.20.1)
- 2026-12-09 debug views and tuning: σ 6 km, threshold 0.80 (feat/jet-debug, G2.1.20.2)
- 2026-12-09 storm track; meander noise fix, speed scales with the gradient (feat/jet-track, G2.1.20.3)
- 2026-12-09 winds at altitude (feat/jet-alt, G2.1.20.4)
- 2026-12-09 sparse jet resampling during long jumps (feat/jet-cold, G2.1.21)
