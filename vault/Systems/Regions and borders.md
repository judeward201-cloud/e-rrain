---
status: done
tasks: [G1.3.3, G1.5.3, G1.4.12]
code: [gen.region.RegionManager, gen.region.RegionStore, gen.core.RegionMaps, gen.chunk.ColumnSampler]
spec: ["Architecture and region system"]
updated: 2026-12-29
---
# Regions and borders

## What it does
The world is cut into regions, each built once as 2D maps by the [[World generation pipeline]], saved, and blended
into its neighbours so no seam shows.

## How it works
- **Scheduling** (`RegionManager`): regions build on a background pool; up to 36 stay in memory. A chunk whose region
  isn't ready waits for it (no preview chunks).
- **Saving** (`RegionStore`): `<world>/earth_terrain/regions/r.<rx>.<rz>.bin`, header + Deflate body, ~4 MB, loads in
  ~75 ms. Written only when finished (temp file + atomic move). A file with another seed, settings, generator version
  or layout is refused (logged, chat message) and a fresh copy is made in memory.
- **Overlap margin:** each region is built 768 blocks wider on every side, so neighbours see the same ground. Its erosion looks 1536 blocks past it ("The wide grid" below).
- **Irregular borders:** who owns a block uses a noise-warped position (up to 160 blocks), so borders are wobbly
  shapes fixed by the seed. Within 320 blocks of a border, `ColumnSampler` cross-fades height, slope, temperature and
  rain with the neighbour's copy; biomes interleave in noise patches.

## Talks to
- **Reads from** [[World generation pipeline]].
- **Feeds** [[Chunk filling]], [[Biomes]], [[Weather engine]] (`RegionClimateSource`).

## State
- Works: saving, loading, blended irregular borders.
- Rivers and lakes at borders (G1.5.5.3, 2026-12-23): they belong to square cells, not to the warped border, and that hardly shows any more: see [[Rivers and lakes]], "What is left at region borders".
- **Wide grid for erosion** (G1.5.5.36, 2026-12-23): a region is worked out 1536 blocks past itself (`RegionPipeline.REACH`) and then cut back to the 768 margin (`RegionMaps.cut`), so it knows most rivers and ice from outside. Saved files keep their size. See "The wide grid" below.
- Seam tests (G1.5.3): `RegionSeamTest` (gen.core: neighbours' maps in the blend band, plan rivers carved to the same floor at a border) and `BorderSeamTest` (chunk sampler: no height walls, biome patches don't flip at the warped border).

## Gotchas
- Neighbours agree on the ground before erosion exactly, on the eroded height to under 1 block (median), and since G1.4.12 on temperature at sea level and
  wind too ([[Climate]], `AirTiles`). `BorderClimateScan` (120 borders, 75 regions, seeds 42, 777, 8675309; 320 blocks each side), before -> after:
  sea-level temperature max 0.26-0.28 (13-14 C) -> 0, over 0.1 at 53 of 120 borders -> 0; rain q99 0.31-0.41 -> 0.01, over 0.2 at 72 -> 2 (single
  cells: the windward factor uses each region's own eroded slopes); different biome 17-27% -> 2-3% of land cells. Any map each region works out
  from its own eroded ground or lakes and spreads over kilometres brings the difference back: work it out from the shared ground.
- **Why eroded heights differ at borders of steep ranges** (G1.9.12, measured 2026-12-23 on gen 47 with `SeamCause`, 12 borders each on seeds 8675309 and 42, 320 blocks each side):
  the grid ends 768 blocks past the region, and rain and ice from further out are missing. A valley whose basin reaches over the edge has less water, so it is cut less than in the neighbour, and each erosion pass adds to it.
  - Where both regions have the same flow (within 5%) and the same receiver, q99 is 1.6-3 blocks; where the flow differs over 2 times, 39-50. The cells near the grid's edge are worst (q99 26 at 448 blocks from it, 11 at 704).
  - Steep ground only makes the cut deeper: q99 1 block on slopes under 0.1, 29 over 0.7 (seed 8675309). Ice is more than half of it there: without ice the worst border falls from 26 to 11, without river carving it stays at 26.
  - It is a few valleys, not the whole border: the median is 0.00 and 90% of the cells are within 1 block. In the game the cross-fade hides most of it.
  - A wider margin lowers it (some basins on seed 42 are longer than any margin), but costs time and file size for every region:

    | Margin (blocks) | q99, all borders, seed 8675309 / 42 | worst border, 8675309 / 42 | Cells per region |
    |---|---|---|---|
    | 768 (now) | 15.2 / 11.3 | 26.4 / 30.9 | |
    | 1024 | 0.1 / 7.3 | 1.6 / 29.4 | +11% |
    | 1280 | 0.0 / 4.9 | 0.7 / 27.1 | +22% |
    | 1536 | 0.0 / 2.0 | 0.6 / 12.0 | +34% |

    Changed by G1.5.5.36: the wide grid below.
- **The wide grid** (G1.5.5.36, `RegionPipeline.REACH` 1536): plain, it cost 24% more time per region. The outer ring (`RegionMaps.ring`), from which no block is made, is therefore worked out roughly:
  ground from the shared 64-block tiles of the air, one rock column for 4 x 4 cells, soft valley sides, a rockfall step in four. After the first erosion pass the ring's basins that don't drain into the rest
  (`RegionMaps.idle`) are left out. Now about 10% (three runs: 8.5, 11.0, 11.1), +18% memory made per region (184 -> 217 MB, most of it freed at once).
  - Together with the shelf ([[Oceans]]) a region costs more than that: terrain batch 50 against `main` (gen 49), 2026-12-28, 12 regions of seeds 42 / 777 / 8675309, processor time of one thread, five rounds in turns on a busy PC:
    mean 477 -> 606 ms (+27%, single rounds +3 to +46%), memory made 188 -> 242 MB (+29%). In three rounds with one part off: without the shelf 542 ms and 218 MB, without the wide grid 568 ms and 209 MB, with both 627. Not repeated on a quiet PC.
  - Made cheaper with the same maps: "What a region costs" below (G5.2.11).
  - Borders, 25 regions a seed, 42 / 777 / 8675309, before -> after: river cells whose flow differs over 2x 841/513/524 -> 376/239/171; height difference q99 8.1/10.7/14.2 -> 4.8/5.7/3.7. A reach of 1280 costs 7% but leaves the river at 42 (8198,8036) broken (247 against 226).
  - What else changes: within 768 blocks of a border 1% of land cells by more than 1 block, 0.2-0.4% by more than 5; further in 0.02-0.09% by more than 1.
  - Rivers from more than 1536 blocks outside are still missing, and the finished maps don't say which cells the wide grid knew in full (`Trunk.unknownFlow` still counts from the 768 edge).
  - Dropped: reading incoming water off the ground before erosion. It came in at the right place only half the time.
  - The saved receivers are the wide grid's: near the edge of the finished map they can differ from a drainage worked out on that map alone.
  - Tests: `BorderInflowTest`, `RegionSeamTest` (q99 limit 40 -> 12). `InflowScan` measures borders, time (`time`) and what changes (`change`).
  - Limits that moved with the land: `StripTest` at 8675309 (3392,7280) 9 -> 16 strips: twice the water reaches that lake, it lies 4 lower and a flat islet stands 1 above it (4 -> 15 columns).
- The blended snow line (`ColumnSampler.snowRegion`, G1.4.8.6) hid the old difference. It should hardly act any more; it is still in.
- Throwing into worldgen on a bad file hung the server (stronghold placement shares the failure); that's why bad files are logged and regenerated instead.
- Headless border check: `BorderScan` / `BorderSeamTest` ([[Testing]]).

## What a region costs (G5.2.11)
Terrain batch 50 against the version of 2026-12-29, 18 regions (6 in a row, seeds 42 / 777 / 8675309), processor time of one thread, five rounds in turns on a busy PC:

| | batch 50 | now |
|---|---|---|
| new regions in a row, median of the rounds | 742 ms | 641 ms (rounds -13 to -18%) |
| the same regions once more, the shared tiles there | 484 ms | 411 ms (-15%) |
| memory made | 281 MB | 137 MB (-51%) |
| shelf stage (wall) | 72 ms | 39 ms |

These are other regions than in the figures of 2026-12-28 (606 ms, 242 MB), so compare only within the table.
- **The maps are the same bit for bit:** every field of `RegionMaps`, 9 regions a seed. `RegionSpeed` (test sources) does this with the class folders of two builds: `same`, `time`, `profile`.
- **Work arrays are used again** (`Scratch`, one per region while it is made): each erosion pass took about 12 MB of new ones. Whoever takes one gives it back; it comes out empty.
- **`Plates`** keeps its small arrays per thread: new ones for every point were a quarter or more of all memory made.
- **Shelf:** the ground before erosion comes from shared squares of points (`AirTiles.points`), the nearest coast is compared by squares (`hypot` only for near ties), and a coast cell's rock is read
  at the lattice corner it lies on (`RockField.cellColumn`) instead of from eight corners.
- **Air:** sun and pressure noise are kept per tile (`AirTiles.sky`); each new tile worked them out for its whole surroundings.
- **Rock:** `bed` reads a table, and `stands` stops as soon as the rest of the rock can't change the answer. `column` does nothing when it already stands at that block.
- **Where the time goes now** (share of samples, new regions in a row): shared air 30% (3 new tiles a region in a row, about 1 in a filled area), ground before erosion 13%, rock columns 13%, drainage 8%,
  plan valleys 7%, shelf 6%, biomes 5%.
- **Not built, because the maps would change in their last digits:** a plain root for `Math.hypot` in the air's wind (that line takes about 4%), and the shelf's nearest coast on cells of 64 blocks (at most 2 of its 2.6%).

## Region jobs and waiting (G5.2.3, G5.2.4)
- Measured 2026-12-17 on batch 2 (seed 42, headless `RegionTimingProbe`, run with env `PROBE=1`): one region 2.8 s on one thread (terrain 1.0 s, erosion 1.4 s, climate 0.2 s); 9 regions at once on 22 threads 4.1 s.
- `RegionJobs`: the region pool takes the region nearest to a player first (positions set each second by the server tick); far requests (Distant Horizons, weather) wait behind it. Order never changes a region.
- `createBiomes` asks for the chunk's regions with `RegionManager.requestArea` and chains on them (`Util.backgroundExecutor`), so C2ME workers are not held. Later stages find the regions ready.
- `Helpers` (G5.2.6): a region's slow maps are shared with up to half the cores, on own threads below normal priority. Only free helpers are asked and the region's
  thread never waits for one to start, so C2ME's workers (G5.2.4) lose nothing and nothing can lock up.
- Prefetch: 3x3 around each player plus the regions 20, 60 and 120 s ahead.
- Gotcha: structure placement and `getBaseHeight` still call `region()` and block; they come before `createBiomes`. Cache is still 36 regions.

## History
- 2026-12-29 Terrain batch 51 as a whole against `main`: 772 -> 732 ms processor time a region (-5%), 281 -> 139 MB. Alone G5.2.11 saves 15%; `Terrain.seaDistance` (G1.9.37) takes most of that back.
- 2026-12-29 a region takes 15% less time and half the memory, same maps (G5.2.11, claude/region-speed-65eba4)
- 2026-12-23 regions eroded on a grid 1536 blocks wider, with a rough outer ring (G1.5.5.36, feat/border-inflow; needs the batch's generator bump)
- 2026-12-23 rivers and lakes counted at 42 borders: square ownership stays (G1.5.5.3, feat/river-region-edges)
- 2026-12-23 why erosion differs at borders explained (`SeamCause`, G1.9.12, feat/scan-areas); no change to the land
- 2026-12-22 one air for all regions, so climate and biomes agree at borders (G1.4.12, feat/region-borders; needs the batch's generator bump)
- 2026-12-22 region build shares rows between low-priority threads (G5.2.6, feat/faster-load)
- 2026-12-07 irregular warped borders, 320-block blend, 768-block margin (343191f)
- 2026-12-09 seam tests: RegionSeamTest; found climate differs between neighbours (G1.5.3, feat/seam-tests)
- 2026-12-17 nearest-first region pool, non-blocking createBiomes, prefetch at 20/60/120 s (G5.2.3, G5.2.4, feat/region-stalls)
