---
status: built, not merged
tasks: [G1.9.15, G1.9.15.2.5, G1.9.15.1]
code: [gen.core.ContinentalPlan, gen.core.GiantFalls, gen.core.Trunk, gen.core.RockField, "test: gen.core.LandmarkScan", "test: gen.core.CanyonTest"]
spec: ["Generation pipeline"]
updated: 2026-12-22
---
# Landmarks

## What it does
Canyons, mesas, fjords, volcano cones, waterfalls, sea cliffs and deltas must come out of the simulation; none is placed
(user, 2026-12-17). This note says which ones do, how often, and where to go and look.

## How it works
`LandmarkScan` (test source set) generates 6 x 6 regions (49 x 49 km) per seed and looks for each kind on the 32-block maps:

| Kind | Counted when |
|---|---|
| Canyon | river 13+ wide, ground 80+ above it within 320 blocks on both sides, each wall 0.7 or steeper over 64 blocks, for 1,000+ blocks, and level land behind the rims on most of it |
| Gorge | the same between mountains (no level rims) |
| Mesa | top of 40+ cells (about 200 x 200) within 12 blocks of its highest point, dropping 45+ within 96 blocks on 80% of its outline |
| Cold inlet (fjord shape) | sea arm up to 640 wide, 1,000+ long, 10+ deep, land 60+ high within 320 blocks of both shores, open to the sea at one end only, mean below 2 C |
| Steep inlet | the same, warmer |
| Cone | highest point within 480 blocks, 100+ over the ring 400 blocks out, falling nearly alike on all sides; split by the rock at the summit |
| Waterfall (map) | river bed dropping 25+ from one cell to the next, twice as steep as the reach above and below |
| Sea cliff | shore cells 40+ high beside the open sea, for 500+ blocks |
| Delta shape | mouth of a river 30+ wide with 55%+ sea within 384 blocks, 70%+ of the land there at most 10 high |

Seeds 42, 8675309, -6733676438108740264, 7, 12345, 1, 2024, 99; about 10,200 km2 of land in all. Before = `--canyons 0`.

| Kind | Before | Now | Land per one, now | Example now (seed: x, z) |
|---|---|---|---|---|
| Canyon | 1 | **12** | 850 km2 | 99: -22928, -16240 (1.8 km long, 222 deep) |
| Gorge | 25 | **74** | 140 km2 | 12345: 10480, 12176 (2.7 km, 383 deep) |
| Mesa | 25 | 36 | 280 km2 | -6733676438108740264: 11920, -12688 (387 across, 79 high) |
| Cold inlet | 4 | 4 | 2,600 km2 | 7: 464, -3728 (1.3 km, 305 wide, 49 deep); 1: -1712, 1808 (150 deep) |
| Steep inlet | 62 | 65 | 160 km2 | 7: 4784, 3760 (4.4 km long) |
| Cone in volcanic rock | 23 | 23 | 440 km2 | 7: -3856, -2160 (256 over its foot) |
| Cone in other rock | 283 | 308 | 33 km2 | 8675309: -1168, 13136 (before the change) |
| Waterfall (map) | 2137 | 2737 | 4 km2 | 99: -18000, -22352; see State: mostly not a fall in blocks |
| Sea cliff | 46 | 46 | 220 km2 | 8675309: 2640, 13712 (1.2 km, up to 82 high) |
| Delta shape | 22 | 23 | 440 km2 | -6733676438108740264: 11920, 11120 |

**Canyons (the fix):** plan rivers were carved with sides of 1:4 in every rock, and the ground beside them was held under
1:2, so no big river could have walls. Now `RockField.stands` (mean hardness of the 80 blocks over the water, 0 at 1.0, 1 at
1.35) sets the sides: up to 1.1:1 (`ContinentalPlan.CANYON_RISE`) in old crust, volcanic rock and thick sandstone,
unchanged in soft rock. Under a wall the flat floor is 24 blocks wider (`Trunk.CANYON_PAD`), so no wall stands in the river.
Switch off: `GenTool --canyons 0`, `RiverScan --nocanyons`.

Run: `gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.LandmarkScan --args="label 6 42 99"` (maps kept in
`build/landmarks` per label: new label after a terrain change; a label starting with `noice` switches glaciers off, `old` the plan's fjords, `noskip` lets region ice carve beside plan rivers, `noplan` in it drops plan rivers).
The scan also lists "cut by ice": the fjords in the plan, measured along the valley.

## Talks to
- **Reads from** [[Rock types]], [[Continental plan]], [[Tectonic plates]], [[Coasts]].
- **Feeds** [[World generation pipeline]]: valley sides before erosion and in every pass.

## State
- Works: canyons, gorges, mesas, sea cliffs.
- River check (42 areas, before -> now): water steps of 3+ 62 -> 15, of 2+ 1833 -> 1884, water above its bank 0 -> 0, walls of
  5+ beside water 2273 -> 2182. Peaks in the two regions compared are the same (1006, 1166).
- With the lake banks of batch 6: the same 12 canyons and 74 gorges. Walls of 5+ rise in a few areas (seed 42 (25734,14470)
  6 -> 33, 32 of them with no water within 12 blocks). The rims of
  streams above the ground beside them (seed 8675309 (3000,7486), (3216,7331)) are gone (G1.9.15.7, [[Rivers and lakes]]).
- Not looked at in game.
- **Fjords are cut by ice since G1.9.15.1** ([[Coasts]]). The cause was not the skip near plan rivers: without the skip,
  and even without plan rivers, the same 4 inlets came out (7 without ice). The region's ice is too weak to cut below the sea.

  | Cold inlets | No ice | Region ice only | Now |
  |---|---|---|---|
  | 6 x 6 regions, 8 seeds (table above) | 7 | 4 | 5 |
  | 10 x 10 regions, 8 seeds (about 28,000 km2 land) | 17 | 11 | **18** |
  | the same, 2,000+ long | 1 | 1 | **4** |
  | Steep inlets (warmer than 2 C), 10 x 10 | 193 | 194 | 201 |

  Cut by ice along the valley, 10 x 10: 34 of 600+ blocks, 17 of 1,000+. The scan counts fewer: it measures straight
  across, only where land 60+ stands on both sides, and in water under 2 C. The counts don't clearly beat the world without ice, because
  drowned valleys are in both and region ice widens or lowers some of those below the limits. Best spot: seed 7: 24976, -21136 (2.6 km long, 313 wide).
  River check, 42 areas (before -> now): steps of 3+ 15 -> 14, of 2+ 1884 -> 1913, above bank 0 -> 0, walls 207 -> 239 (all 32 at a
  new fjord, seed 8675309: 1414, 21126). At five fjords: steps of 3+ 17 -> 45 (34 of them at seed 42: 1440, -32340, where 9 were before), walls 354 -> 731
  (fjord sides); the steps were streams on the steep sides, 11 left since G1.9.15.1's fix ([[Coasts]]). Highest peak changed by over 5 blocks in 2 of 800 regions (-14, +29).
- **Volcanoes** grow by a real process since 2026-12-22 (G4.1.1.1, [[Volcanoes]]); the counts above are from before. Those volcanic cones are ordinary hills that happen to be round and stand in volcanic rock
  (cones are 13 times as common in other rock).
- **Waterfalls:** the map has the drops, the drawn rivers mostly don't. Of three big ones looked at in blocks, two have water
  steps of 1 at most (2024: 4304, -848 and 12345: 3312, 9968), one has steps up to 8 (99: -18000, -22352). Rivers are graded to
  a slope limit (`Rivers.MAX_SLOPE` 0.8, `ContinentalPlan.PROFILE_SLOPE` 0.5). Needs the river code.
- **Giant waterfalls** on main rivers since G1.9.15.2.5 ([[Rivers and lakes]]): about 1 per 65 x 65 km tile (2-3 per 100 x 100 km), each with a way round on foot. Block x,z (height, width):
  - seed 42: (-34062,50705) 69 high, 50 wide (**go and see**); (60934,-26340) 54, 118; (9108,10470) 54, 46; (41624,53496) 57, 73.
  - seed 777: (3868,50954) 69 high, 122 wide (**go and see**); (-9246,-5033) 54, 72; (732,-55576) 48, 77; (-23819,1784) 54, 120; (42865,26376) 48, 43.
  - seed 8675309: (33541,49697) 57, 81; (-29421,-48020) 54, 51; (-48369,-752) 57, 47; (56471,-42762) 60, 69; (38783,-26085) 60, 41.
- **Deltas** grow from the river's sediment since 2026-12-22 (G1.9.15.3, [[Deltas]]); the "delta shape" counts above are from before
  and mean low points of land at a mouth.

## Gotchas
- The canyon definition was corrected after the fix was written (it measured the slope from the river's middle, so a wide
  floor hid steep walls). Both columns use the final one; under the first it was 0 -> 1 canyons and 9 -> 16 gorges.
- The numbers are sizes on 32-block cells. Mesa and cone limits are judgement calls: compare counts, don't read them as truth.
- A bed is 60-95 blocks thick, so layered ground seldom reaches full walls over 80 blocks; most canyons are in old crust.

## History
- 2026-12-22 counted again on generator version 44 (volcanoes, worn coasts), same 8 seeds, 10255 km2 of land: 17 canyons, 80 gorges, 28 mesas, 5 cold inlets, 67 steep inlets, 23 cones in volcanic rock, 283 cones in other rock, 2788 map waterfalls, 46 sea cliffs, 26 delta shapes
  (G4.1.1.3). The table above is from 2026-12-19; volcano shapes are now made on purpose: [[Volcanoes]].
- 2026-12-20 tighter warm limit for fjords (G1.9.15.8, [[Coasts]]), same 8 seeds: canyons 10 -> 12 (both at seed 7 are back, where the
  fjord had lowered the river below them), gorges 72 -> 71, cold inlets 5 -> 5
- 2026-12-19 batch 7 check, 6 x 6 regions, 8 seeds: canyons 12 -> 10, gorges 74 -> 72. The two canyons were both at seed 7 (10608,5488), (8816,4496),
  near the new mild fjord at (7552,3712) (12 deep, 10.4 C at its mouth)
- 2026-12-19 fjords on milder coasts: 34 -> 40 cut by ice (G1.9.15.6, numbers in [[Coasts]]); canyons 34 -> 33, gorges 187 -> 191, cold inlets 18 -> 18
- 2026-12-19 fjords cut by ice (G1.9.15.1, feat/fjords)
- 2026-12-19 scanner, table, canyon walls by rock hardness (G1.9.15, feat/landmarks; needs the batch's generator bump)
