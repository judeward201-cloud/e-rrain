---
status: built, not merged
tasks: [G4.3.1, G4.3.2]
code: [slide.core.Instability, slide.core.Slope, slide.core.SoilWater, slide.core.Slides, slide.core.MudRun]
spec: ["Landslides and mudflows"]
updated: 2026-12-29
---
# Landslides

## What it does
Steep, soft, wet slopes can come down: after days of heavy rain, when a lot of snow melts, or in an earthquake. The ground leaves a bare scar, runs down the
valley as mud or rubble and stays lying there as a lobe or a fan.
**So far only the plain Java core: nothing slides in the game yet.**

## How it works
### Which ground is unstable (`Instability`, G4.3.1)
For every map cell (32 x 32 blocks): what could slide there (`Slope`), and what it would take. Worked out from the finished region maps when somebody asks;
the maps are only read and nothing is saved.
1. **How much loose ground** lies on the slope: more on soft rock (shale, chalk), in wet climates, in hollows and under cliffs; less in the cold and on ridges.
   Young volcanoes carry loose ash.
2. **What holds it:** friction, clay and the roots of a forest. **What pulls:** its weight on the slope. Water in the ground lifts part of the weight off the
   friction. How wet it usually is comes from the climate's rain, the water that gathers from uphill, and rivers at its foot.
3. **It has stood so far:** no slope slides in usual weather. Where the sum says it would, that much soil went long ago. So cliffs are bare and score low;
   the worst are slopes just gentle enough to keep their soil. Most slopes also came through the storms and quakes of the past, so they hold well;
   only a few spots, 100 to 200 blocks across, just hold (`well`). Without that a whole range came down in one wet week.
4. **Beds of rock** that dip the same way as the slope, less steeply, and lie on shale can slide as a whole (9 blocks thick), as in the Alps.
5. **Risk** 0 to 1 puts together how much rain and how strong a quake it takes.

### What sets a slide off (`Slides`, `SoilWater`, G4.3.2)
- **Water:** rain and melting snow fill the ground, and two thirds drain away in 3 days. The sum works for any stretch of days in one go, so nothing runs while
  nobody is near.
- **Quakes:** the push of the shaking at that place ([[Earthquakes]]). Wet ground needs less of it.
- **One slide:** failing cells side by side that go the same way, weakest first, at most 40 cells; also over region borders. A cell slides once.

### Where the ground goes (`MudRun`, G4.3.2)
- A thick flow over the real heights, on a grid of 1 or 2 blocks. It moves only where its weight on the slope beats friction and stiffness, keeps its speed, and stops
  in lobes. Wet mud runs far, dry rubble stops soon.
- Where it is fast it tears up loose ground, at most 1.5 blocks deep and 60% of what broke off.
- **No block is made or lost:** heights are counted in whole parts of a block, and the finished change is in whole blocks that add up to exactly 0.
- For each column it also gives the deepest and fastest the mud was: that decides what is smashed or buried (G4.3.5).

## Talks to
- **Reads from** region maps ([[Regions and borders]]), [[Rock types]] (beds), [[Volcanoes]] (ash), [[Earthquakes]] (push).
- **Will need** rain and snowmelt in mm a day from the [[Weather engine]], and the player block tracking (G3.3.1).
- `MudRun` is not the flood simulation: it only works out the end result of one slide at once. The mud players see moving (G4.3.3) should run on
  [[Floods]]' `FloodSim` if that can take friction and stiffness; the numbers here say what it should look like. Mud that dams or enters a river is for the floods too.

## For the game part (not built)
- Save `Slides.gone()`, and check only around players: for water after each rainy stretch, for a quake when it arrives.
- What 1 of the weather engine's rain is in mm an hour has to be settled first.
- Apply `MudRun.change` under a block budget: soil off the scar; mud, coarse dirt and gravel on the deposit. Trees on the slope go along.

## State
- Seed 42, regions (0,0) hilly and (-1,1) gentler, 8 x 8 km each:

  | | (0,0) | (-1,1) |
  |---|---|---|
  | unstable ground (risk 0.5 and up), share of the land | 1.5% | 0.8% |
  | mean risk on slopes of 0.4 to 1: soft wet / soft dry / hard wet / hard dry | 0.064 / 0.045 / 0.017 / 0.013 | 0.084 / 0.068 / 0.016 / 0.021 |
  | 80 mm more water in the ground than usual | 122 slides, 0.3% of the land | 42, 0.07% |
  | 150 mm more | 290, 0.8% | 122, 0.3% |
  | 400 mm more | 444, 1.3% | 249, 0.6% |
  | quake of 5 in the middle | 12 | 19 |
  | quake of 6 | 297, 1% | 348, 1.6% |
  | quake of 7 | 1915, 8.5% | 2227, 13% |

  Flat ground (under 0.25) scores 0.00, slopes over 1.25 0.00 to 0.02: they are bare rock.
- One region's map takes about 1 s, in the background; it is remembered.
- Example slides, seed 42: 29,000 blocks at -4967, 13858 run 375 blocks down a valley and into a gorge; 45,000 blocks at 9988, 372 run 288 blocks and fill a gorge up to 23 blocks.
- **Time:** they take 3 and 0.8 s on a grid of 2 blocks but 37 and 31 s on a grid of 1: use 2 in the game, away from the main thread. The finer grid lets it creep for longer
  (the second one 113 s against 45 s).
- Not in the game: no ticks, no blocks, no terrain.

Tool: `gen.chunk.SlideView` (test code): `map` draws the risk over the land, `run` lets one slide go and draws before and after, `stats` counts.

## Gotchas
- The mean risk of a slope is always low, also on steep soft wet ground (0.14 on a made-up one), because most of it holds: look at its weak spots or compare slopes.
- Dry land is not safe: its slopes are used to less water, so they need less extra rain, and quakes don't care (0.10 on the same slope).
- `Slope.fails` compares the push divided by 2.6 (`SHAKES_LOOSE`): a jolt just strong enough to move a slope only shifts it a little.
- The loose ground here (up to 16 blocks) is more than the 3-5 blocks of dirt the chunk fill lays: the rest is weathered rock, so a scar cuts into stone blocks.
- A slide that reaches the grid's edge stops there as at a wall: check `atEdge` and run it again with a larger grid.

## History
- 2026-12-29 design, instability map, triggers and run-out (G4.3.1, G4.3.2)
