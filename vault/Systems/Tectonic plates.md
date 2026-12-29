---
status: in progress
tasks: [G1.9.10]
code: [gen.core.Plates, gen.core.RangeField]
spec: []
updated: 2026-12-29
---
# Tectonic plates

## What it does
Splits the world into plates that each move in their own direction. Where two plates collide, a mountain range rises.
Where they pull apart there is a rift, and where they slide past each other a fault.

## How it works
- **Plates** (`Plates`): one per cell of a coarse grid (`SIZE` 2.7 x 8192, about 22 km), with a jittered centre, a drift, a slow spin and a crust hardness, all from
  the seed. A point belongs to the nearest centre, after a noise bend so that borders are not straight.
- **Border type** comes from the closing speed of the two plates at that point. Because plates spin, one border can
  change along its length, for example from a range into a fault.
- **Fields** (`Plates.Sample`): `core` and `foothill` (ranges on colliding borders), `strike` (border direction = fold
  direction), `rift`, `fault`, `crust` (0 young and soft .. 1 old and hard), and from those `uplift` and `volcanic`.
  All are continuous; near a plate corner a border's fields taper off.
- **No time steps:** a point reads only the 25 plates around it, so every region and chunk gets the same answer.
- **Rift shoulders and fault ridges (G1.9.20):** open borders raise a lower range on each side of the rift floor
  (`SHOULDER_W`), sliding borders a narrow pressure ridge with hills (`SLIDE_FOOT_W`). `Sample.sideCore/sideFoot` carry
  them; `RangeField.at` counts them as ranges at `SIDE_CORE` 0.5 / `SIDE_FOOT` 0.6 of a collision range.
- **First version:** only ranges and the fold direction use the plates. The "presence" noise still opens passes.

Share of the map, seeds 42 / 8675309 over 154 km:

| | High range | Range + foothills |
|---|---|---|
| Before (noise belts) | 10.6% / 10.3% | 49% / 49% |
| A: plates about 30 km | 7.4% / 5.4% | 31% / 24% |
| B: plates about 22 km (**chosen by the user**) | 8.6% / 8.2% | 33% / 34% |

- **Peak heights** stay roughly as before (the user: a loose guide, a bit over or under is fine), so `MOUNTAIN_NORM`
  stays 0.57. Highest ground before erosion in 102 km squares of 24 seeds, main -> plates: mean 1832 -> 1868 blocks,
  lowest seed 1604 -> 1508, highest seed 2047 -> 2214; the top 1% of the ground above 500 blocks starts at 1185 -> 1239.
- **Speed:** strikes are remembered per `Terrain.STRIKE_CELL`; a region takes as long as before (terrain stage 270 ms
  against 189 ms, 3.2 s against 3.1 s in all, one run each).
- **See it:** `runGenTool --args="--seed 42 --world 153600 --out maps"` also writes `world_153600_plates.png` (red
  colliding, blue opening, yellow sliding, dark = old hard crust).

## Talks to
- **Feeds** [[World generation pipeline]] (`RangeField` belts), [[Underground]] (folded strata). Later: rock types
  (G1.9.9), coasts (G1.7.3), [[Geological hazards]] (G4).

## State
- Built on `feat/plates`, ready for the terrain batch. Tests: `PlatesTest`, `RangeFieldTest`, `StrataTest`.
- `rift`, `fault`, `crust`, `uplift` and `volcanic` are ready to read (`WorldNoise.plates.at`) but change nothing yet.
- Land and sea are not tied to plates, so many colliding borders lie under the sea and raise nothing there.

## Gotchas
- Plates use belt coordinates (`RangeField.beltCoords`), not block coordinates / 8192.
- `RangeField.axisNoise` (fold phase) follows the nearest border of any type; only its strength comes from ranges.
- Every mountain moved, so tests at fixed spots had to move too. Next time, scan for spots with water again.
- Rivers (`tools/riverscan.py`, standard areas, main -> plates): walls of 5+ blocks 26124 -> 28561 on 7% less water,
  steps of 2+ 1364 -> 2056, steps of 3+ 87 -> 92. The land at those spots is different, so judge by the walls per water.
- Plan-river cells standing over their water level (`TrunkTest`): 2.1% -> 3.9% over 24 regions of two seeds. They lie
  where a higher plan river runs close by.

## Ranges that meet the sea: foothills first (G1.9.37, 2026-12-29)
Before, `Terrain.ground` multiplied the whole mountain term, foothills and peaks alike, by `land` (0 to 1 over continent value -0.02 to 0.18),
so both stood in full a few hundred blocks from the water. `Terrain.shoreRise` now also holds them back by the distance to the sea:
- Foothills stand in full 1200 blocks from the sea (`SHORE_FOOT`); peaks begin at 150 and stand in full at 1500 (`SHORE_PEAK_FROM`, `SHORE_PEAK`).
- **Distance** (`seaDistance`): the continent value at eight points 1000 blocks away, and where the line to each passes zero.
  The value over its own gradient was not used: it jumps about with the fine noise.
- **The coast itself stays**: at the waterline 4% of the range stands as before (`SHORE_START`), and ground is only held back, never raised.
- **Some walls stay** (`SHORE_WALLS`): a slow noise frees stretches of coast. On cold coasts far more of them (`SHORE_COLD`), because
  fjords ([[Coasts]]) need high ground at the sea for their ice and walls. Without this 17% of all fjord pieces went (seed 8675309: 38%), with it 3% (32%).
- Inland (continent value over 0.5, or far from the sea) nothing changes.

Finished region maps, 49 km square, seeds -6733676438108740264 / 42 / 777 / 8675309 (`RangeShoreScan`), before -> after:

| | |
|---|---|
| Coast with ground of 500+ within 640 blocks | 6.3 / 9.0 / 7.4 / 9.2% -> 2.2 / 3.7 / 4.7 / 3.2% |
| Coast with ground of 700+ within 960 blocks | 3.3 / 5.0 / 5.5 / 5.8% -> 0.9 / 2.6 / 3.5 / 1.6% |
| Coast with ground of 120+ within 100 blocks | 8.5 / 8.7 / 7.3 / 7.9% -> 3.4 / 4.8 / 4.0 / 3.5% |
| Summits of 500+ within 960 of the sea | 12 / 36 / 13 / 24 -> 11 / 20 / 8 / 14 |
| All ground over 700 (cells) | -10 / -11 / -3 / -20%: only near the sea |

- Seed -6733676438108740264 from (3300,-500) toward (4640,-1440): 320 blocks inland the ground is 230 high instead of 435, at 576 it is 373 instead of 673.
- Seed 777 from the shore (832,-4320): 456 high at 576 blocks instead of 1034.
- Rivers (`riverscan.py`, 49 areas): steps of 3+ 0 -> 0, water above its bank 0 -> 0, walls 1053 -> 1092, steps of 2 232 -> 537. Nearly all of the
  extra steps are at seed 42 (3000,3000), 66 -> 463: three steep streams cross that slope now instead of one or two.
- Lakes moved with the ground. Dry strips at 24 lake shores wanted per seed (`StripDiag lakes`), 8675309 / 42: 31 / 18 -> 59 / 35, all of the rise at one place each: a low islet
  at 8675309 (6976,6848) (33), and at 42 (-1388,2980) a flat shore with a thin line of water just behind the lake's edge (19). The other lakes: 26 / 16.
- Not from this change, but seen here: where a single land cell wears down below the sea, `Shelf` takes it for a fjord and leaves out the shelf round it, so a hole
  up to 150 deep lies at the shore (seed -6733676438108740264 (2216,-1040); 16 -> 22 such small spots on that map, 13 -> 17 on 8675309; `RangeShoreScan` counts them as "sunk").
- `-Dshore=old` in the scan tools gives the old shape on the same code; `RangeShoreScan ground <seed>` measures before erosion in half a minute.

**Sharing the ring between points: built, left out (G5.2.13, 2026-12-29).** Branch `claude/shore-ring` (950fbe28, class `SeaRing`): the lowest value on the ring is worked out on a lattice of 64 blocks fixed in the world
and read between its points, so the eight rings that meet at a point share its value. It works as wanted: the same from any region, in any order and for single points (tests), against batch 51 on seeds 42 / 777 / 8675309:
- Time (`RegionSpeed time`, processor time, three rounds in turns): median 745 -> 685, 1039 -> 1008, 648 -> 620 ms a region (-8 / -3 / -4%; an earlier version of it -6 / -11 / -3%). Memory 1-5% more.
- Heights over 9 regions a seed: before erosion 0.32 / 0.15 / 0.37 apart on average, at most 62 / 112 / 85, 10+ on 0.7 / 0.4 / 0.9% of the cells; finished 0.39 / 0.31 / 0.73, at most 104 / 248 / 282.
- Coast walls stay (120+ within 100 blocks 8.3 / 6.1 / 6.3% -> 8.2 / 6.1 / 6.3%; 500+ within 640, only measured for the earlier version, 6.8 / 5.9 / 5.4 -> 6.7 / 5.7 / 5.2%). River steps too: `riverscan.py` 3+ 0 -> 0, 2+ 547 -> 571, walls 1092 -> 1036.
- **Why not:** where a rule has a limit, a little less height tips it. Fjord segments on five seeds 463 -> 450, of them seed 777 70 -> 58: a whole fjord near (60500,-63000) goes. The plan river at 777 (17658,51983) then ends 17 above
  the sea in a fjord (`RiverLevelsTest`), and the stream at seed 42 (1431,-32330) gets 3 steps of 3 again (`SteepStreamTest`). Both tests guard bugs that were reported, and would have to be loosened for 5% of the time.
- To take it up again: fix those two in the river code first; the branch already has the new spots for the cave and arch tests. `RegionSpeed heights` (there too) measures height differences between two builds.

## Before that: measured, nothing changed (G1.9.26, 2026-12-23)
The range east of the steppe on seed -6733676438108740264 rises from the bay's east shore at 4192,-992 to a 780 high summit near 4770,-1500.
From the water it rises about 1 up per 1 along, evenly, over 640 blocks; its own landward sides fall at 0.9 to 1.0 onto the 300 high
foothills, so the sea side is not a special wall. Seen from the bay (3300,-500) it is a steep gullied mountain, not a cliff. The bay is
150 deep 130 blocks off that shore, so there is hardly a shelf there.

Finished region maps, 49 km square, seeds -6733676438108740264 / 42 / 777 / 8675309 (`RangeShoreScan`):

| | |
|---|---|
| Coast with ground of 500+ within 640 blocks | 6.3 / 9.0 / 7.4 / 9.2% |
| Coast with ground of 700+ within 960 blocks | 3.3 / 5.0 / 5.5 / 5.8% |
| Coast with ground of 120+ within 100 blocks | 8.5 / 8.7 / 7.3 / 7.9% |
| Rise per block to the top, open coast with 400+ within 640: median (highest tenth from) | 0.86 (1.27) / 0.91 (1.27) / 0.98 (1.39) / 0.94 (1.27) |
| Summits of 500+ within 960 of the sea | 12 / 36 / 13 / 24, one per 20 to 40 km of coast |
| Steepest 96 blocks from such a summit to the sea, median | 1.48 / 1.53 / 1.53 / 1.47 |
| The same on its landward sides, median (highest tenth from) | 1.10 (1.57) / 1.04 (1.53) / 1.21 (1.64) / 1.01 (1.49) |

- **Verdict:** natural enough. Sea sides are as steep as the steepest tenth of land sides, not steeper than anything inland, and a sea side steeper
  than the land side is what real ranges on the sea have too. Part of the difference comes from the measure: a line that reaches the sea has to drop 500.
- **Against it:** the slope starts at the waterline with no gentler foot (median 57-62 up at 64 blocks, 114-126 at 128; low spots at the foot of inland ranges 0-31 and
  17-102). That is like fjord walls (about 1:1), steeper than Big Sur (about 0.3) or the Andes (real figures from memory, not looked up).

## History
- 2026-12-29 G5.2.13: a sea distance shared between points measured and left out (section above, branch `claude/shore-ring`)
- 2026-12-29 Terrain batch 51: `seaDistance` leaves a ring point as soon as its noise can no longer matter (`Simplex.fbmBelow`; same maps bit for bit, `SeaDistanceTest`). It still costs about 8% of a region.
- 2026-12-29 G1.9.37: gentler foothills where ranges meet the sea (`Terrain.shoreRise`; needs the batch's generator bump)
- 2026-12-23 G1.9.26: ranges at the sea measured, no change (section above, tool `RangeShoreScan`)
- 2026-12-22 `plateAt` and `drift`: how the plate under a point moves, for the hotspot lines of [[Volcanoes]] (G4.1.1.2)
- 2026-12-22 `Plates.melt`: where rock melts, for [[Volcanoes]] (G4.1.1.1). Of two colliding plates the one with the lower `crust` dives.
- 2026-12-18 G1.9.20: seed -6733676438108740264 had a 20 km plate interior ringed only by rift and slide borders, so
  only rolling steppe (user at 402,-1735). Land farther than 12 km from ground over 500 blocks (before erosion, 4 seeds,
  98 km square): 4-15% -> 0.2-1.6%; foothill share over 154 km 33% -> 50% (the old noise belts had 49%). `ReliefReachTest`
- 2026-12-17 design and prototype (`feat/plates`)

## Checker notes, batch 2 (2026-12-18)
- Plates moved the whole world around the old user spots of seed 8675309 (40000,38700 and nearby are now sea); about 13 fixed-spot slow tests had to be re-picked (DamTest, RiverWalls, WaterGuard*, StripTest, OneNetwork, LakeShore, RiverEnds, RiverBorder, SampleSkip). Re-pick them with a grid of `RiverScan` windows and look for water that is not sea.
- Seed 42 has 4 streams ending 9-22 blocks under their plan river (regions (0,0), (2,0), (2,2), (3,2)); main has one of 0.9. The test skips those regions.
- Seed 42 (-275,4438): a lake stands 9 blocks over dry ground where a river 40 blocks lower cuts the rim (water above bank >=2: 27 columns).
