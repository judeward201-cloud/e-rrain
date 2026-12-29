---
status: done
tasks: [G1.5.1]
code: [gen.core.ContinentalPlan, gen.core.PlanGates, gen.core.Rivers]
spec: ["Erosion loop, rivers, lakes and floodplains"]
updated: 2026-12-22
---
# Continental plan

## What it does
Decides where the big rivers go across whole continents, before any region exists, so a big river is the same
river in every region it crosses.

## How it works
- Base height at **256 blocks a cell** over **65,536-block tiles**, Priority-Flood drainage, and every river with
  30+ plan cells upstream (~1,500 segments a tile, ~60 ms a tile).
- Regions **carve** the plan rivers' valleys (flat floor; sides 1:4 in soft rock, up to 1.1:1 in hard rock: canyons, [[Landmarks]]) into their height before erosion
  ([[World generation pipeline]]).
- **Rivers go on from tile to tile** (`PlanGates`, G1.5.5.30): for each of its four borders a tile looks at a strip of land 48 plan
  cells to both sides, the same strip its neighbour looks at. The strip's drainage says where rivers (20+ cells of flow) cross, which way,
  with how much water and at what level. The tile's water leaves only there or into the sea; rivers coming in start with that flow and level.
  Only the ground decides, so the order tiles are built in doesn't matter.
- The same rivers are fixed cells of each region's drainage (`Trunk`, G1.5.5.2.1): see [[Rivers and lakes]].
- [[Chunk filling]] **draws** the plan rivers straight from the global segments. Their water levels and widths
  come from the plan alone (G1.5.5.2.2), so every region and chunk agrees: see [[Rivers and lakes]].

- **Cost** (G1.5.5.35, CPU, 6 cold tiles): 1.2 s -> 0.53 s a tile, `PlanGates` 0.41 -> 0.20 s. Nearly all of it is `Terrain.heightAt` (124,000 points
  for the strips, 45 per river segment for its level). Ground and strips use the common pool.

## Talks to
- **Feeds** [[World generation pipeline]] (valleys), [[Rivers and lakes]] (region rivers come down to a plan river's level before joining), [[Chunk filling]].

## State
- Works: big rivers cross region borders at the same place.
- Known problems: plan rivers follow the 256-block grid and show as long straight lines down mountainsides.

## Gotchas
- The spec has regions hand rivers to the plan at their edge; drawing plan rivers in chunk filling was simpler and seamless by construction (see `DESIGN.md`).

- Crossings with less than a plan river's flow are closed to the tile's drainage. Left open, a big river could leave over one the next tile
  knows no river at (10 of 82 rivers over 6 tiles; closed: 0 of 86).
- Water crosses only into the four tiles beside a tile, not over its corners.

- `Fjords` measures valley walls (8 heights a point) only where a fjord could be if walls held all the ice, and 1,100 blocks above: a quarter of the tile's time before.

- Water levels go through many steps, and a later one can undo an earlier one (`holdStarts` lifted a river back over its lowered mouth). Fjords are cut after the ground is
  read, so anything that asks "is this sea?" must also ask `Fjords.water`.

## History
- 2026-12-23 rivers are down at sea level where the sea or a fjord begins, level water in hairpin bends, see [[Rivers and lakes]] (G1.9.15.2.14, G1.9.15.2.16, feat/river-leftovers)
- 2026-12-22 widths open gradually below torrents, see [[Rivers and lakes]] (G1.9.15.2.13, feat/rapids-deltas)
- 2026-12-22 faster tiles, same rivers to the bit (G1.5.5.35, feat/faster-load)
- 2026-12-22 rivers go on over plan tile borders (G1.5.5.30, feat/river-tile-edge)
- 2026-12-07 river networks solved as a whole (3ccb55a)
