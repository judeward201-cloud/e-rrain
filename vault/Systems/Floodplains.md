---
status: built, not merged
tasks: [G1.7.1, G1.7.1.1]
code: [chunk.Floodplains, chunk.Oxbows, chunk.RiverBars, chunk.Splays, chunk.Surface, "test: chunk.FloodplainsTest, chunk.RiverBarsTest, tool chunk.FloodplainScan, tool chunk.BarCost"]
spec: ["Floodplain and coastal features"]
updated: 2026-12-23
---
# Floodplains

## What it does
The low land beside big slow rivers. Floods drop their silt right beside the channel, so a low ridge (a natural levee) runs along both
banks. Behind it the land is lower and wet: a backswamp with ponds. Here and there lies an oxbow lake, a loop the river once cut off.

## How it works
Everything is done at block scale in `ColumnSampler.sampleHeight`, by one call to `Floodplains.apply` for dry columns, after rivers and
lakes are drawn. So channels, river water and the region maps don't change, and regions take as long to build as before.
Only the bars (below) touch a river's bed; no water level changes.

**Where** (`strength`, 0 to 1, a product of smooth values, so there is no edge anywhere). From the river pieces within 240 blocks:
- the river is wide: half-width from 9 (nothing) to 15 (full);
- slow: mean fall under 0.012, nothing from 0.03, and its level differs little round the column;
- 1.5-3 blocks or more over the sea (river deltas own the last stretch: everything fades out over about 60 blocks before delta land, and no oxbow lake lies on it), and not beside a lake;
- the ground lies between 9 under and 16 over the river.

**Levees:** crest 13 blocks from the water, 12 + 0.35 x half-width wide. The plain lies about 3 over the water, the crest 0 to 3 higher,
by noise along the river. They start at nothing at *every* channel edge and are left out within 3-20 blocks of a narrower stream,
so a joining stream keeps its gap. Grass with patches of sand, coarse dirt and packed mud, silt below (`Column.levee`).

**Backswamps:** behind the levee, up to 110-160 blocks from the river, the ground is brought down to the river's water level, with bumps. Hollows
hold ponds 1-3 deep. Patches of ~190 blocks by noise; fewer where it is dry (rain 0.2-0.32). A pond's top is the river's whole block
level. Where that level changes by a block there is no pond. Water only lies where the zone's strength is over 0.6; in the weaker fringe the
ground is held at that level or higher, so no pond can run out.
Biome: swamp (mangrove if hot and wet, boreal bog in taiga, the map's own biome where rain is under 0.28, in deserts and in snow).

**Oxbow lakes** (`Oxbows`) come out of the river's own bends. Once per region, on first use, each big river wanders from its course of today: the
current wears the outer bank, most a little below the sharpest place (Howard and Knutson's rule: a bend's pull is minus its own curvature plus 2.5 x
the mean of the bends upstream). Only soft plain wears (up to 4-8 blocks over the river). Bends grow into loops, and where a loop's neck gets
narrower than the channel the river breaks through. The loop left behind is the lake, if it lies clear of today's rivers, is 85+ long,
on even low ground, and the river beside it stands at one level. Its ends are silted up near the river. It holds the river's level,
up to 5 deep.

**Bars** (`RiverBars`, called in `sampleHeight` right after a channel's bed is cut; half-width from 7-12, water over the sea). *Point bars*: the
bend a little upstream (half-width over radius, from 0.07, full at 0.2, measured over 25-145 blocks of the river's line each way) decides how
much sand lies on the inside. *Islands*: in straight reaches with a half-width over 14-20 where the river gets wider or flatter, or by noise.
Strength, width and the place across the river are a weighted mean over the pieces of the same river round the column. A bar grows out of the bed that is there:
a weak one is a swell, a full one stands a block over the water. A point bar ends 0.2 half-widths before the middle, an island leaves 0.3 free on each side.
None near a fall, lake, delta, the river's end or a side river's mouth. Sand or gravel (more where the river is steeper), first grass on the highest parts.

**Crevasse splays** (`Splays`, found once per region with the oxbow lakes): candidates are the sharpest places of today's bends (from 0.1, about 240 blocks apart),
a hash decides which broke (more often the sharper). The gap lies a little below the sharpest place on the outer bank; a shallow dry channel leads through the
levee to a rounded, lobed fan of sand 55-150 long, 2-3 high behind the gap and level with the plain at its toe. It shrinks until it fits the open low plain.

## Talks to
- **Reads from** [[Rivers and lakes]] (river pieces, levels, widths), [[Climate]] (rain, temperature).
- **Feeds** [[Chunk filling]], [[Biomes]] (swamp by column, not in the region map), later [[Floods]].

## State
- Works: levees, backswamps, oxbow lakes, bars, crevasse splays. Not seen in game.
- Choke points and the flood-zone map: [[Flood zones]] (G1.7.1.2), worked out when asked for.
- Counts and places to visit: see below.

**Counts** (`FloodplainScan count`, 2 x 2 regions of 8192 blocks each; tiles of 256 blocks holding a feature, tiles on a shared border count twice; seeds 42 and 777 as counted in batch 45, 8675309 on the feature branch):

| Seed | Regions | Levee tiles | Backswamp tiles | Oxbow lakes |
|---|---|---|---|---|
| 42 | 0,0 to 1,1 | 307 | 258 | 18 |
| 777 | -2,-2 to -1,-1 | 554 | 398 | 23 |
| 8675309 | 0,0 to 1,1 | 63 | 62 | 0 |

8675309 has few big rivers there, and the loops that form lie on today's channel. Its regions from -1,-1 to 1,1 hold 9 oxbow lakes, for example at (-7162,14386), 243 long.

**Places to visit:** seed 42 (2584,10265): two oxbow lakes and levees beside a big river, two more lakes within 450 blocks. Seed 777 (-7074,-14089): the longest
oxbow lakes, 530 and 441 long. For a swamp: seed 42 (15100,3650).

**Bars and splays** (`FloodplainScan bars`, the same regions, 2026-12-23):

| Seed | Dry bar blocks | Shoal blocks | Splays |
|---|---|---|---|
| 42 | 180,000 | 822,000 | 38 |
| 777 | 303,000 | 1,418,000 | 49 |
| 8675309 | 18,000 | 71,000 | 2 |

Visit, seed 42: a gravel island (13590,7920), a point bar (3130,9890), the longest splay (2681,11552). Seed 777: islands (-4928,-10688), a splay (-12445,-13835).
Boats (`BoatScan --rivers 1`, with and without `--nobars`): the longest river of tile 0,0 is as passable as before in all three seeds
(36,752 of 36,781; 58,875 of 58,904; 29,321 of 30,595, stopped by the same steep stretch).

**Time to find oxbows** (once per region): 0.5-1.1 s before, 0.3 s now on first use, 0.1-0.3 s warm, with the same lakes. The reported 4 s
was mostly loading the region and its river network.
**Chunk time** (`ChunkCost`, seed 42): no measurable difference for ordinary chunks. Chunks full of bars cost several ms more: about 15 ms instead of 9-12
in the last runs, which ran beside other jobs and scatter widely (11 instead of 8.5 in a quiet pair before the last fix to `barLevel`). About 0.8 ms
of it is the biome stage, where a new sampler works out the bars' strengths.

## Gotchas
- A bar's values must be averaged along the river: taken from the nearest river piece they gave bars and shoals with straight, angular sides.
- A dry bar is neither `river` nor `lake` (`Column.bar`), and `fillStrip` leaves it alone, or narrow islands would be flooded.
- Chunk time in terrain batch 48 against `main` (`ChunkCost`, quietest rounds): ordinary chunks the same, full of bars 7 -> 12 ms (seed 42) and 26 -> 32 ms (seed 777 (-4928,-10688), slow without bars too). Tried and dropped: square roots for `Math.hypot` in `ColumnSampler` and a sorted search in `RiverBars.prepare` gave the same blocks (5,120 tiles of 64) but no clear gain: slower or the same in two of three noisy rounds, about 2 ms faster in the quietest one (12 -> 10 and 32 -> 30.5). Measured again in batch 50: next line.
- **Bars are cheap since batch 50** (G5.2.9, 2026-12-29, new tool `BarCost`: the real fill of the same chunks with bars and without, each chunk's fastest of 5 rounds, two runs in turns, other jobs running). The kept columns of G5.2.10 did it: chunks with bars take 7.5 -> 4.8 ms at the two visit spots of seed 42, 20.9 -> 10.2 at 777 (-4928,-10688), and 5.0 / 5.7 / 6.2 -> 3.8 / 4.3 / 4.5 at the 16 strongest bars of a region (seeds 42 / 777 / 8675309). Of that the bars themselves cost 1.2, 3.1 and 0.4-0.5 ms, and about 0.5 ms more in the biome stage. What is left is spread thin (profile of fill and biome stage: `RiverBars` 9-13%, half of it the bars' strengths, `stripTop` 8-14%), so the ideas above were not built.
- **Bars and the river biome** (G1.4.15, terrain batch 48; `BarBiomeScan`, the tiles with bars of 9 to 12 regions a seed): a dry bar has the biome of the land, its shoals the river's. The game stores one biome per 4 x 4 blocks, so about 6% of the dry bar blocks still carry the (frozen) river biome of the water beside them. Bars add no ice next to open water: 1,018 / 7,842 / 1,425 / 2,021 pairs of blocks with bars, 1,043 / 7,953 / 1,545 / 2,041 without (seeds 42 / 777 / 8675309 / 12345). No rock lip hangs over a bar. Test: `RiverBarsTest.dryBarsAreLand`.
- A dry bar in level water skips the neighbour check of `sampleGround` (`barLevel`), but not near a river at another level, where the blended level climbs fast (seed 42 (2865,11582)): sampling four neighbours for each made these chunks about 5 ms slower.
- `Oxbows` reads the ground from its own region's map only. `smoothGround` would build the neighbour regions near a border.
- `LAG` in `Oxbows` decides everything: at 1.5 half-widths rivers knot themselves up (130 lakes in 16 x 16 km), at 4 bends die out (none), 2.5 gives about 20.
- Ponds count as a lake's water (`Column.lake`, `pond`), but must stay out of `fillStrip`: it joined them into rectangles.
- Loops and their lakes lie wholly inside one region's own cells (96 blocks from the edge), so neighbours can't disagree; rivers near a region border have none.
- The backswamp's fades run along the river's straight pieces and the climate changes slowly, so without noise in both (`wander`, `blur`) swamps got straight sides.
- `FloodplainScan map` takes the *corner* of the window (x,z,size), not its middle.
- For a test, a pool is `lake` water too: `SpotFinder` leaves pools out of its lake kinds, or a "lake shore" is a swamp with hummocks (`StripTest`).
- The higher bank of a levee sometimes gets an undercut turf edge on the outside of a bend (G1.9.8, `Overhangs`): that is the 3-block step right beside the water.
- The swamp biome is chosen per column, so the region map and `runGenTool --layers biome` don't show it. `/locate biome` does (it asks the biome source).
- Tools: `RiverScan --nofloodplains`, `BoatScan --nofloodplains`, `-Dnofloodplains=true` for `ChunkCost`; only bars and splays off: `--nobars`, `-Dnobars=true`, and `FloodplainScan extras` for a map.
- See it: `gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.FloodplainScan --args="map 42 out.png 2400,10150,480"` (left without, right with; brown levee,
  dark green swamp, light blue ponds and oxbows); `count 42 0,0,1,1` lists the best places.

- Until G1.4.13 chunks stored the map's biome, so these swamps were only in `/locate`. The swamp's edge is ragged by noise (23 and 9 blocks) and hardly by the block: biomes are
  stored per 4 blocks, and a per-block share broke weak swamps up into one-cell specks.

## History
- 2026-12-29 chunk time of bars measured on batch 50, nothing left worth speeding up, tool `BarCost` (G5.2.9, no change to worlds)
- 2026-12-22 the swamps are in the world, with fewer specks (G1.4.13, feat/chunk-biomes)
- 2026-12-22 first version (G1.7.1, feat/floodplains; needs the batch's generator bump)
- 2026-12-23 terrain batch 48: bars checked together with the river biome and the overhangs, `BarBiomeScan` and `RiverBarsTest.dryBarsAreLand` added; no change to worlds
- 2026-12-23 bars, crevasse splays, faster oxbow search (G1.7.1.1, feat/floodplain-extras; needs the batch's generator bump)
