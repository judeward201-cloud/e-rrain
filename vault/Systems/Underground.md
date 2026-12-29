---
status: partial
tasks: [G1.6]
code: [gen.underground.BiomeCarvers, gen.underground.CaveField, gen.underground.CaveEntrances, gen.underground.CaveCarver, gen.underground.WaterGuard, gen.underground.CaveRivers, gen.underground.CaveRiver, gen.underground.SinkStream, gen.underground.RiverKeep, mixin.WorldGenRegionMixin, gen.underground.Aquifers, gen.underground.OrePlacements, gen.underground.OreTries, gen.underground.OreVeins, gen.underground.OreVeinPlacer, gen.underground.OreHeights, gen.underground.OreRichness, gen.underground.CaveBiomes, debug.OreCount]
spec: ["Underground: caves and ores made with the chunk"]
updated: 2026-12-23
---
# Underground

## What it does
Ores at every depth and up into the mountains, from vanilla and from any mod that adds ores the usual way. Caves:
tunnels, chambers, cracks and shafts, entrances, cave features, cave rivers, and groundwater that stands in pools where the land is wet.

## Ores: how it works
- **Where they come from.** Mods add ores as *placed features*, normally with a NeoForge biome modifier
  (`neoforge:add_features`, step `underground_ores`, biomes `#minecraft:is_overworld` or `#c:is_overworld`). They end up
  in each biome's feature list, next to vanilla's, and Minecraft runs those lists in our chunks too. We read that list:
  no ore or mod is named in the code. Our ten biomes are in both tags and list vanilla's ores themselves.
- **The height problem.** Ores pick a height made for a world from -64 to 320. Ours runs from -512 to 2,031, so left
  alone everything below -64 and above 320 is barren.
- **The fix.** `TerrainChunkGenerator` reads biomes through `OrePlacements.settings`, which swaps every ore's placed
  feature for a copy. The copy asks the ore for a height as if the world were vanilla's (so "above bottom" and absolute
  heights both work), then `OreHeights` moves it: -64..0 becomes -512..0, 0..63 stays, 63..320 becomes 63..2,031. The
  floor, the deepslate line, the sea and the build limit line up, so each ore keeps its character.
- **Amounts** stay the ore's own per block of rock. One vanilla layer stands for up to 8 here, so the whole feature is
  tried up to 8 times (16 for ores that follow the rock, `OreTries`) and thinned where the stretch is smaller. A column holds more
  ore in total because it holds more rock.
- **What counts as an ore:** anything with an ore-vein config in any step, and anything else in the `underground_ores`
  step, if it has a `height_range` placement. Opt out with the placed feature tag `earth_terrain:exact_heights`.
- **Mods with their own height modifier (G1.6.7, 2026-12-13).** Most ore mods use vanilla's `height_range`, with their own
  height provider inside if they read heights from a config (Create: plain `height_range`; Immersive Engineering and
  Mekanism: config-backed height providers that resolve through the placement context), so they are fitted as above. For
  an ore with no `height_range`, the last modifier from outside `net.minecraft` that is neither a filter nor a count is
  *guessed* to pick heights (`OrePlacements.heightPicker`), and run in a vanilla-sized context (also
  `getMinBuildHeight` = -64). If it moved the try to a height inside -64..320, that height is fitted; if it left it
  unchanged (a filter) or put it outside that range (it read our real height), it stays. Amounts stay the ore's own
  either way (`OreHeights.fitGuessed`). The log says `Ore ... picks heights with ...: fitted by guess` for each one.
- **Ores follow the rock (G1.9.9):** `RockOres` gives a factor per ore and position (hook: `OreRichness`). See [[Rock types]].

## Big ore veins (G1.6.6, 2026-12-12)
- Vanilla's big copper and iron veins come from its noise generator, not from features, so `OreVeins` runs the same rules
  (vanilla's OreVeinifier) on our filled rock, in `fillFromNoise` right after the fill, before caves and ores. It uses the
  world's own vanilla noises (`ore_veininess`, `ore_vein_a/b`, `ore_gap`) through `OreVeinPlacer`, read on a 4x8x4
  lattice and interpolated; cells with weak veininess are skipped, so most of the world costs only the coarse lattice.
- Copper: Y 0 to 50 as in vanilla, copper ore in granite. Iron: vanilla's -60..-8 moved by `OreHeights` to about
  -480..-64, deepslate iron ore in tuff. About 2% of the ore is raw copper or raw iron blocks. Only plain stone and
  deepslate are replaced (not the surface band's strata).
- Measured in game 2026-12-12 (seed 42, 619 chunks around -3000,1000): 591 chunks have vein blocks; copper ore 8,394 (158
  raw) in 28,310 granite, iron ore 43,260 (879 raw) in 201,623 tuff. Ore is ~20% of a vein, as in vanilla. Veins are
  patchy: a vanilla world (same seed) read 1,100-1,700 copper per 100,000 rock at one spot and ~410-810 at another.

## Caves: how it works (G1.6.1.1)
Made when the chunk is generated, not lazily near players (user, 2026-12-10): cave features and ores, also modded ones,
need the walls in the feature step; ore scanners, drills and map mods read the blocks as they are.
- **When:** `TerrainChunkGenerator.applyCarvers` calls `CaveCarver`, after the ground is filled and before ores and
  features. Deep sections without caves stay a single block type.
- **`CaveField`** (plain Java): noise from seed and world coordinates, sampled on a 4-block lattice in world coordinates
  and interpolated. Nothing depends on chunk order, so caves line up and C2ME is safe.
  - *Storeys:* caves gather around levels 150 blocks apart (..., -150, 0, 150, ...), each drifting up and down by up to 35
    blocks and reaching 36 blocks to either side. Between storeys the rock is solid except for shafts.
  - *Provinces:* a slow noise (1,500 blocks) decides where caves are many, few or none; each storey varies on its own.
  - *Shapes:* tunnels (two noises both near zero), chambers (more and bigger below Y -50), upright cracks.
  - *Shafts:* per 224-block cell and pair of storeys, half the time. Both ends are searched on real tunnels, so a shaft
    always joins two.
- **`WaterGuard`**, one rule for everything that digs: 10 blocks of ground stay over every cave, 12 under a river, lake
  or sea bed. A column also obeys the limit of the ground and water up to 8 blocks beside it, so caves don't break out
  of cliffs or channels. It uses the column itself, every fourth column around it, and blocks along the
  middle of rivers less than 4 blocks to a side (`ColumnSampler.narrowRiverBlocks`): the same set from any chunk. Water
  that was looked at counts 11 blocks far instead of 8, as the shore may lie up to 3 blocks nearer than that block.
  Since G1.6.1.10 also: steep rivers count as narrow ones, a bed counts as deep as the middle of its channel (at most 6
  blocks deeper than the looked-at block), and a dry column within ~5 blocks of a river, low beside a lake or at sea level
  counts as water itself (`Column.waterBeside`), so tips and puddles between looked-at blocks are covered.
  A sea cave, arch or stack ([[Coasts]]) counts as a sea bed at its floor (`ColumnSampler.seaCaveBlocks`), so nothing is dug beside, over or 12 under it; no cave entrance opens within 24 blocks of one.
  Check it with `gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.GuardScan --args="tools/riverscan-areas.txt"`
  (2026-12-17: 290 areas of 496 blocks, none closer than 8 blocks; before, 7 under steep beds, and cave entrances could
  open into puddles).
- **Bottom:** caves at or below Y -490 hold lava. What the others hold: [[#Groundwater (G1.6.3)]].
- **Look at it without the game:** `CaveScan` (test code) prints amounts and speed and draws cross-sections to
  `build/caves`.

## Cave biomes (G1.6.1.4.2)
- `CaveBiomes` (plain Java) picks lush caves, dripstone caves or the deep dark from slow 2D noise (~320-block patches)
  that drifts a little with depth. Only 48 blocks or more under the ground (`COVER`), so the surface biome keeps every
  column's top. Deep dark only below Y -256 (`DEEP_LINE`, about vanilla -32 stretched); lush and dripstone only above.
  Each takes roughly 10% of the deep rock.
- `ClimateBiomeSource.getNoiseBiome` asks it for quarts below sea level, with the ground height from
  `ColumnSampler.surfaceYAt` (cached with the surface biome). The three biomes are in `collectPossibleBiomes`, so their
  feature lists (dripstone clusters, moss, sculk, ...) run, at fitted heights through `OrePlacements`.
- Gotcha: chunks get their biomes from TerrainChunkGenerator.createBiomes, not getNoiseBiome (that one only feeds locate and DH). Both go through ClimateBiomeSource.caveAt; without it in createBiomes the biomes were found by locate but no cave feature ran.
- The rule itself is `ColumnSampler.caveKindAt` (no Minecraft), which `caveAt` calls: a future height-dependent biome goes there. `ChunkCaveBiomesTest` (slow, `testChunk`) walks 49 chunks of seed 8675309 cell by cell over the whole height (-512..2031): cave biomes only 48+ blocks under the ground and below sea level, the ground cell always the surface biome, deep dark only under -256 (G1.6.1.8; 784 columns: lush 6,590, dripstone 9,112, deep dark 19,060 cells).
- The biome fills whole rock, not just caves: it is the biome of the 4x4x4 quart. Mobs and features only show where
  there is air.

## Cave rivers (G1.6.5)
Uncommon underground streams a player can follow from a sinkhole to a cave lake, on foot or by boat.
- **Where (`CaveRivers`):** cells of 1,024 blocks; 40% try. A river lies wholly inside its cell, so a chunk works out one cell (cached)
  and needs no neighbour chunk. The way in: dry, fairly level ground, no water within 24 blocks, limestone or chalk 34-66 blocks down, or shale where a cell has neither
  ([[Rock types]]). From there it walks in steps of 8 blocks: room under the land first, then rock that dissolves, then downhill, then its
  own bends. At least half of it must lie in one of those three, and it must be 240+ blocks long.
- **A stream runs in (`SinkStream`, G1.6.5.1):** each trying cell first goes along its small streams (half-width under 5) for a spot 22-39 blocks from the water, 0-10 above
  it, over limestone or chalk, else shale. Such a sinkhole gets a side arm: a winding channel about 4 wide and 1-2 deep on the stream's own level, its banks sloped
  into the ground and round the sinkhole's rim and turfed again, ending in a fall three wide down the wall. It is all still water held by ground at least as high, so
  nothing flows when a chunk loads. It joins the stream only where the levels match; beside water of another level the ground stays as it is. The stream itself goes on.
  Cells without such a place use the old search, with a spring in the wall.
- **Cheap checks first:** `ColumnSampler.roughSurface` sifts the spots before a column is really sampled. Without it a plan took 0.3 to 1.2 s.
- **Guard:** the finished river is held to `WaterGuard.ceilings` (10 under ground, 12 under beds) with 3 blocks to spare, and cut short or
  dropped where it breaks them. So nothing is checked again when carving, and surface water is never touched.
- **Shape (`CaveRiver`), column by column:** a sinkhole of radius 6.6 with a path winding down its wall (20 blocks a turn) and a thin fall
  from a spring in the wall, 5 under the rim; a pool; a cave with water 4-7 wide and 1-3 deep, a bank on both sides and 5-9 blocks of air; falls of
  2-3 blocks every 32-68 blocks; at the end a lake of radius 12-18 under a dome. "By water" in the scan means a lake or stream
  within 160 blocks.
- **Why the water stays:** every block beside and under it is made solid, also where another cave crosses (`CaveCarver.carveRiver` runs after
  all caves and carvers). At a fall the upper water is one block deep and the drop at least 2: with a drop of 1, vanilla's
  "two still neighbours make a still block" would fill the lower stretch. The falling water is placed in its final state, so nothing has to flow.
- `CaveRiverScan` (test code) lists the rivers of a seed; `CaveRiverTest` checks vanilla's water rules with every untouched block taken as air, and that a player can walk
  the whole way.
- **Measured (2026-12-22, on main with terrain batch 44, 67 km2 round 0,0 per seed):** seed 42: 6, 777: 5, 8675309: 15 rivers (14 in batch 45), 239-582 blocks long, so one per 4-13 km2.
  All pass the water and walking checks. Time, headless: a plan 24-69 ms per trying cell (4,096 chunks; worst 302), 0.15-0.19 ms in a chunk with a river (under 2% of the
  chunks in a cell that has one), nothing measurable in others; working out a chunk's columns takes 0.7-2.3 ms and is unchanged. Placing the blocks is not in these numbers.
- Good ones, way in and end: seed 42 `-1575 72 -1641` to `-1385 14 -1795` (581 long, 10 falls); seed 8675309 `-2968 112 2773` to
  `-2682 49 2734` (582 long, 10 falls).
- **Later features keep off (`RiverKeep`, G1.6.5.1):** `WorldGenRegionMixin` asks before every block a feature or structure sets near a river. Bed and banks take only full
  blocks, the water only water, plants in it and ice, the cave no lava or springs. A refused block stays as it was. Ores write past it, but are full blocks.
  Structures are also moved clear of rivers as a whole ([[Structures]]).
- `/tc locate cave_river` finds the nearest sinkhole within 4 cells (about 4,000 blocks).
- `CaveRiverPlaceTest` puts rivers into made-up ground full of caves with the carver's own `CaveRiver.Reader.place`, then lets lakes, mines and springs loose on them.
- **Measured (2026-12-23, on terrain batch 46, same areas):** seed 42: 6 -> 7 rivers, 777: 5 -> 5, 8675309: 15 -> 18; a stream feeds 1, 1 and 5 of them. All pass the water and
  walking checks. A plan takes 109-189 ms per trying cell (4,096 chunks; worst 1.7 s), 40-135 before; 0.14-0.23 ms in a chunk with a river, as before, nothing in others.
  How the plan time was measured: the end of `CaveRiverScan <seed> 4` (`testq.py run --mem 2`, `-Xmx1700m`) makes a fresh `CaveRivers` and times `at()` for each trying cell, one after another,
  with the regions already loaded; mean and worst wall time. Other jobs kept the processor at 85-100%, both before (worst 0.6 s) and after, so the worst values are rough.
- **Planning made cheaper, same rivers (2026-12-23, terrain batch 47):** worst cell on seeds 42 / 777 / 8675309 1219 / 1895 / 1401 ms -> 914 / 666 / 832, mean 183 / 113 / 224 -> 137 / 43 / 116
  (main, one run each, other jobs running: worst 128-427, mean 27-88). Most of the time went into working out the same columns and the guard's limits again for every sinkhole and way out tried.
  Now a cell keeps the columns it looked at, the limits per chunk and the overhangs (`ColumnSampler.keepLips`), asks for the rock (`soluble`) before it samples a spot, and stops checking a river
  once it is bad too near its sinkhole. `CavePlanProfile <seed> 4` (test code) prints times (best of 3), where they go, and one number over all rivers: unchanged number = unchanged rivers.
  In the batch: 8 / 5 / 17 rivers, 2 / 1 / 4 fed by a stream (the river levels of the batch moved some streams).
- **Planning faster again, same rivers (G5.2.8, 2026-12-23, on terrain batch 48):** nearly all of the time is working out ground columns, the same ones about three times over: checks for strips
  of land in water look up to 11 blocks each way, overhangs ask again with a sampler of their own, and the guard sampled its lattice anew per chunk. Now:
  - `ColumnSampler.Kept` (only after `keepLips`) keeps the ground columns, shared with the overhangs' sampler. At most 32,768, about 7 MB; the largest cell needed 13,500 (under 3 MB). It goes with the planner.
  - `WaterGuard.ceilings` takes the columns the planner has already looked at.
  - `ColumnSampler.close` lists the river pieces in reach of each 16-block tile, so a column skips the far ones. Every sampler has it, so chunks near rivers gain too ([[Chunk filling]]).
  - `CaveRiver.piecesNear`: only the pieces of the cave river that can be nearest to a chunk are looked at.

  Time per trying cell over three rounds of before and after in turns, other jobs running (`CavePlanProfile <seed> 4`, 22-23 cells, best of 3 in each round; the range is over the rounds):

  | Seed | mean, ms | 95% | worst |
  |---|---|---|---|
  | 42 | 111-120 -> 43-49 | 555-668 -> 175-207 | 774-834 -> 207-222 |
  | 777 | 39-49 -> 14-16 | 62-83 -> 27-35 | 633-756 -> 161-190 |
  | 8675309 | 96-123 -> 40-67 | 429-567 -> 175-312 | 464-610 -> 193-345 |

  The rivers are the same, and so are all blocks and surface biomes of 1,964 chunks with a cave river and 768 others (`BlockPrint`, run with the classes of both versions). Left: about 10,000 columns a cell. In a trial, a plain
  cube for `Math.pow(e + 4, 3)` in `sampleHeight` took up to a quarter more off, but it changes the last digits of river levels. Both were looked at in G5.2.10, below.
- What stays in memory: `CaveRivers` keeps the 256 cells asked for last (since G5.2.10; before, all of them): under 100 KB for a river fed by a stream, a few KB for others, almost nothing without a river.
- **Cost of `RiverKeep`:** 0.06 microseconds per block set within reach of a river, 0.001 ms to make for a chunk; without a river near, one check for null.
- Streams running in, sinkhole and end (terrain batch 47): seed 42 `-3308 89 1121` to `-3296 11 1336`, `-2448 154 1840` to `-2472 75 1908`; 777 `-2157 799 -2578` to `-2238 745 -2584`;
  8675309 `3773 88 2175` to `3914 17 2204`, `-119 403 -2443` to `-54 328 -2487`, `-343 515 -3375` to `-374 443 -3357`, `3830 527 564` to `3622 455 529`.
- Not seen in game yet. Far terrain ([[Distant Horizons]]) shows neither sinkholes nor side arms.
- `createBiomes` asks for the regions of the whole cell beforehand, so planning doesn't hold up a worker.
- **Planned in the background (G5.2.10, 2026-12-28), same blocks:** before a chunk's biomes are made, `TerrainChunkGenerator.planRiversAhead` asks for every trying cell within 384 blocks whose regions are
  in memory (`RegionManager.areaReady`; it never asks for a region itself). `CaveRivers.ahead` plans them on one thread of its own, nearest to a player first, with a lower priority than chunks and regions.
  - A cell still in the queue is planned by the chunk that needs it. One under way is waited for, and the waiting chunk raises that thread to normal priority; the next cell sets it back.
  - A failed cell is taken out, and each chunk that waited for it plans it itself. `CaveRivers.stop()` (server stopped) empties the queue; nobody can wait for a cell in it, as only taken cells are waited for.
  - Plans belong to one `CaveRivers`, so to one generator and seed: nothing carries over to another world.
  - Wait of the first chunk in a cell (`CaveRiverWaits <seed> 2 200 2 <regions dir>`: four players a seed flying 200 blocks a second, two rounds in turns, other jobs running), cells flown into: seed 42 (3 cells)
    mean 317-374, worst 494-610 ms -> 0; 8675309 (2 cells) mean 249-295, worst 299-364 -> 0-0.2 ms. The cell a player starts in can still make chunks wait.
  - A plain cube instead of `Math.pow` in `sampleHeight` was dropped: planning 32.6 -> 31.6 and 22.1 -> 21.9 ms a cell (seeds 42 / 8675309), chunks at rivers 10-14% faster to fill, others 1-3%, but it changes river levels.

## Groundwater (G1.6.3)
Rain and rivers feed the rock, the rock holds water above its tight layers, and the caves in it have pools. High and dry land has none for
a long way down.
- **One rule by position (`Aquifers`):** what an open block at (x, y, z) holds (air, water, lava, or "leave the rock") depends on the seed and
  the place only, not on what is a cave there. Cave field, entrances and the biomes' carvers all ask it, so they agree in any chunk order.
- **Pockets:** the ground is divided into areas about 190 blocks wide with winding borders. In each, every cave storey ([[#Caves: how it works (G1.6.1.1)]])
  can hold one layer of water, from a tight floor up to one flat level. Caves that dip into it have a pool, caves over and under it are dry.
- **How much water**, from the simulated land over the area:
  - *Outlet:* water drains to the lowest ground or river in the area, so no level is above it.
  - *Water table:* near the outlet beside rivers, lakes and the sea; elsewhere it falls away from high ground towards sea level, and
    further where little rain falls. Above it everything is dry.
  - *Fill:* rain or a river's leakage, times how much the rock lets through (chalk and limestone most, sandstone, volcanic rock, then basement and
    shale), less in steep country and with depth.
- **No open side:** a dry block beside or under water of another pocket is left as rock, 1-2 blocks thick. Levels go in steps of 6, so
  neighbours often share one and their water runs on.
- **Kept dry:** the surroundings of cave rivers (the stream that runs into one too) and of structure pieces (mines); entrances, except where the cave they lead to has a pool itself.
- **Lava:** deep under Y -180 in volcanic rock a pocket holds a thin lava pool instead.
- `WaterGuard` is untouched: the rule only says what is in blocks that may be dug.
- **Tests:** `AquifersTest` (slow) takes every block as dug, the worst case, and finds no open side across chunk and region borders, round cave
  rivers and round mines; no pocket reaches the ground. The biomes' carvers and real mineshafts only run in the game, so they are not in it.
- **Look at it without the game:** `AquiferScan` (test code): shares per kind of land, pools to visit, time, cross-sections in `build/caves`.

Measured 2026-12-22, main cave field only, 576 boxes of 64 blocks over 15 km per seed. Share of cave blocks under water:

| | 42 | 777 | 8675309 |
| --- | --- | --- | --- |
| all | 13.7% | 13.7% | 13.5% |
| low land, rainy / middling / dry | 20 / 10 / 6% | 18 / 9 / 0.2% | 16 / 13 / 3% |
| mountains, rainy / middling / dry | 12 / 12 / 2% | 16 / 8 / 5% | 12 / 8 / 1% |
| sea and shore | 17% | 18% | 19% |
| caves with any water / over 80% full | 31 / 10% | 30 / 10% | 33 / 12% |

- Highest water under the ground, on average: rainy low land 138-153 blocks, mountains 281-577 (dry ones 361-577). About 1.3% of the cave blocks stay
  rock as walls between pockets; lava pools are under 0.15%.
- Entrances: 4 of 794 have water at the lower end, 2 a bit of wall in the way.
- Time, headless, round 0,0: 0.16-0.21 ms a chunk more, next to 0.5-0.6 ms for the cave field. Not timed in game.
- Pools to visit (water block): seed 8675309 `21 -19 646`, `1299 -20 -2560` and `3879 152 7055` (rainy mountains); seed 42 `-2528 -156 -3141` (big lake
  in a chamber) and `-5700 -56 -3180`; seed 777 `-6362 138 25`. For comparison, dry down to depth: seed 777, dry low land at `4523 -5760`.

## Talks to
- **Reads from** the biomes' feature lists ([[Biomes]]), the ground height and water from [[Chunk filling]]
  (`ColumnSampler`; rivers and lakes are the ones in [[Rivers and lakes]]).
- See [[Map of the mod]].

## State
- Ores, the main cave shapes, entrances, the biomes' carvers and cave rivers work. Cave features and cave biomes work. Groundwater works; not seen in game yet.
- `/tc ores <radius>` counts ore blocks per 100,000 rock blocks in bands that match between a vanilla world and ours.
- Test-only ore mod: `tools/testenv/ore-test-mod` (zip its contents into a jar, pass it with `-ExtraMods`).

### Measured
Checked in game 2026-12-10 (seed 8675309, with Create 6.0.10 and the test ore mod), ore blocks per 100,000 rock blocks:

| Ore, band | Vanilla world | E-rrain before | E-rrain now |
| --- | --- | --- | --- |
| Diamond, bottom quarter of the deepslate | 217-237 | 55 | 233-248 |
| Create zinc, same band | 245-263 | 0 | 249-272 |
| Test ore, deepslate | 150-184 | 60-66 | 154-174 |
| Iron, mountains (vanilla 112-160) | 478 | not measured | 371 |

Generation time didn't change: 289 ocean chunks in 4.24 s, 4.23 s with the old placement.

### Caves: amount and speed
About 1.1% of the rock below Y 60 is open on average (seeds 42, 8675309): up to 2% in cave provinces, under 0.1% outside.
Headless, per chunk: cave field 0.2 ms with few caves, 0.7 ms with many; water guard 0.3-0.5 ms (only in chunks with caves).

Extra time in game against main, 2026-12-11: **about 0.5 ms per chunk (5%)**. Server with C2ME and DH, seed 8675309, 8 fresh
squares of 256 chunks per cell, forceload to all loaded (the polling is in every number; other sessions were running):

| | many caves (x, z 0..767) | few (x 4096..4863, z 512..1279) |
| --- | --- | --- |
| main | 2.32 s a square | 2.43 s |
| with caves | 2.43 s (+0.4 ms a chunk) | 2.56 s (+0.5 ms a chunk) |

The guard first looked at every second column; that cost 1.5 ms a chunk, and 2.7 ms or more in all in game.

**Measured again 2026-12-13 (G1.6.1.5)**, with the biomes' carvers, cave features and cave biomes. `/tc genspeed` sums each
stage's time over all worker threads (CPU ms per chunk; C2ME runs many at once) and gives the wall-clock rate. Server with
C2ME and DH, seed 8675309, a fresh 256-chunk square at x, z 256..511 (C2ME also makes ~320 neighbours):

| ms/chunk | biomes | fill | veins | caves | carvers (guard) | features | all | chunks/s |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| before | 2.97 | 4.60 | 0.98 | 2.95 | 12.06 | 18.03 | 41.6 | 130 |
| after | 2.71 | 3.86 | 0.89 | 2.71 | 5.12 (0.74) | 16.62 | 32.6 | 153 |

Few caves (x 4096.., z 512..) before: carvers 9.1, all 36.4. Two fixes in `BiomeCarvers`: the biome of each carver start
chunk was read by all 289 chunks around it, each a column sample (~4 ms a chunk), now a lossy cache; tunnel starts more
than 96 blocks (`CULL_MARGIN`) above the chunk's highest ground are sent nowhere before their block loops (~3 ms). Cave air
counted in three 16x128x16 boxes with and without the cull: 342/342, 1,875/1,875, 2,366/2,368 (feature noise).
Features (ores tried 16 times each, cave features) are now the biggest stage.

**Feature step (G1.6.1.9, 2026-12-21).** Server with C2ME, no DH, seed 8675309, warm, 256-chunk squares (other sessions were
running, so times are rough). CPU per chunk: vanilla world ~5 ms, ours ~20 ms. Where our time went before the change:
- Making things: ~14 ms wall. Sculk in the deep dark (4-7 ms) and geodes (1.4-4 ms) are the biggest, then tuff blobs (1.5-2.7).
  They cost more than vanilla's because there is up to 8 times as much rock to fill, not because of waste.
- Trying places: about half as much again. ~15,000 heights were picked per chunk for ~800 things placed; cave features
  (counts of 100-250, 8 times each) make up two thirds of it, ores one third.

Culled in `OreTries` / `OrePlacements`: an ore whose whole range starts above the chunk's highest ground (upper iron and
coal in lowlands) is skipped; the number of tries follows the ore's own height range and richest rock (8, not 16, for dirt,
gravel, tuff, ...); tries in the air are dropped before the scan for a cave wall; the rock noise is only read when the
roll falls between the ore's poorest and richest factor (~800 to ~350 reads a chunk).
Effect: trying places costs ~20-35% less, about 1-2 ms a chunk. Four squares each, in turn: 25.4 to 22.7 ms CPU a chunk.
A paired run (each square once per version) gave only ~2% after correcting for load, so count on 2-10%.
Amounts in game, the same seven squares before and after: every ore within 1% in total, within 4% per height band; cave
features placed per chunk within 0.4%. More speed would have to come from sculk and geodes, or from fewer cave tries.

**Amounts per seed (2026-12-13):** the main cave field's open share below Y 60, 169 boxes of 64 blocks over 12 km per
seed: 1.13-1.27% on six seeds, max 4.2-5.6%, a fifth to a quarter of boxes almost empty. So no per-seed target: the
spread between areas (5.5% open near spawn and 2.65% at 4096,512 with the carvers) is the provinces, on purpose; the
biomes' carvers add 2.5-3% everywhere, so no area is without caves. `CaveAmountsTest` (slow) holds this.
In game: about 2.5% of the blocks in vertical slabs at x 0..255 are open; 0.6% of ore blocks touch a cave.
Gaps measured: 14 blocks lowest under dry ground, 33 under water (limits 10 and 12).

## Gotchas
- Anything new that digs must ask `Aquifers.Chunk.at` for each block and leave ROCK alone, or it opens the side of a pool.
- What is kept dry from groundwater must be known in every chunk it can touch, or neighbours disagree: `DryBox` counts a structure only in chunks its whole box touches.
- `forceload add` allows 256 chunks; a 256x256 block square not aligned to 16 spans 289 and fails (when timing chunks).
- Reading blocks right after forceload shows a few cave blocks that change afterwards (chunks not settled): wait ~10 s before comparing worlds.
- Carving must not look at neighbour chunks: at that step they may not be filled yet. Ask `ColumnSampler` instead.
- Noise is zero all over its own grid planes; unturned, tunnels and cracks follow the axes. That's why `CaveField` turns them.
- Shapes thinner than 2 blocks fall apart into crumbs on the lattice, so tunnels and cracks end bluntly (negative width).
- A mod whose height modifier reads absolute Y values it doesn't get from the placement context still gets fitted if they lie in -64..320 (good); one that picks heights in an earlier modifier than the one guessed keeps vanilla heights. No real mod of this kind was found to test with; the logic is unit-tested only.
- The copies exist only in the generator. `/place feature`, recipe viewers and the registries show the original.
- One original must always give the same copy: vanilla sorts and looks up features by equality.
- Calcite strata in the surface band aren't ore-replaceable (as in vanilla), so veins have gaps there.

## Caves: planned parts (G1.6.1.2 to .5)

### Entrances (G1.6.1.2, built)
`CaveEntrances`: one spot per 256-block cell (hashed from seed and cell, cached). Kept only if every column within 40
blocks (8-block lattice) is dry, not river, lake or near the sea, and 4+ above the sea. Gradient >= 0.45 makes a
**mouth** (55% of such cells): a passage falling 5 blocks over 10 into the hill, then a tube to the nearest real cave
block found 16..95 blocks down under the uphill side. Flatter ground makes a **sinkhole** (25%): a 3-4.5 radius pit
14 blocks deep, then a tube to the cave. No cave found: no entrance.
- Carved in `CaveCarver` before the caves, with `WaterGuard.ceilings(..., ground=false)`: the 10-block ground rule is
  lifted inside tubes, the 12-block water rule and its 8-block side reach still hold.
- Lines up across chunks and regions: the entrance is a function of seed and cell; each chunk tests world coordinates.
- **Measured (seed 8675309, 16.8 km2 around 0,0): 21 mouths + 6 sinkholes = 1.6 per km2** (`CaveEntrancesTest` prints
  every spot). Mountains get most mouths; flat dry lowland gets the sinkholes.
- Gotcha: the target is searched from the cave field alone; if the ordinary guard cuts that cave (cliff within 8 blocks),
  the tube can end blind. Rare; seen-in-game check is the checker's.

**G1.6.1.6 (2026-12-12, generator version 21): bigger and commoner**, after the user found none on main. Cells of 96
blocks (spot 16..80 in the cell), dry check 24 blocks on a 4-block lattice, gradient >= 0.3 is a hillside; mouths in 70%
of such cells, sinkholes in 25% of the rest. A mouth is an opening of radius 4..8 cut into the slope (centre half its
radius under the ground, so steep sides get an overhang), narrowing over 8+r blocks to a 2.4..3.6 passage that goes to the
nearest cave, or with no cave near, on 14 blocks into the hill as a blind grotto. Sinkholes r 3..6, a 10-block pit when no
cave is under. Measured (seed 8675309, 16.3 km2): 413 mouths + 145 sinkholes = **34 per km2** (was 1.6).
- Biomes' carvers open at the surface in **open patches**: 64-block squares (whole chunks), 35% of them
  (`WaterGuard.opens`); there `BiomeCarvers.guardCeilings` uses the water rule only, so vanilla ravines and cave tunnels
  break through the ground, never within 12 of water or 8 beside it. Our carving context's `topMaterial` answers empty:
  the dirt under a broken-through grass block stays dirt.
- `/tc locate entrance [mouth|sinkhole]`: nearest one, of that kind if named, within 24 cells (`CaveEntrances.nearest`); open-patch ravines aren't listed.

### Biomes' own carvers, vanilla and modded (G1.6.1.3, built 2026-12-12)
`BiomeCarvers`, called from `applyCarvers` right after `CaveCarver`. Vanilla's loop: every carver of every chunk within
8 chunks may start a tunnel that reaches this one.
- **Biome of a start chunk** comes from the biome source alone (vanilla asks the neighbour chunk), so chunk order
  doesn't matter. Settings come through the generator, so they are the ore-fitted copies (carvers are copied as is).
- **Water guard:** the carvers ask an `Aquifer` what to put in each block. `GuardAquifer` answers from
  `WaterGuard.ceilings` (computed only once a tunnel reaches the chunk): cave air below the limit, lava at or below
  `CaveCarver.LAVA_TOP`, `null` (don't dig) above. So no carver gets within 10 blocks of the ground or 12 of water.
- **Heights:** cave and canyon configs get a copy with `FittedY`: the vanilla height is drawn against a vanilla
  -64..384 context and moved by `OreHeights`; each carver is tried 8 times (`OreHeights.maxStretch`) and tries are
  thinned by the stretch (`OreHeights.fittedStart`), so tunnels per block of rock match vanilla's. Thinned tries get
  y = -1,000,000 and carve nothing. Try 0 uses vanilla's seed; others `seed + index + 7919 * t`.
- **Carving context:** wants a `NoiseBasedChunkGenerator`; we give it one with `NoiseGeneratorSettings.dummy()` and
  override min/depth to the real world. No noise chunk and no surface rule: `topMaterial` is only called when a
  carver breaks through grass, which the guard forbids.
- Generator version 18 (17 is the plan river levels branch).
- Checked in game 2026-12-12 (seed 8675309, 128x128 at 0,0 and 4096,512): 5.5% / 2.7% of rock below Y 60 open (main: 1.1% average; vanilla-style tunnels add a few %). Guard gaps: 11 blocks lowest under dry ground, 16 under water; columns closer than 10 are only entrance mouths (G1.6.1.2). Same blocks when chunks are made in reverse order and across borders. Time per 256-chunk square, region cached: 1.3 s main, ~1.4 s branch (noise).
- Gotchas: carver configs of other classes (modded) keep vanilla heights (-64..320 here), still behind the guard.
  `CaveCarverConfiguration.floorLevel` is package-private: read by reflection.

### Cave features and biomes
**Cave features at fitted heights (G1.6.1.4.1, 2026-12-12, generator version 22).** `OrePlacements` also fits every
placed feature of the steps local_modifications, underground_structures, underground_decoration and vegetal_decoration
that picks its height with `height_range` (geodes, monster rooms, dripstone, glow lichen, lush-cave and sculk patches,
modded ones the same way; surface plants use heightmaps and are left alone). Same copy machinery as ores: range read
against vanilla -64..320, moved by `OreHeights`, tried `ceil(maxStretch)` times and thinned, so amounts per block of rock
stay vanilla's; no rock richness; starts more than 16 above the ground are dropped. Geodes (vanilla -58..30) now reach
down to about -460; lichen and dripstone fill every depth. Opt out: tag `earth_terrain:exact_heights`.
- Gotcha: features that need a cave (environment_scan, surface_relative_threshold_filter) still test the real blocks, so
  they appear where our caves are; geodes and monster rooms need none.

Cave biomes still to do (G1.6.1.4.2). Lush, dripstone and
deep dark need `ClimateBiomeSource` to answer by height, and only well below the ground so surface biomes don't change.

### Order
G1.6.1.1 field, guard and carving (built); .2 entrances; .3 biomes' carvers; .4 cave features and cave biomes; .5 look,
amounts and speed with C2ME and Distant Horizons; then cave rivers (G1.6.5) and aquifers (G1.6.3), both built.

### Scan of openings and the water rule (G1.6.1.7, 2026-12-23)
`CaveOpenings` (test sources) makes real chunks without the game (`HeadlessChunks`: the generator's own fill, ore veins, caves, entrances, vanilla's carvers
and cave rivers; no structures or features) and compares them before and after digging. An opening is 3+ columns where something dug meets the open sky.
`gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.CaveOpenings --args="..."`: `scan <seed> <squares of 256>`, `area <seed> x0 z0 x1 z1`,
`at <seed> x z` (the nearest entrance: blocks dug, and a cut through it).
- Openings per km2, 40 squares each, seeds 42 / 777 / 8675309 (gen 46): 85 / 87 / 113; mouths 21 / 23 / 27, sinkholes 1.5 / 1.5 / 8, carvers 63 / 63 / 77. No mouth or sinkhole is blind;
  a fifth to a quarter of the carver openings have under 60 blocks behind them. Water rule: nothing dug touches surface water, and never under 10 blocks to a bed.
- Not to be compared with the 37 per km2 of G1.6.1.6: that counted only roofed openings of one area.
- Seed 777 mouth -122 158 75 (x y z) is gone: that place is sea floor at Y 56 since the coasts changed. The mouth nearest to it, -61 106 166, is real: 2,291 blocks, 20 down.
- Chunk order (G1.6.1.5): `ChunkOrderScan <seed> cx cz n` makes the same chunks forwards, then backwards on several threads with a new generator: 0 blocks differ in 400 chunks
  (all three seeds at 0,0, where the old difference was, and seed 42 at -4864,-1504). So the one cave_air block of 2026-12-11 does not come from filling, veins, caves,
  entrances, carvers or cave rivers. What is left are vanilla's own steps that write into neighbouring chunks: monster rooms and mineshafts place cave_air and look at blocks a neighbour may
  have changed already, as in a vanilla world. Not proven which: that needs the game, twice the same seed with the chunks loaded in two orders and a list of the
  blocks that differ (`get_blocks_region`), then `/tc structures` and the monster room's spawner near the spot.
- Gotcha: `HeadlessChunks` holds one seed at a time per process, and gives our own biomes the plains' settings (same carvers).

## History
- 2026-12-28 cave river cells planned in the background, chunks flown into no longer wait 0.3-0.6 s for one, same blocks (G5.2.10, feat/cave-river-background)
- 2026-12-23 planning a cave river cell 2 to 3 times faster, worst 0.5-0.8 -> 0.2-0.35 s, same rivers and blocks (G5.2.8, feat/cave-river-speed)
- 2026-12-23 headless scan of cave openings and the water rule, chunk order checked in real blocks, `/tc locate entrance` by kind (G1.6.1.7, G1.6.1.5)
- 2026-12-22 streams run into sinkholes and feed cave rivers, features and structures keep off them, `/tc locate cave_river`, tests of the block placing (G1.6.5.1)
- 2026-12-22 groundwater: pools and flooded parts of caves from rain, rivers, rock and the shape of the land; no generator version bump by itself (chunk fill only) (G1.6.3)
- 2026-12-22 cave rivers from a sinkhole to a cave lake; no generator version bump (chunk fill only) (G1.6.5)
- 2026-12-22 caves, entrances and carvers keep away from sea caves (G1.7.2.1.2)
- 2026-12-21 fewer ore and cave feature tries, same amounts; no generator version bump (chunk fill only) (G1.6.1.9)
- 2026-12-19 cave limits count from the ground under an overhang, not from its top (`CaveCarver.groundBelow`, `Column.groundY`, G1.9.8)
- 2026-12-17 water guard: at least 8 blocks under steep river beds and beside small tips of water; no generator version bump (chunk fill only) (G1.6.1.10)
- 2026-12-15 water guard: shores of wide rivers between two looked-at blocks, and streams 2-4 blocks wide, no longer missed; no generator version bump (chunk fill only) (G1.9.13)
- 2026-12-13 biome carvers 12 -> 5 ms a chunk (start biome cache, cull of starts high above the ground); /tc genspeed; amounts per seed measured (G1.6.1.5)
- 2026-12-13 ores whose mod picks heights with its own placement modifier are fitted by guess (G1.6.7)
- 2026-12-12 cave biomes (lush, dripstone, deep dark) well below the ground; generator version 26 (G1.6.1.4.2)
- 2026-12-12 cave features (geodes, dripstone, lichen, monster rooms, modded) at fitted heights; generator version 22 (G1.6.1.4.1)
- 2026-12-12 the biomes' own carvers, vanilla and modded, behind the water guard at fitted heights; generator version 18 (G1.6.1.3)
- 2026-12-12 big copper and iron veins, vanilla's rules on our rock (G1.6.6)
- 2026-12-12 natural entrances: hillside mouths and sinkholes, generator version 16 (G1.6.1.2)
- 2026-12-11 main cave shapes, made with the chunk; water guard; generator version 14 (G1.6.1.1)
- 2026-12-10 ores fitted to the world's height, modded ones too (G1.6.2); cave design

**Checked in game (2026-12-12, G1.6.1.6):** seed 8675309, 512x512 at 0,0 (get_blocks_region scan): hillside/overhang openings (air under a roof next to sky-open ground, clusters of 3+ columns) 37 per km2 against 33 per km2 in a vanilla world of the same seed and area (vanilla there is flatter); seed 777 gave 35 per km2. Surface water had no air under or beside it (the only 2 hits were open sky on a river bank). Gotcha for such scans: underground water in caves (waterfalls in cracks) looks like river water; filter to water with nothing solid above it.

- Checked in game 2026-12-12 (seed 8675309, gen 22): amethyst geodes at Y -184..-196, glow lichen down to -385 and up to Y 322 inside mountains. Dripstone does not appear yet because it is only listed by the dripstone biome (G1.6.1.4.2). A slot-3 viewer needs 10 GB free; geode checked as text with get_blocks_region.
- 2026-12-13 unit test of a chunk's biomes below the ground; the cave rule moved to `ColumnSampler.caveKindAt` (feat/cave-biome-test, G1.6.1.8)
