---
status: partial
tasks: [G1.6.4, G1.5.5.15]
code: [gen.structure.StructureFit, gen.structure.StructureRules, gen.structure.StructureGround, gen.structure.StructurePads, gen.chunk.StructureWater, debug.StructureCount, mixin.StructureMixin, mixin.JigsawStructureMixin, mixin.MonumentBuildingMixin, mixin.OceanMonumentStructureMixin]
spec: ["Underground: structures made with the chunk"]
updated: 2026-12-22
---
# Structures

## What it does
Villages, temples, monuments, trial chambers and all other structures, vanilla's and other mods', stand on or in our ground
instead of vanilla's. Minecraft still decides where they start and builds them; we check, move or leave out each start.

## How it works
The rules look at what a structure says about itself (generation step, terrain adaptation, kind of pieces), never at its name.

1. **Start depth** (`JigsawStructureMixin`). A jigsaw structure that doesn't start on the surface gives a height for vanilla's
   world. Below 0 it is stretched with `OreHeights`, as for ores (-64..0 becomes -512..0); 0 and up stays. If its biome isn't
   there, it looks further down in steps of 32: ancient cities find the deep dark (below -256, [[Underground]]) this way.
2. **Every start is fitted** (`StructureMixin` on `Structure.generate`, then `StructureFit`), only in our generator:
   - *Underground* (step or adaptation says so, and it doesn't start on the surface): moved down until every piece has 8 blocks
     of ground over it, the sea floor included; left out if that would reach the world's floor.
   - *Made for a fixed height in the sea* (monuments, 39): let down to the middle of the sea floor under it. Left out where
     that floor drops more than 24.
   - *Surface*: no piece on a river or lake, none from land out into the sea, and level pieces at most 7 blocks off the ground
     (4 without terrain adaptation; a buried one may lie as deep as it likes). Old-style buildings that look for the ground
     themselves (temples, huts, igloos, mansions) get at most 5 blocks of drop, or a quarter of their width.
   - If its own chunk has no such place, the 4 flattest of the places 1 to 6 chunks away are laid out; else it is left out.
   - *Cave rivers* ([[Underground]]): an underground structure whose pieces come within 3 blocks of one (9 with a terrain adaptation) moves further down until it is
     clear, else up, else it is left out (`StructureRules.clear`). A surface one doesn't stand on a sinkhole or its stream.
3. **Ground under houses** (`StructurePads`, in the chunk fill): vanilla's "beard" works on its noise, so here it did nothing.
   Under a level piece the ground now meets its floor, at most 9 blocks up or down, and it is the slope's own again 8 blocks on.
   Not in water or on overhangs, and a bank isn't cut below the water beside it. The mountain keeps its shape.
4. **Caves round structures** (`StructureGround.afterCaves`, after the carvers): vanilla's own beard numbers close caves round
   strongholds and trial chambers and clear the cavern of an ancient city. Caves right under a house are closed.

## Audit (2026-12-22)
`/tc structures 5000`, seed 42 round (0,0): 100 km2, about 70% sea. Vanilla: `large_biomes`, seed 42, 25 km2, nearly all land, so
compare surface ones per km2 of land only. "Before" is terrain batch 45.

| Structure | Vanilla per km2 | Before | Now | Before: what was wrong |
|---|---|---|---|---|
| Villages | 0.52 | 0.32 | 0.25 | level pieces 7 (worst 31) blocks off the ground |
| Pillager outpost | 0.08 | 0.14 | 0.09 | the same |
| Desert pyramid | none met | 0.01 | 0.01 | on drops of up to 39 blocks |
| Jungle temple | 0.72 (large jungle) | 0.06 | 0.05 | on drops of 13 to 20 |
| Igloo | none met | 0.06 | 0.06 | small drops, fine |
| Swamp hut | none met | none met | none met | our swamps are small; rules cover it |
| Mansion | 0.04 | none met | none met | dark forest is rare; rules cover it |
| Trail ruins | 0.56 | 0.34 | 0.34 | fine (buried); a tenth stood out by 16 blocks, now 6 |
| Ruined portals | 2.2 | 2.4 | 2.4 | fine: they look at the ground themselves |
| Buried treasure | none met | 0.33 | 0.33 | fine, at our beaches |
| Ocean ruins | 0.80 | 5.3 | 5.3 | fine, on our sea floor |
| Shipwrecks | 0.44 | 3.7 | 3.7 | fine; more sea than in the vanilla sample |
| Ocean monument | none met | 1.45 | 1.26 | all at 39: 158 blocks above the sea floor, on pillars |
| Mineshafts | 12.4 | 13.8 | 13.6 | 1 in 7 reached out of the ground or hung in the sea |
| Stronghold | 0.12 | 0.08 | 0.08 | caves cut through it |
| Trial chambers | 2.3 | 3.4 | 3.0 | all at -53..-30; nearly half hung in the deep sea |
| Ancient city | 2.35 | **0** | 3.0 | asked for the deep dark at -27, ours starts at -256; would have been solid rock |

Biome tags were already right: our ten biomes are in the tags they fit.

Measured in made chunks (`/tc structures built`), share of the footprint of level pieces with no solid block under it: plains village
(1900,180,1204) 42.9% before, 1.4% now; taiga village (888,195,-2677) 0.1% now. Seed 777 gives the same picture (296 cities, 145
monuments, 30 villages, none more than 7 off). Chunk time round that village: 48.6 ms before, 48.3 now; the start step
0.30 ms per chunk before, 0.40 to 0.54 now (it lays out the cities too).

## Places to visit (seed 42)
As of terrain batch 46 (the shared climate moved biomes, so the villages of the first list are gone; `/tc structures 5000`).
Taiga villages (1670,220,762) on a slope, (2032,95,97), (1347,279,1351), (635,145,-2096). Savanna (-2395,113,-2124), (-2134,251,2357). Plains, high up (1642,649,2740).
Outposts (1624,655,2936), (-216,733,3753). Ancient cities (114,-301,-325), (-174,-304,582), (1980,-298,1216). Trial chambers (238,-240,114). Stronghold
(1696,-471,753). Monument (-176,-87,-224). Jungle temple (-2761,64,1030). Igloo (3075,60,3123).
Made in game: round those three cities 17,600 water blocks, 12 single ones with an open side at 12 places (probably vanilla springs), no open pool. Under the village at
(1670,220,762) one small house, at (1681,267,766), still has air up to 3 deep under half its floor.

## Talks to
- [[Chunk filling]]: `TerrainChunkGenerator.fill` asks for the pads, `applyCarvers` ends with `afterCaves`.
- [[Underground]]: `OreHeights` for depths, `CaveBiomes` for the deep dark. [[Rivers and lakes]]: `StructureWater`.

## Gotchas
- `/locate` gives the chunk a structure belongs to; it can stand up to 6 chunks from there (a village 3), or be left out.
- An ocean monument is one piece with its rooms inside, and vanilla lays it out again at height 39 each time its chunk is loaded.
  Two mixins move the rooms along and put it back; so it can't be moved sideways either.
- Moving a jigsaw piece doesn't move its junctions: make them anew (`StructureFit.move`).
- Older vanilla pieces wait at 64 or 90 until they are built: that is no real height.
- `/tc structures <radius>` makes no chunks and also works in a vanilla world (slower: 2500 there takes 13 s, 5000 here 30 to 50 s).
  `/tc structures built <chunks>` makes them and writes to the log; `/tc genspeed` has a line `structure_ground`.
- A city's cavern reaches 8 blocks past its pieces, so groundwater ([[Underground]]) stays that far away (`Aquifers.DryBox.round`), and rock is
  only cleared where `Aquifers.Chunk.mayClear` says so: not beside a pool, not round a cave river. A terrace is never cut down to a pool.
- Terraces are only in made chunks: `ColumnSampler`, `getBaseHeight` and far terrain ([[Distant Horizons]]) show the slope without them.

## Not done yet
- Mineshafts and strongholds are spread over a depth five times vanilla's, so digging meets them less often.
- Structures of real mods haven't been tried in a game; a mod's own structure type is only stretched by a guess, as its ores are.
- Not looked at in the game yet: only measured with text tools.

## History
- 2026-12-22 structures keep clear of cave rivers (G1.6.4.1)
- 2026-12-22 caverns and terraces no longer open the side of a pool (terrain batch 46)
- 2026-12-22 made (G1.6.4): audit, fitted starts, ground under houses, caverns, `/tc structures`
- 2026-12-09 villages kept off river and lake water (G1.5.5.15, was in [[Rivers and lakes]])
