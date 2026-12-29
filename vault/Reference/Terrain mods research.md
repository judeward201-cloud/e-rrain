---
tags: [reference, research]
updated: 2026-12-17
---
# Terrain mods research

How well-known terrain mods get their speed and their detail, and what E-rrain could take from them. Written
2026-12-17 from reading source code; nothing was built or run. **Gains and costs are estimates unless a measurement is
named**: measure with `/tc genspeed` before and after. The best ideas are in [[Ideas]], "Ready for the board".

**Ideas only, never code.** LGPL, GPL and "all rights reserved" (ARR) sources are marked ⚠: write our version from the
description here, without their file open. MIT, Apache and CC-BY are freer, but we still don't copy.

## Where E-rrain stands
- Terrain is a saved 2D map (32-block cells) that chunks read, so chunk fill is already cheap. Most of these mods work
  out noise for every chunk again and spend their effort on making that cheaper.
- CPU ms per chunk, seed 8675309 with C2ME and Distant Horizons (2026-12-13, [[Underground]]): biomes 2.7, fill 3.9,
  veins 0.9, caves 2.7, biome carvers 5.1, **features 16.6**, all 32.6.
- A region takes about 2.5-3 s on one thread, and chunks wait for it ([[Regions and borders]]).
- Weak spot for detail: nothing between the 32-block map and the block-scale noise follows the slope, so mountainsides
  have bumps but no gullies. No overhangs either: the ground is one height per column.

## Sources read
| Mod | Version read | License | Used for |
|---|---|---|---|
| TerraForged | 6dd607e, 2022-06-16 | MIT | chunk caches, droplet erosion |
| ReTerraForged | 98fd3a2, 2024-02-21 | MIT | tiles, river lookup, strata, snow |
| Terra (engine) | 05ddc8b, 2026-11-10 | MIT | 3D noise grid, slope palettes |
| Terra overworld pack (TerraOverworldConfig) | 445848b, 2026-11-09 | CC-BY-4.0 | overhangs, boulders, undercut coasts |
| Seismic (Terra's noise library) | 17e98bd, 2025-12-13 | ⚠ LGPL-3.0 | fake erosion |
| Tectonic | 34241bd, 2026-06-21 | MIT (build file; no license file) | ridges, plateaus, feature counts |
| Lithostitched | cd5482e, 2026-07-24 | MIT (build file; no license file) | noise caching, placement |
| Larion | 8180674, 2025-07-23 | Apache-2.0 | cliffs by sideways warp |
| C2ME (Fabric, newest branch) | d2568ab, 2026-12-17 | ⚠ LGPL-3.0; its `opencl` folder is ARR and was not opened | batching, threads |
| Noisium | c640041, 2025-06-24 | ⚠ LGPL-3.0 | block writing |
| Distant Horizons | 1361bda and core 8417ab8, 2026-12-17 | ⚠ LGPL-3.0 (its API may be called normally) | far terrain |
| Terralith | 5d7b5c5, 2024-05-17 | ⚠ ARR (Stardust Labs' own license) | looked at file names and counts only |
| William Wythers' Overhauled Overworld | not read | ⚠ ARR, no official public source found | nothing taken |

C2ME was read on its newest branch; the 1.21.1 build in our test instance can differ in details.

## Speed ideas

### S1. Never work out the same column twice (G5.2.2)
- **Source:** Terra `SamplerProvider` (keeps whole sampled chunks in a cache); ReTerraForged `TileCache` (a tile is
  shared by every stage and dropped once all its chunks are done).
- **What they do:** a column is sampled once, and every stage that needs it reads the result.
- **E-rrain now:** `ColumnSampler.sample` calls `sampleCore` again for its 4 neighbours near water, for up to 8 columns
  on low coasts and along strips up to 5 blocks, though most of those are columns of the same chunk. `createBiomes`,
  `fill` and `applyCarvers` also each make a new sampler and collect the same river pieces again.
- **Fit:** (a) a 26 x 26 grid per chunk (16 plus 5 each side), filled when first asked; (b) a small cache of prepared
  chunks shared by the stages.
- **Gain:** large for fill on chunks with rivers, lakes or coast, where one column now costs 5-20 samples; little on dry
  chunks. It also keeps new per-column noise (G1.9.7) from being paid several times over.
- **Cost, risk:** small-medium. Same blocks as before if each entry also keeps `lastEMin`, `lastRiverTop` and
  `lastLakeTop`, which `sample` reads after the call. Test: old and new sampler give equal columns over whole windows.

### S2. Skip work that can't matter (G5.2.2)
- **Source:** ReTerraForged `Rivermap.apply` / `Network.contains`: a bounding box check before any river maths.
- **E-rrain now** (read in `ColumnSampler`, 2026-12-17):
  - Every column measures its distance to every river piece within 10 cells (320 blocks) of the chunk; only those within
    about 200 blocks plus the river's width count. Drop the others once per chunk by bounding box.
  - `ditherCell` works out both the x and z shift (4 noise calls) and returns one; `biomeAt` calls it twice. Return both
    at once: 4 noise calls fewer per column.
  - `borderWeights` makes 2 noise calls per column, though a chunk over 480 blocks (320 blend + 160 warp) from the
    region's edge can't be affected. That is about 78% of an 8,192-block region.
- **Gain:** roughly 6 of some 20 noise calls per dry column, plus most river distance maths. **Cost, risk:** small; the
  output stays the same block for block, so no generator version bump. The cheapest speed-up on this page.

### S3. Work out how many ore tries are useful, then do only those (G1.6.1.9)
- **Source:** Tectonic `HeightStabilizedCount`: one placement step that derives the count from the height of the world.
- **E-rrain now:** each ore runs its whole placement list 16 times; most tries are thinned out, or dropped in `Site`
  because they lie above the ground.
- **Fit:** in `OrePlacements`, work out once per ore and ground height (steps of 16 blocks) what share of tries can
  survive, and draw only that many, from the heights that exist. Vanilla's own count and spread stay in use.
- **Gain:** possibly the biggest for a whole chunk, since features take 16.6 of 32.6 ms; the ores' share of that has
  never been measured, so **time ores apart from other features first**.
- **Cost, risk:** medium. Ore positions change (the averages must not): compare counts per height with `OreHeights`
  tests. Ores of mods with their own height step ("guessed") need the old path.
- C2ME also reuses the scratch memory of ore veins (`MixinOreFeature`, 1.21.1 branch), so don't build that ourselves.

### S4. Give Distant Horizons our maps instead of full chunks (G5.2, new task)
- **Source:** Distant Horizons' API, `IDhApiWorldGenerator.generateLod`: a mod can hand over finished far terrain at any
  detail level. Its own `DhRoughSurfaceGenerator` does this by probing vanilla noise for the surface.
- **E-rrain now:** DH runs our generator step by step for every far chunk, at about the full price.
- **Fit:** a generator that fills far columns (height, water, top block, biome) straight from the region maps and
  `Surface`. We already have what DH's rough mode has to guess. `DhBridge` already uses the DH API on the client.
- **Gain:** very large for far views: a 4-block column needs 1 sample where a chunk now needs 256 columns, caves and
  features. Regions become the limit, so S5 matters more.
- **Cost, risk:** medium-large. Far land has no trees or structures unless we add a canopy height and colour per biome;
  without it the edge of the real chunks shows. Coarse detail only; leave near detail to real chunks. Calling the API is
  fine under LGPL. Needs DH API 4.0 for `generateLod`: check the installed version. Must be looked at in game.

### S5. Chunks shouldn't hold a thread while a region is made (G1.8.6, G5.2.3)
- **Source:** TerraForged `ErodedNoiseGenerator` and ReTerraForged `TileCache`: tiles are futures, asked for early and
  joined late. C2ME keeps a limited set of worker threads, so a blocked one is lost to every other chunk.
- **E-rrain now:** `RegionManager.region` waits (`join`) inside the worker thread. At a new region, all C2ME workers can
  end up waiting for the same one.
- **Fit:** `createBiomes` already returns a future: chain it onto the (up to 4) regions the chunk needs, instead of
  waiting. Later stages then find them ready.
- **Gain:** chunks elsewhere keep loading during the 2.5-3 s; the region itself is no faster.
- **Cost, risk:** medium. Structure placement runs earlier and can't wait this way, so keep asking for regions ahead of
  players. Distant Horizons accepts an unfinished future but waits for it and logs one warning. Test with both mods.
- **Also:** the region pool uses all processors but 2 at a higher priority than most background work, and can start 9
  regions at once. Try a smaller pool with the nearest region first.

### S6. Make one region on several threads (G5.2.3)
- **Source:** ReTerraForged `TileGenerator`: a tile is cut into batches for the thread pool, then filtered as a whole.
- **Fit:** the stages where each cell stands alone (`Terrain.base`, the noise parts of climate, biomes) by rows. River
  carving can go by bands of rows, because each cell only takes the lowest limit. Drainage and erosion stay on one thread.
- **Gain:** unknown until the stage times are known (`/tc region status`); it only helps when one region is awaited, not
  when several are queued. **Cost, risk:** small-medium. Results must not depend on the thread count; test for equal maps.

### S7. Slow noise on a 4-block grid (G5.2.2, later)
- **Source:** Terra `ChunkInterpolator` (noise every 4 blocks, straight lines between); Tectonic's `flat_cache` and
  `cache_2d`; C2ME's `fill`, which does whole blocks of noise in one loop.
- **Fit:** noises with features over ~100 blocks (border warp 1,400, strata 300, patches 260, banks 110) on a 5 x 5 grid
  per chunk. Not for the 9-41 block noises.
- **Gain:** small-medium after S1 and S2. **Cost, risk:** changes blocks slightly (bump the version); grid points must be
  in world coordinates so chunks match.

### S8. Write blocks in bulk (G5.2.2, measure first)
- **Source:** ⚠ Noisium `NoiseChunkGeneratorMixin`: writes straight into the section's storage instead of one checked
  call per block.
- **Fit:** `TerrainChunkGenerator.fill` already stores deep sections as one value. The next step is to start sections that
  are mostly stone as one value and set only what differs.
- **Gain:** unknown: fill is 3.9 ms and nobody has split it into sampling and writing. **Risk:** wrong block counts in a
  section break lighting and ticking. Prefer the version with normal calls.

## Detail ideas

### D1. Gullies that run downhill, without simulation (G1.9.7, new sub-task)
- **Source:** ⚠ Seismic `PseudoErosionSampler` (LGPL), used in the overworld pack's `elevation.yml`. The general method
  is a known shader trick, so there are other descriptions to work from.
- **What it does:** each point looks at the 9 cells around it. Every cell holds a wave whose stripes run **down the
  slope**; blended, they look like branching gullies and spurs. Each finer layer bends towards the gullies of the one
  before, so small ones join big ones. It fades out on flat ground.
- **Fit:** replace part of `ColumnSampler.fineDetail` on slopes: 2-3 layers, gullies 20-100 blocks apart, depth with
  slope. Direction comes from the height map; today only the steepness is stored. Take the gradient at cell corners and
  blend it, as a gradient taken straight from the map jumps at cell lines.
- **Gain:** the biggest visible step for mountainsides: it fills the gap between 32-block cells and blocks, and gives
  erosion's main look.
- **Cost, risk:** medium; maybe 0.1-0.3 ms per chunk. Must use the existing fade at rivers and lakes. Earlier lessons
  apply ([[Chunk filling]]): warped detail looked like marble, 21-block detail made valley sides too steep. Direction is
  undefined on summits, so fade there. Judge by hillshade.

### D2. Overhangs by shifting the ground sideways (G1.9.8)
- **Source:** Larion `FlatDomainWarp` (Apache-2.0): moves terrain sideways by a noise that changes with height. The
  other way is Terra's `eq_overhangs.yml`: add 3D noise to the height, squeezed 3x vertically, on a coarse grid.
- **Fit:** on slopes over ~1, inside the surface band, a block is solid if the ground at (x + shift, z + shift) reaches
  its height; the shift is 0-5 blocks and changes with y. Tie the shift to the rock layers of G1.9.2, so hard layers
  stick out and soft ones sit back. The neighbour grid of S1 already holds the columns it reads.
- **Why this one:** it needs only columns we already have, and can't make large floating islands. Added 3D noise can, and
  it needs its own clean-up.
- **Cost, risk:** medium-large. `Surface`, cave carving and `WaterGuard` assume one surface per column. Keep it off within
  some blocks of water at first. Soil must follow the new top, and undersides should be bare rock.

### D3. Undercut river banks and sea cliffs (G1.9.8, G1.7.3)
- **Source:** `eq_eroded_coast.yml` (CC-BY-4.0): keeps the cliff's top and pulls in only its lowest part, with noise
  along the shore deciding where.
- **Fit:** after D2, a notch 1-3 blocks deep in the first blocks above the water, on the outside of river bends and on
  hard-rock coasts, only where the bank is at least ~5 high.
- **Cost, risk:** small once D2 exists. The notch must stay above the water, or the rule that water never stands above
  its bank breaks.

### D4. Cliffs of cracked rock, not flat stripes (G1.9.7 or after G1.9.2)
- **Source:** Terra's slope palettes (`SlantHolder`, `rocky_slant.yml`): steep faces get their own material list, picked
  by a cell noise squeezed vertically, so faces show blocky joints. Larion and Terralith also use bare rock on steep ground.
- **Fit:** in `Surface.strata` on steep columns: let the joint noise swap some blocks for a close relative (stone to
  andesite, tuff to cobbled deepslate) on top of the folded layers. Vanilla blocks only.
- **Cost, risk:** small; one 3D noise for exposed blocks only. Too strong and the layers vanish.

### D5. Remember where loose rock ended up (G1.9.7, G1.9.9)
- **Source:** ReTerraForged `Erosion` filter: droplets record how much each cell lost or gained, and surface rules
  (`SedimentCondition`, `ErosionCondition`) pick blocks from that.
- **Fit:** `Erosion.rockfall` and the incision already move material. Keep the sum in one small map, then use it in
  `Surface`: gravel and coarse dirt at the foot of cliffs, thin soil where ground was stripped, deep soil where it landed.
- **Gain:** ground cover that explains the shape; later also fans and richer soil. **Cost, risk:** medium: a new saved map
  (bump the format and generator versions), and 32-block cells need a noisy edge.

### D6. Smooth snow slopes (G1.9.7, small)
- **Source:** ReTerraForged `ErodeSnowFeature`: the number of snow layers comes from the part of the height after the
  decimal point, so a slope rises in eighths of a block.
- **Fit:** `ClimateFreezeFeature` places snow layers already; take 1-8 layers from the fraction of `Column.height`.
- **Gain:** soft snowfields for almost nothing. **Cost, risk:** small. Only where the ground still has its sampled height
  (no carving or feature on top); check that seasonal snow ([[Seasonal ground]]) copes with mixed layer counts.

### D7. Boulder rules worth checking against (G1.9.7.2, in progress)
- **Source:** the overworld pack's `boulders.yml` and `boulder.tesf` (CC-BY-4.0).
- **What it does:** boulders stand on a jittered grid, so none overlap, in noise patches, only on gentle-to-medium
  slopes. One is skipped unless there is ground under all four edges, and it sits a block into the soil. Rivers have
  their own small ones.
- **Fit:** the edge test and the sinking prevent floating rims on slopes; river boulders could be a follow-up.

## Already covered by work in progress
- **Plateaus (G1.9.4):** Tectonic's `region/spade` uses two tiers, and a second noise makes the edge a cliff in some
  places and a ramp in others. feat/plateaus already has both.
- **Folded strata (G1.9.2):** ReTerraForged's `StrataRule` gives each layer its own thickness noise and picks one of
  several layer lists by region. Worth comparing with feat/folded-strata, not a reason to change it now.

## Looked at and not recommended
- **Droplet erosion at block scale** (TerraForged: 350 drops per chunk over the neighbouring chunks too): far more work
  than D1 for a similar look, and it would fight the solved rivers.
- **Faster or compiled density functions** (C2ME, Lithostitched): E-rrain doesn't use vanilla's density functions for
  terrain, so there is nothing to speed up.
- **Rivers as noise bands** (Tectonic, Larion, vanilla): they ignore the land's slope. Ours are solved, which is better.
- **Biome-blended terrain** (Terra averages the terrain shape of nearby biomes): our biomes follow the terrain, not the
  other way round.
- **Native maths or GPU** (C2ME): too much upkeep for a mod whose noise is a small share of chunk time.

## Suggested order
1. S2, then S1: safe, same output, and everything else per column gets cheaper.
2. Time ores on their own, then S3.
3. D1 after feat/small-detail and feat/ridge-lines are merged (same function, `ColumnSampler`).
4. D2 with D4 after feat/folded-strata; then D3.
5. S5 with G1.8.6; S4 when far view is the next goal.

## Links
[[World generation pipeline]] · [[Chunk filling]] · [[Regions and borders]] · [[Underground]] · [[Rivers and lakes]] · [[Landforms]] · [[Reference bank]] · [[Ideas]]
