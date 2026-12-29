---
status: checking
tasks: [G1.4.1, G1.4.3, G1.4.8.2, G1.4.13, G1.4.14, G1.4.15, G1.4.16, G1.4.17]
code: [gen.core.Biomes, gen.core.BiomeId, gen.chunk.ClimateBiomeSource]
spec: ["Biomes"]
updated: 2026-12-28
---
# Biomes

## What it does
Picks a vanilla biome for every cell from the finished maps, so forests, deserts, snow and peaks sit where the
climate and height say they should, and clashing biomes never touch.

## How it works
- `Biomes`: a temperature × rain grid for lowlands and hills, then height rules (peaks, slopes, meadow, grove),
  water (ocean kinds, river, beach, stony shore) and the neighbour rule (no desert next to jungle).
- `Biomes.treelineBelt` (after assignment): cells near snow (Chebyshev cell distance) step one climate class at a time. Temperate: taiga within 2. Hot: taiga within 1, forest within 3. Jungle adds sparse jungle within 5. So snow meets spruce, spruce meets oak, oak meets the hot biome (G1.4.4.3).
- `ClimateBiomeSource` hands them to Minecraft from the region maps. Near borders, biomes come from either region in noise patches ([[Regions and borders]]).
- `ColumnSampler.ditherCell` picks the map cell for a block: two octaves of low-frequency noise (amplitude `CELL_WARP` = 0.9 cells, scale 3.5 cells) bend the cell grid, then a per-block hash ragged-edges it. Without the warp, patches look square from the air (G1.4.4.2).

## Reference
Real-world rules and numbers to check against: [[How to check biomes]] (`vault/Reference/Biomes/biome-rules.json`), background in [[Biome reference bank]].

## Talks to
- **Reads from** [[Climate]], [[World generation pipeline]] (height, slope), [[Rivers and lakes]], [[Oceans]].
- **Feeds** Minecraft (vegetation, mobs, colours), [[Chunk filling]] (surface blocks, snow).

## State
- Works: biome rules and neighbour smoothing.
- Being checked (check/biome-match, G1.4.3): snow only in snowy biomes, spruce treeline belt, no clashing biomes at region borders (generator version 6).

## Gotchas
- `mergeTinyPatches` runs after the treeline belt, so it must not undo it: the merged biome has to fit every cell the patch touches, diagonals included. With side neighbours only, a tiny taiga belt patch merged into rainforest that touched grove at a corner (G1.4.4.6, seed 8675309 (8510, 438)).
- The neighbour rule (`Biomes.neighbourRule`) almost never fires: temperature and rain are blurred before binning, so real regions have no >2-step jumps even before it (`BiomeNeighbourRuleTest`, G5.5.3). It is a safety net; its test uses a synthetic jump.
- `Biomes.between(a, b)` at region borders: when no single biome fits both (snow against desert, badlands, savanna), it returns the step next to `a`, so the snow side turns taiga and the hot side forest or plains: a two-step band (G1.4.4.1). Jungle against snow is four classes apart: the middle of the band (other regions' blend weight >= 0.4) takes `Biomes.middle`, a biome that fits both steps (e.g. sparse jungle | forest | taiga), so it becomes a three-step band (G1.4.4.5).
- `BiomeGridWarpTest` measures how biome edges bunch on cell boundaries (peak/mean of edges by x mod cell): about 1.5 with no warp, 1.04 with it.
- Vanilla jungle lists ocelots under `monster`; NeoForge warns about that for mod biomes, so `make_biomes.py` moves them to `creature` (cloud_forest). Regenerate the JSONs with the script, don't hand-edit them.

- Stray tiny patches (G1.4.6): after the treeline belt, `Biomes.mergeTinyPatches` gives a climate-grid biome patch of fewer than 8 cells (32x32 blocks each) the most common biome around it, if that fits everything the patch touches; repeated until nothing changes (a few passes). Shores, water, peaks and other non-climate biomes stay; patches on the map edge stay.

## Audit 2026-12-12 (G1.4.7)
`gradlew runBiomeAudit --args="42 12345 8675309 777"` samples every 64 blocks over 24x24 km per seed (141k columns) and counts rule breaks with an example point; `-PauditMain=com.earthterrain.gen.chunk.BiomePeek --args="<seed> <x> <z>"` prints a 17x13 biome grid (16-block steps) around a point.
- **Holds:** no snowy biome in warm places (t > 0.45 below y140), no desert/jungle/savanna in the cold (t < 0.3), no snow beside desert/jungle/badlands, rain fits everywhere (< 10 off per seed), BiomeMatchTest and the other biome tests pass. Hot-climate forest (t 0.72) is the treeline belt, intended.
- **Found (filed as G1.4.7.x):** forest next to jungle, 1-6 points per seed, at or near region borders (seed 777 (-608,-4128), (-4256,-544); seed 8675309 (8544,5984)); about a third of river-biome samples sit on dry ground away from the channel, up to y300 (seed 777 (-11552,-12000)); stony peaks on low ground (y55-y105, 13-47 points per seed, seed 777 (-12000,-10976)); beach/stony shore under 15 blocks of sea (20-60 per seed) and ocean biome on dry ground at y64-71 (~0.2%).
- **Not checked:** in game (snow cover against the weather's seasonal snow, trees and ground blocks per biome): no slot used.

## Column check (G1.4.7.1-4, 2026-12-12)
- The world's biome source uses `ColumnSampler.surfaceBiomeAt`: the map biome checked against the column's real ground and water (`Biomes.refine` / `needsLand`). Shore under >3 blocks of sea becomes sea; sea biome on dry ground y65-70 becomes beach (stony shore if steep); dry river biome, beach above y75, peaks below y110 and sea above y70 take the most common land biome within 3 map cells (climate grid if none). Results cached per thread (256 slots).
- `Biomes.jungleEdge`: jungle cells touching a clashing biome (hot forest, GRID[3][2]) become sparse jungle where that fits. Generator version 18.
- Audit after (seeds 42, 777): dry river 1548/1732 -> 300/275; beaches, shores, sea, peaks 0; forest/jungle 1 left (777 (-608,-4128), cross-region). Seeds 12345/8675309 not re-run.
- Gotcha: `refineBiome` needs the last `biomeAt` call to be for the same column (uses its region and cell).

## Patch audit and fixes (G1.4.7.6, 2026-12-12)
- The 64-block audit missed what players see because (1) its neighbour rule used `incompatible`, which ignores biomes without a climate class (windswept forest, which shows spruce, next to savanna/badlands was never flagged), (2) it had no patch rule at all.
- `BiomePatchAudit` (test source): `gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BiomePatchAudit --args="42,12345,8675309,777 6000 16"` samples the world biome every 16 blocks over 12x12 km and reports never-touch pairs (warm-dry or tropical next to spruce/boreal/snow, from [[How to check biomes]] `biome-rules.json`) and stray patches (8-connected, zonal < 49 cells, belt < 8 cells; `islet` = mostly bordered by water or shore, not counted). Each hit is tagged map / refine / blend / between. `BiomeHowPeek` prints a grid with that tag; `MapPatchPeek` counts small patches left in the region maps.
- Causes found and fixed: windswept forest (spruce) was placed on hot hills next to savanna and badlands, now only where the temperature bin is <= 2, and it has a climate class (taiga's) so clashes see it; badlands vs desert flipped cell by cell on rough ground, now decided on height blurred over 3 cells; the tiny-patch merge only removed patches < 8 cells and only when a neighbour fitted everything, now < 49 for zonal biomes (8 for belt biomes), takes the neighbour with the fewest clashes, and runs again after the treeline belt and jungle edge; at region borders the two regions' biomes were interleaved with a 28-block noise, making salt-and-pepper over the 320-block blend band, now ~150-block patches with a ragged edge. Generator version 20.
- Result (4 seeds, 12x12 km): never-touch 0-17 -> see Changelog/board; stray patches ~15000 -> 580-1255 per seed (rest: treeline taiga rings, mountain belts, refine and blend specks).
- Gotcha: `highLowland` in the old audit (lowland biomes above y200) is thousands per seed and was already so; high plateaus keep their climate biome.

## Leftovers (G1.4.7.2, G1.4.7.7, G1.4.7.8, 2026-12-12, generator version 25)
- Dry river biome: `refineBiome` let river biome stay on dry columns flagged as lake (lake banks); now only river or wet columns keep it. `runBiomeAudit` dryRiver 190-470 -> 0 on all 4 seeds.
- `Biomes.clashStep` (last step of `assign`): a hot-class cell within 2 cells of a boreal/snowy cell becomes forest. 2 cells, because the cell warp (`CELL_WARP` 0.9) can put cells 2 apart side by side. Never-touch 1 -> 0 on seed 777.
- Desert and badlands use a patch minimum of 244 cells (~0.25 km²) in `mergeTinyPatches`: thin badlands strips at hill feet (user's seed -3294494826543464997 (2065, 58)) merge into the biome around them.
- Strays left: 551-1224 per seed (was 580-1255), mostly treeline rings, mountain belts and windswept hills specks; not fixed.
- Gotcha: `testgame` viewer tools fail with "auth token" after the viewer is relaunched while the MCP stays connected; the MCP needs a reconnect.

## Audit against the biome rules (G1.4.8.1, 2026-12-20)
- `runBiomeAudit` now also checks `biome-rules.json` (test class `BiomeRules`, about 3 min per seed): distances (rule 2), patch size and islands (4), transition widths and belts (5), shares of land (6) of [[How to check biomes]]. It samples every 32 blocks (one cell) over 24x24 km; the older checks still use every 64. Each line gives error or warn, places (connected groups), samples and the worst point. All numbers and biome lists come from the json.
- How it measures: the room between two biomes is the sample distance minus one step (side by side = 0). A patch that touches the scan edge, or borders mostly water, shore or peaks, is skipped. `_lowland` transitions only count ground up to `lowland_max_y` (150). A belt is too wide only when no water lies within the limit plus about one step.
- **Our biomes broke rules** before G1.4.8.3 (distances are fixed, see below; the rest still stands) (seeds 42 / 777, places below half the minimum): desert-taiga 6 / 6, badlands-taiga 2 / 4, desert-snowy 2 / 0, jungle-snowy 1 / 6, jungle-desert 0 / 2, savanna-taiga 3 / 4; closest is badlands-taiga at 40 blocks (777 (-8576,-8096)). Transitions too narrow (fixed since, G1.4.8.4 below): forest to steppe 68 / 20, steppe to desert 44 / 15, rainforest to savanna 21 / 33, treeline 19 / 74. Snowy 1.8% and taiga 3.7% of land on seed 42 are under target; all shares fit on 777.
- Gotcha: many islands are single-cell specks, and sparse jungle (rain class 4) inside savanna or forest, or cold steppe (rain class 0) inside wetter biomes, counts as an island by rain class alone. Distances ignore what lies between, so a sea or a mountain side counts too.
- Gotcha: `BiomePatchAudit` (every 16 blocks, with the cause of each stray) keeps its own copy of the 8 and 49 cell limits.

## Gaps between far-apart biomes (G1.4.8.3, 2026-12-21)
- `BiomeGaps` (gen/core), called by `ColumnSampler.biomeAt` on the drawn biome: taiga near desert (512 blocks), badlands or savanna (384) becomes forest, or windswept forest within 3.5 cells of snow or alpine tundra, or windswept hills where it is colder than about 0 C; jungle near snow (1024) or desert (512) becomes sparse jungle; desert near snow (768) becomes mediterranean scrub. These are half the rule minimums (where the audit gives an error) plus about 5 cells for the cell warp, and a noise lets the edge wander outward.
- Why it was needed: the in-between band at region borders put taiga beside badlands; a region can't see the desert its neighbour draws; and the neighbour rule in `Biomes` allows any climate jump across a 250-block height step (jungle or desert below a snowy mountain).
- It looks across region borders: distance maps per region (made on first use, not saved), only over the cells that region can draw (its square plus 16 cells). Taiga, jungle and desert columns within 42 cells (1344 blocks) of a border therefore need the neighbour region, a little more than the 480 blocks the blend needs.
- Gotcha: `m.biome` (region map, `runGenTool` maps, weather) is still without the gaps. For maps with them use `BiomePairProbe` (test class): it keeps regions in `build/probe`, so a biome change is checked without generating them again, and it names the cause of each close pair. Delete `build/probe` when an earlier step changes.
- `Biomes.landFor` (thin strips among bare rock with no land biome near) gives scrub or windswept forest, never desert, savanna or taiga specks.

## Cold high ground below the snow line (G1.4.10, 2026-12-21)
- `Biomes.aboveSpruce`: spruce (or cold steppe where dry) climbs to about -5 C (`SPRUCE_LINE`, t 0.2). Above it: by slope smoothed over the neighbour cells: bare rock where steep (> 0.85), windswept hills where rough (> 0.5) or dry (rain < 0.27), alpine tundra where gentle and coldest (t < 0.09), meadow where wet (rain > 0.38), else tundra on gentle ground and hills on the rest.
- No line at one height: the spruce line climbs in hollows, drops on ridges, and all limits wander with noise. Below h 260 it fades out, so low ground keeps its climate-grid biome.
- Why: since the snow line (G1.4.9) all cold ground below it became alpine tundra, with no lower temperature limit: 12-26% of land and up to 75% of a height band.
- Gotcha: the tiny-patch merge could turn small patches far below the snow line into the snow beside them; it now never joins ground where snow may not lie to a snowy biome.
- Good places to look: seed 42 (2048,6144), seed 777 (-13312,-10240), seed 8675309 (-14336,-13312).

## Islands on high ground (G1.4.11, 2026-12-22)
Cold steppe counts as rain class 0 and taiga as 3, so any steppe enclosed by taiga (or the other way round) fits nothing around it. `mergeTinyPatches` now also takes such an island of cold steppe, taiga, meadow or alpine tundra up to `ISLAND_CELLS` (244 cells, 0.25 km²); a patch with one fitting land neighbour, or windswept hills beside it, stays.
- Samples in islands (24 x 24 km, seeds 42/777/8675309): cold steppe 1374/266/633 -> 777/63/368, taiga 197/229/3575 -> 45/27/2589. Alpine tundra's share is the same (1.25/5.38/0.84%), and the distances between far-apart biomes too, apart from warnings on seed 42: two more places for savanna-taiga (384 -> 409 samples), and more samples for desert-taiga (714 -> 762, same 24 places).
- The number of places hardly drops: most of what is left are specks of a few cells from the drawn borders (G1.4.8.5).
- Compare: `BiomePairProbe` with `islands=0` before the seeds switches the merge off.

## Belts between neighbours (G1.4.8.4, 2026-12-22)
Also in `BiomeGaps`, on the drawn biome, so belts run across region borders. What gives way, and to what:

| Where | Gives way | Belt | Reach |
|---|---|---|---|
| birch or dark forest beside plains | plains | forest | ~11.5 cells |
| forest beside desert or badlands | forest | plains under t 0.58, scrub to 0.72, savanna above; birch and dark forest get plain forest behind that | ~11.5 cells each |
| jungle beside savanna | savanna | sparse jungle | ~7 cells |
| spruce (taiga, snowy taiga, grove) beside snowy slopes | snowy slopes | meadow, alpine tundra only where rain < 0.28; snowy plains if that spruce is snowy too (G1.4.8.6) | ~2.7 cells |

- The reach wanders outward by up to 15%. The two lowland forest belts narrow from h 120 to 40% of their width at h 420, where the climate changes faster too.
- The commoner side gives way: the first try took the ground from birch, jungle and grove, and each lost half its area or more.
- Audit on generator version 42, places (samples), belts off -> on, seeds 42 / 777 / 8675309: forest-steppe 65 (1920) / 23 (609) / 92 (2636) -> 8 (34) / 0 / 0; steppe-desert 36 / 11 / 34 -> 0; rainforest-savanna 16 (262) / 28 (330) / 79 (695) -> 0 / 1 (5) / 2 (28); treeline 24 (246) / 70 (1326) / 29 (529) -> 0 / 12 (14) / 7 (11). No distance errors.
- Share of land, same seeds: plains 15.4 / 7.3 / 17.0 -> 12.2 / 6.7 / 13.7% and birch 4.4 / 3.9 / 5.1 -> 3.8 / 3.0 / 4.2% (now forest), scrub 2.6 / 1.9 / 1.8 -> 4.6 / 3.3 / 3.1% (the steppe before deserts), savanna 8.7 / 11.1 / 12.1 -> 8.5 / 10.6 / 10.9% (now sparse jungle), snowy slopes 1.3 / 4.3 / 2.5 -> 1.2 / 3.5 / 2.2% (now meadow). Alpine tundra 1.27 / 5.36 / 0.84 -> 1.31 / 5.50 / 0.87%; jungle, grove, taiga and desert unchanged.
- Gotcha: a belt can leave scraps of the side that gave way, so small patches and islands (rule 4 errors) go from 889 / 930 / 837 to 944 / 1081 / 977 places. Small snowfields shrink for the same reason. Tried: no belt round birch, dark forest and jungle patches under 49 cells. It left as many scraps (941 / 1084 / 977) and brought narrow transitions back, so it is not in.
- Not done: taiga beside snowy plains (boreal to tundra, 0 / 3 / 10 places): snowy taiga between them would put snow on ground where `snowAllowed` says no.
- Compare: `BiomePairProbe` with `belts=0` or `belts=1` before the seeds; with `belts=0` a `seed,x,z,name` map shows without (left) and with (right) the belts. Good places: seed 42 (-6240,-2336), 777 (-800,-5728), 8675309 (3968,-6016).

## Scraps in snowfields (G1.4.8.6, 2026-12-22)
Three causes, seed 42 about (0,18000); look with `SnowScrapScan` (`"42 out.png 0,18000,6000"`):
- **Region borders** (most of it): one region had snow, its neighbour none, and the blend band drew them in ~150-block patches. Now `ColumnSampler.snowRegion`
  blends the sea-level temperature of the regions, and `Biomes.TUNDRA` (0.2) on that is one snow line. Not above h 637, where height decides.
- **Green belt between white biomes**: the treeless belt also ran between snowfields and snowy taiga or groves. It is snowy plains there; meadow or tundra only beside taiga.
- **Small scraps in a region**: `Biomes.snowScraps` covers snowless patches of any mix under 96 cells with snow round two thirds of them, if it is at most
  0.03 warmer than the tundra limit or 40 blocks under the snow line. Valleys that are warmer or lower stay green.
- Scraps of 0.004-0.07 km2 in the 6 x 6 km there (samples every 16 blocks): 1045 -> 333 samples; what is left is mostly one valley of 0.06 km2. In 16 x 16 km round 0,0, all sizes,
  seeds 42 / 777 / 8675309: 284 / 1015 / 129 -> 197 / 385 / 52.
- Shares of land, same seeds: alpine tundra 1.30 / 5.41 / 0.87 -> 1.27 / 5.29 / 0.83%, meadow 3.48 / 6.42 / 1.17 -> 3.39 / 5.85 / 0.93%, snowy plains 0.00 / 0.06 / 0.52 -> 0.11 / 0.69 / 0.80%; the rest within 0.1.
- Region time unchanged (seed 777: 1967-2045 -> 1800-2007 ms, biome step 59-66 -> 55-62 ms).
- Gotcha: the white belts are narrow, so the audit counts some as snowy plains islands or small patches (rule 4); they lie between other snow and do not show.

## Chunks store the checked biome (G1.4.13, 2026-12-22)
Until now chunks stored the drawn map biome (`biomeAt`), while `/locate`, structures and the surface blocks used the checked one (`surfaceBiomeAt`), so
the column check never reached grass colour, plants, mobs, snow and weather. Now `ColumnSampler.chunkBiomes` stores the checked biome, at the middle of each 4 x 4 blocks as the biome source does.
- **What the check changes** (`ChunkBiomeScan count`, 100 windows of 512 blocks over 24 x 24 km, columns that differed; after: 0):

| Correction | 42 | 777 | 8675309 |
|---|---|---|---|
| river biome on dry ground: land biome nearby | 24902 | 23152 | 13056 |
| sea biome on dry ground to y70: beach or stony shore | 2132 | 1831 | 5041 |
| sea biome on higher ground: land nearby | 2173 | 1280 | 2034 |
| shore under more than 3 blocks of sea: sea | 1967 | 885 | 1341 |
| beach above y75: land nearby | 1886 | 2097 | 4892 |
| backswamp of a floodplain: swamp, mangrove or bog | 1561 | 1091 | 2531 |
| peak below y110: land nearby | 1443 | 1562 | 286 |
| **all, of 1638400** | 36064 (2.2%) | 31898 (1.9%) | 29181 (1.8%) |

  Sea made by waves (coves, stacks) was already stored right (G1.7.2.1.9). Commonest pairs: river to taiga, windswept hills, snowy slopes; ocean to beach; forest or birch to swamp.
- Snow now reaches the banks of streams in snowfields; before, the river biome kept a 32-block strip bare.
- Biome stage timed again on terrain batch 48 (2026-12-23, `ChunkCost`, two rounds in turns with the old rule, `-Dstored=map`, other jobs running): 0.1-0.45 ms a chunk with the checked biome, 0.15-0.4 with the map's, so the check costs nothing one can measure.
- The biome stage samples the ground once per column. The cache of `surfaceBiomeAt` put 4 of a chunk's 16 columns in shared places, so the cave biomes sampled them again for every section.
- Rivers with a land biome and sea biomes on dry ground at y62-64 were left then; fixed in G1.4.15 and G1.4.16 below.
- Look: `ChunkBiomeScan map <seed> out.png x,z,size` (before left, now right, water darker). Places: seed 42 (2584,10265) swamps by the oxbow lakes; 8675309 (-6014,-3700) beaches; 777 (-5790,-3422) stream in snow.

## River water and the waterline (G1.4.15, G1.4.16, 2026-12-23)
- River and lake water (also delta branches) has the river biome, or the new `FROZEN_RIVER` (vanilla `frozen_river`), whatever the 32-block map cell says. Chosen per column at the
  end of `ColumnSampler.sampleHeight` by `Biomes.river`: frozen where the land beside it may carry lasting snow (`TUNDRA` at sea level, or above `SNOW_LINE` and cold), from
  the height of the water and the blended sea-level temperature only. Both are smooth and change one way down a river, so it switches once, not cell by cell.
  Water keeps a sea biome where the map has the sea (tidal river mouths), and floodplain ponds keep their swamp.
- Any dry ground up to y70 with a sea biome becomes beach (stony shore if steep), now also at y62-64.
- `RiverBiomeScan count <seed>` (100 windows of 512 blocks over 24 x 24 km, 1638400 columns of the 4-block biome grid), before -> after:

| | 42 | 777 | 8675309 | 12345 |
|---|---|---|---|---|
| river and lake columns with a land, shore or snowy biome | 17050 -> 0 | 32326 -> 0 | 13625 -> 0 | 35339 -> 0 |
| ice side by side with open river or lake water | 2 -> 0 | 2632 -> 8 | 1313 -> 82 | 3993 -> 7 |
| open water with only snowy land around | 0 -> 0 | 1866 -> 240 | 1152 -> 539 | 3962 -> 164 |
| dry ground at y62-64 with a sea biome | 4741 -> 0 | 6473 -> 0 | 15027 -> 0 | 2232 -> 0 |

- What is left is where the climate line crosses a river or lake: 77 of the 82 on 8675309 are one place, a lake at (3922,8226). The line wanders some tens of blocks with the same noise as the land's snow line (`snowWander`), instead of a straight cut. Snow can lie a little below or beside the line (the
  land's snow follows the ground, scraps up to 0.03 warmer), so some water there stays open.
- Chunk time (seed 777, three runs each, in turns): no difference beyond the noise, 13-18 ms for chunks on frozen rivers (one run without the rule 22), biome stage 0.3-0.6 ms.
- Places: seed 777 (-8082,-3774) and (-10762,-10974); seed 12345 (-10874,5826) and (-10954,3426); seed 8675309 (-1318,10630); shore at the waterline 8675309 (-6034,-3774).
- Look: `RiverBiomeScan map <seed> out.png x,z,size` (before left, after right; ice pink). Not looked at in game.
- Gotcha: `FROZEN_RIVER` is never in the region maps, and `Biomes.snowy` is false for it.
- Gotcha: strips the chunk fill floods between two waters (`fillStrip`) keep the land's biome, in the chunk and in `/locate` alike.

## Shares since the shared air (G1.4.14, 2026-12-23)
Measured on the region maps with the code from before and after G1.4.12, over 24 x 24 and 48 x 48 km. No fault found; nothing changed. `INLAND` is not the cause:
2500 or 9000 instead of 5500 moves desert by at most 0.3 and temperate forest by at most 0.9 points in 24 x 24 km. It is the air without lakes: drier (rain on 777 0.409 -> 0.352) and a little colder.

| % of land, before -> after | 12345, 24 km | 12345, 48 km | 777, 24 km | 777, 48 km |
|---|---|---|---|---|
| hot, dry land | 4.6 -> 4.5 | 6.7 -> 8.4 | 8.1 -> 11.8 | 7.7 -> 11.5 |
| desert (target 2-12) | 2.5 -> 1.2 | 2.3 -> 1.9 | 3.0 -> 3.8 | 2.4 -> 2.7 |
| badlands | 1.1 -> 2.1 | 2.9 -> 5.1 | 3.4 -> 6.3 | 3.8 -> 7.2 |
| temperate forest (15-40) | 14.0 -> 16.9 | 16.7 -> 14.7 | 16.0 -> 12.3 | 17.2 -> 14.3 |
| snowy (5-25) | 3.0 -> 7.1 | 7.5 -> 15.5 | 7.5 -> 14.4 | 7.4 -> 12.0 |

- Desert: there is as much hot, dry land as before or more, but more of it lies over h 150, where it is badlands by rule. Desert and badlands together are 3.3% on 12345.
- Temperate forest: ground got too dry for it or too cold. More rain over land (`LAND_RECHARGE` 0.013 with `INLAND` 9000) gives 13.5% on 777, still under 15, and takes desert on 12345 to 1.0%.
- The user chose badlands only from h 250 (2026-12-29, "Badlands from 250" below): more desert, fewer badlands. The forest is within 1 point of its target over 48 km.

## Where desert starts (G1.4.8.2, 2026-12-28)
**Decided (user, 2026-12-29): desert keeps starting at a yearly mean of 14 °C.** The figures below are from before badlands moved up (next section).

Measured on 24 x 24 km per seed, every 32 blocks. "Whole band" moves the start of everything hot (`Biomes.HOT`), "desert only" moves only desert and badlands
and puts scrub in the gap (`Biomes.DESERT_MIN`). Mean of seeds 42, 777, 12345 and 8675309, % of land:

| | now, 14 °C | whole band 16 | whole band 18 | desert only 16 | desert only 18 |
|---|---|---|---|---|---|
| desert | 2.4 | 2.4 | 2.3 | 2.4 | 2.3 |
| badlands | 4.4 | 3.7 | 3.2 | 3.7 | 3.1 |
| savanna | 9.7 | 9.9 | 9.7 | 9.6 | 9.6 |
| mediterranean scrub | 3.4 | 1.6 | 0.4 | 4.3 | 4.9 |
| plains | 6.6 | 7.9 | 9.1 | 6.2 | 6.0 |
| forest and birch forest | 19.4 | 20.2 | 20.8 | 19.6 | 19.8 |
| sparse jungle | 3.7 | 3.5 | 3.4 | 3.7 | 3.7 |
| land that changes | - | 4.4 | 7.3 | 2.0 | 3.0 |

Per seed, now -> whole band 16 -> whole band 18 -> desert only 18 (the last row counts places under rule 4: patches too small, and islands):

| | 42 | 777 | 12345 | 8675309 |
|---|---|---|---|---|
| desert % | 2.1 -> 2.1 -> 1.9 -> 1.9 | 3.6 -> 3.6 -> 3.5 -> 3.5 | 1.1 -> 1.1 -> 1.0 -> 1.0 | 2.8 -> 2.7 -> 2.7 -> 2.7 |
| badlands % | 6.7 -> 5.7 -> 5.2 -> 5.1 | 6.8 -> 6.0 -> 5.6 -> 5.5 | 2.3 -> 1.7 -> 1.0 -> 0.9 | 1.8 -> 1.4 -> 1.0 -> 1.0 |
| savanna % | 10.9 -> 11.0 -> 10.7 -> 10.5 | 9.4 -> 9.8 -> 9.5 -> 9.3 | 8.1 -> 8.2 -> 8.3 -> 8.2 | 10.5 -> 10.5 -> 10.4 -> 10.3 |
| scrub % | 4.8 -> 2.5 -> 0.5 -> 6.8 | 2.7 -> 1.0 -> 0.3 -> 4.1 | 2.9 -> 1.1 -> 0.1 -> 4.1 | 3.4 -> 1.6 -> 0.5 -> 4.5 |
| small patches | 1300 -> 1301 -> 1295 -> 1254 | 1261 -> 1208 -> 1180 -> 1212 | 1391 -> 1386 -> 1355 -> 1374 | 1236 -> 1276 -> 1255 -> 1213 |

- **Desert hardly depends on it** (at most 0.2 points): nearly all our low, dry ground is already warmer than 18 °C.
- **Savanna already starts at 18 °C** (`SAVANNA_MIN`), because scrub has the ground from 14 to 18. The board line and the climate table said 14.
- **Badlands pay**, 27-28% of them at 18 °C and more than half on seed 12345: they are the high, so cooler, dry land. Real badlands do lie in cool dry uplands, so 14 fits them.
- **What takes the place** (whole band 18): badlands become plains (0.9 points), windswept hills (0.2) and savanna (0.1); scrub becomes plains (2.0) and forest (0.9),
  and is nearly gone, though 14-18 °C is its real climate. With "desert only" the lost badlands become scrub.
- **Small patches** move by 7% at most, up on some seeds and down on others: no reason either way.
- For 18: far-apart biomes that lie too close (rule 2, warnings, sum of 4 seeds) 220 -> 161, both ways. Against: desert falls under its 2% target on seed 42 as well as 12345.
- If the user does want 18 °C, take "desert only": `DESERT_MIN = 0.66`, and bump the generator version.
- Since badlands start at 250 (G1.4.14) cool, dry uplands are desert, so desert depends on this number more than the table shows. Measure again before moving it.
- Measure: `HotLandScan` (test source), all five in one run, 2-3 minutes a seed. `testq.py tool` passes no `-P`, so set the main class in the environment:
  `$env:ORG_GRADLE_PROJECT_auditMain='com.earthterrain.gen.chunk.HotLandScan'; python tools\testq.py tool runBiomeAudit --args="42 777"`.

## Badlands from 250 (G1.4.14, 2026-12-29)
Hot, dry land is badlands from 250 blocks above the sea (Y 313, `Biomes.BADLANDS_MIN_H`, on the smoothed height), not 150 any more. The user chose it for more desert and
fewer badlands, if the maps look natural. Same scan as above, % of land:

| | 150 (before) | 200 | 250 (now) |
|---|---|---|---|
| desert, mean of 4 seeds (target 2-12) | 2.4 | 3.7 | **4.8** |
| badlands, mean | 4.4 | 3.1 | **2.0** |
| savanna / scrub, mean | 9.7 / 3.4 | 9.7 / 3.5 | 9.7 / 3.4 |
| land that changes | - | 2.0 | 3.2 |
| desert on 42 / 777 / 12345 / 8675309 | 2.1 / 3.6 / 1.1 / 2.8 | 4.3 / 5.1 / 1.6 / 3.8 | 6.0 / 6.9 / 1.8 / 4.3 |
| badlands on the same | 6.7 / 6.8 / 2.3 / 1.8 | 4.6 / 5.2 / 1.7 / 0.8 | 3.1 / 3.3 / 1.3 / 0.3 |
| largest desert, km² | 1.4 / 4.4 / 0.7 / 2.1 | 1.9 / 7.9 / 1.8 / 3.4 | 3.8 / 9.7 / 1.8 / 4.2 |
| largest badlands, km² | 5.7 / 6.5 / 2.6 / 1.5 | 5.1 / 5.3 / 2.6 / 0.7 | 3.8 / 1.4 / 2.6 / 0.6 |
| small patches and islands (rule 4) | 1300 / 1261 / 1391 / 1236 | 1322 / 1263 / 1382 / 1251 | 1336 / 1266 / 1385 / 1243 |

Some of the largest ones go on outside the scan, so they are larger than this.
- **What replaces badlands** (mean, points of land): desert 2.1, savanna 0.2. Desert also takes 0.2 from savanna and 0.1 from scrub: small patches between that now merge into it.
- **Edges look natural:** ragged, along the land, no line at one height. Desert meets badlands between about 220 and 270 (it was 130-165 before), on two map pairs:
  `vault/Reference/Biomes/images/badlands-150-250-seed42.png` (4x4 km from (-10000,8000)) and `badlands-150-250-seed777.png` (from (-5500,-11500)), left 150, right 250.
- **Ground fits the biome:** `Surface` picks the blocks from the column's biome alone. On both maps none of 234,201 desert columns has terracotta or red sand in its top 24 blocks.
  Sand or sandstone on top of badlands (270 of 11,955 columns on 777) is not from this change: it was 968 of 65,077 before.
- **Costs:** badlands are nearly gone near the start on seed 8675309 (0.3%), and 12345 stays just under the desert target (1.8%, was 1.1%).
- Measure: `HotLandScan` with `--args="badlands 42 777"`, map pair with `--args="map 42 -10000 8000 out.png 150 250"`.

## History
- 2026-12-29: badlands from 250 instead of 150 blocks above the sea; desert stays at 14 °C (both the user's choice, G1.4.14, G1.4.8.2).
- 2026-12-28: start of the hot biomes in named constants (`HOT`, `DESERT_MIN`, `SAVANNA_MIN`), same values; 16 and 18 °C measured for the user (G1.4.8.2).
- 2026-12-23: river water over land keeps the river biome at a mouth even if its map cell is sea (G1.4.17, feat/coast-shelf): round seed 12345 (-310,4930) river water with the sea biome 409 -> 79 of 1,429 columns, the rest over sea on the map; no dry column there has a sea biome. Open water just under the snow line between snowy banks stays: counting the bank's height freezes under a tenth of it and ices water in snowless land instead.
- 2026-12-23: river and lake water has the river or frozen river biome, no sea biome on dry ground at the waterline (G1.4.15, G1.4.16); shares since the shared air looked into (G1.4.14) (feat/biome-leftovers).
- 2026-12-22: chunks store the checked biome, so it agrees with `/locate`, structures and the ground (G1.4.13, feat/chunk-biomes).
- 2026-12-22 swamp, mangrove swamp or bog on backswamps, chosen per column in `ColumnSampler`, not in the region map (G1.7.1, [[Floodplains]])
- 2026-12-22: one snow line at region borders, no green strips or scraps in snowfields; cold sea biomes (G1.4.8.6, feat/volcano-snow-cleanup).
- 2026-12-22: belts between forest and steppe, forest and desert, jungle and savanna, spruce and snowfields (G1.4.8.4, feat/biome-belts).
- 2026-12-22: small islands on high ground merge into what is around them (G1.4.11, feat/highland-islands).
- 2026-12-21: spruce climbs to -5 C and a mix by slope and rain above it instead of alpine tundra nearly everywhere (G1.4.10, feat/biome-distances). Tundra share of land, 6 regions per seed (42 / 777 / 8675309): 12.0 / 25.7 / 12.8% -> 1.0 / 5.1 / 2.5%. Specks of windswept hills now merge too, so small patches are fewer than before.
- 2026-12-21: far-apart biomes keep their distance, across region borders too: `BiomeGaps` (G1.4.8.3, feat/biome-distances). Distance errors (places) before -> after on seeds 42 / 777 / 12345: desert-taiga 6/5/0, badlands-taiga 2/4/2, savanna-taiga 3/5/1, desert-snowy 2/0/0, jungle-snowy 1/5/2, jungle-desert 0/2/7, all -> 0.
- 2026-12-20: `runBiomeAudit` checks distances, patches, transitions and shares from `biome-rules.json` (G1.4.8.1, feat/biome-audit-rules).
- 2026-12-18 G1.4.9 snow line (feat/snow-shelves): snowy biomes (snowy plains/taiga, grove, snowy slopes, frozen/jagged peaks) only where the sea-level temperature is in the coldest bin (tundra climate) or above `Biomes.SNOW_LINE` (h 737, Y 800). Cold made by height alone below it gets alpine tundra/meadow/stony peaks or taiga. Snow ground share of land, old -> new: seed 42 18.3% -> 4.7%, 8675309 2.2% -> 1.2%, -6733676438108740264 2.8% -> 1.5%; a few columns still lie at Y 550-800 where a cell above h 737 has dips (`ShelfScan`).
- 2026-12-12: river biome off dry ground, clash step, bigger desert/badlands patch minimum (G1.4.7.2, G1.4.7.7, G1.4.7.8).
- 2026-12-12: dense patch audit, windswept forest only on temperate hills, badlands from smoothed height, bigger tiny-patch merge, coarser region-border patches (G1.4.7.6).
- 2026-12-12: column check for biomes against ground and water, jungle edge step (G1.4.7.1-4, feat/biome-fixes).
- 2026-12-12: biome audit on 4 seeds, `runBiomeAudit` tool (G1.4.7).
- 2026-12-09: stray tiny biome patches merged into their surroundings (G1.4.6).
- 2026-12-07 biome matching built, in checking (feat/biome-match)
- 2026-12-08: cloud_forest ocelots moved to the creature spawn list (G1.4.4.4, feat/biome-fixes).
- 2026-12-09: biome cell lookup warped so patches don't follow the map grid (G1.4.4.2, feat/biome-warp).
- 2026-12-09: treeline belt steps hot > forest > taiga > snow; generator version 8 (G1.4.4.3, feat/treeline).
- 2026-12-09: three-step band for jungle against snow at region borders (G1.4.4.5).
- 2026-12-09: two-step in-between band for snow against desert at region borders (G1.4.4.1, feat/snow-desert).
- 2026-12-09: neighbour rule split out of `assign` and tested (G5.5.3, feat/neighbour-test).
- 2026-12-09: tiny-patch merging checks diagonal neighbours; generator version 9 (G1.4.4.6, feat/biome-clash).

- 2026-12-12 (checker): windswept forest now only at temperature bin <= 1 (bin 2 abutted savanna bins); never-touch pairs 17 -> 1 on seed 777 (mediterranean scrub | taiga at (-3648,-4976)), 0 on the other three seeds.
