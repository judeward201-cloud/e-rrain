---
status: done
tasks: [G1.9.38, G1.9.39]
code: [gen.core.Terrain, gen.core.WorldNoise, gen.core.Shelf, "test: gen.core.ShelfTest, tool chunk.ShoreDepthScan, tool core.ShelfHoleScan"]
spec: ["Stage 2: oceans"]
updated: 2026-12-29
---
# Oceans

## What it does
Real oceans, continents and massive seas (about 42% sea at default settings), with a shaped sea floor.

## How it works
- Continent value = 0.55·continents + landAmount − 0.15 + 1.3·basins, where basins are ~70,000-block features.
- Sea floor: shelf (to about −40), continental slope (to −150), abyssal plain (about −190), with mid-ocean ridges
  and rare trenches (to about −290). Underwater volcanoes and islands grow on it: [[Volcanoes]]. Shallower than the spec on purpose (user's call).
- That floor only knows the continent value, so where it changes fast the sea was 150 deep within 300 blocks of any coast, flat ones too. `Shelf` (G1.9.38)
  puts a shelf in front of the finished coast, near the end of the region pipeline: what waves and rivers wear off lies there. Depth = 2 + 36 x (distance / width)^(2/3),
  the shape of real beaches, to an edge at 38, then a slope to the old floor.
  - *Width* = 850 x (0.8 / hardness)^1.2 blocks, at most 1000: before chalk ~790, limestone ~580, basement ~450; a delta's mud 1000. In a range's foothill belt it shrinks to 140,
    so ranges and sea volcanoes still go down steeply. Every point takes the shore that is nearest *in widths*, so there are no steps where two kinds of coast meet; noise bends the edge by 20%.
  - The floor is only raised, and never within a cell (32 blocks) of land. It fades out within 290 blocks of a fjord: the glacier cut on through it.
    A fjord (`Shelf.troughs`, G1.9.39) is sunk land (over 2 before erosion, under -10 now) that reaches 2+ cells in from the coast before erosion, and its mouth. Sunk cells
    right beside that old coast only slid off into the deep water; until G1.9.39 each of them kept the shelf away for 290 blocks round, so holes up to 205 blocks lower than the shelf stayed, on warm coasts too.
  - Two coasts count. The one *before erosion*, up to 2,048 blocks outside the region's grid, read between points 128 blocks apart that all regions share; and the *finished* one
    (delta, worn bays), fully to 160 blocks and not at all from 416, because further off a neighbour does not know it. With only the finished coast 10% of the sea cells at a border were 10+ blocks apart, up to 115.
  - `RegionMaps.bare` keeps the floor without the shelf (saved: region file format 3). `ColumnSampler` draws the whole column from it, with the slope of that floor, and lifts only finished
    sea floor more than 2.5 blocks under water, at the very end. So shoreline, cliffs, stacks, coves and river mouths are those without the shelf. Cost: about 40-190 ms per region (busy PC).
  - Deltas and volcanoes are still worked out on the old floor and did not change.
- Deep ocean biome from −110. Sea level 63.
- `Biomes.sea` picks the sea biome from the temperature: ice under 0.22 (-4 C), cold water to 0.38 (4 C), temperate, warm over 0.8 (25 C, shelf only).
  The temperature itself was always smooth; ice touched temperate water because there was no cold sea biome (seed 42, region 2,5).
  `SeaIceScan` measures the distance: frozen samples within 512 blocks of a temperate or warm sea biome, 32 x 32 km, seeds 42 / 777 / 8675309: 3692 / 7445 / 656 -> 0 / 3 / 2.

## Talks to
- **Sediment** of big rivers lies on the sea floor in front of their mouths: [[Deltas]].
- **Part of** [[World generation pipeline]]; **feeds** [[Climate]] (sea temperature, continentality), [[Biomes]].

## State
- Works. Tune with `runGenTool --world 200000 [--basin --basinFreq --contDetail --seaBias]`.

- **Shelf measured** (2026-12-28, `ShoreDepthScan`), median depth in blocks without -> with it, open coasts, 49 x 49 km, seeds 42 / 12345 / 8675309:
  - Lowland at 256 blocks 44 / 42 / 42 -> 17 / 17 / 17, at 512 149 / 149 / 148 -> 24 / 26 / 26. Hard cliff at 256 110 / 126 / 133 -> 26 / 24 / 26. Chalk at 256 118 / 135 / 119 -> 27 / 24 / 23.
  - Over 100 deep at 256 blocks: lowland 28 / 27 / 26% -> 1 / 0 / 2%, hard cliff 53 / 58 / 60% -> 8 / 5 / 8%. A range at the sea stays steep: 68 / 73 / 69% -> 37 / 42 / 48%.
  - `shore 42`, `shore 12345` (2.36 million columns each): none turns from land to sea or back, no land changes height.
  - `border 42`, `border 12345`: neighbour regions agree on 99% of the sea cells to 0.01 block, at most 35.5 / 16.1 apart (7.3 / 5.8 without the shelf).
  - `WaveWearScan noshelf old|amount 3 <seed>` counts stacks, arches and caves without it: [[Coasts]].
- **Holes in the shelf** (G1.9.39, 2026-12-29, `ShelfHoleScan`: floor left 20+ lower than the shelf without any fjord rule), 49 x 49 km, seeds -6733676438108740264 / 42 / 777 / 8675309:
  - Away from the plan's fjords 1012 / 840 / 878 / 836 cells (60+ lower: 460 / 391 / 405 / 438) -> 0 on all four. At fjords 0 / 263 / 57 / 104 -> 0 / 262 / 57 / 104: they keep their deep mouths.
  - The rule is not touchy: with 2 to 5 cells instead of 2 no hole comes back and the fjords lose at most one cell.
  - Old and new regions compared (3 x 3 per seed): only `height` and `biome` (deep sea now shallower) differ; `bare`, rivers and lakes are the same. Seed 42: old coast, chalk, caves, arches and stacks the same place by place.
    Borders still agree (q99 0.05 or less, `ShoreDepthScan border`). Time: 719 -> 731 ms a region, within the noise (single rounds -6 to +6%).
  - *Left*: narrow notches right at the shore, where the cells beside land keep their height (G1.9.38). Of 39,120 such cells 324 lie 20+ below the floor round them, 14 lie 60+ below, e.g. 777 (2672,-8432) at -152
    and (1168,-7568) at -115. Not from fjords, and the same before. Lifting them needs a check that the shoreline stays (Gotchas).
  - Sea floor without water, before (top) and after: 8675309 (14192,-14352), seed -6733676438108740264 (2160,-1104). ![[shelf-holes-before-after.png]]

## Gotchas
- Never draw the shore from a raised `height`: the cubic between cells reads two cells out with a negative weight, and slope sets the cliffs and the fine detail. Raising only cells two
  away from land still moved 1,068 of 2.36 million columns across the shoreline (seed 42) and removed stacks and arches. Use `bareGround` for anything cut at the shore.

## History
- 2026-12-29 no more holes in the shelf beside land that slid off (G1.9.39, claude/shelf-holes; needs the batch's generator bump)
- 2026-12-28 shelf lifts only the finished sea floor, shoreline and region borders exact (G1.9.38, feat/coast-shelf; needs the batch's generator bump)
- 2026-12-23 shelf in front of coasts (G1.9.38, feat/coast-shelf)
- 2026-12-22 cold ocean and deep cold ocean between ice and temperate water (feat/volcano-snow-cleanup)
- 2026-12-22 noise seamounts replaced by volcanoes from the plates (G4.1.1.2)
- 2026-12-07 ocean geography and big seas (343191f)
