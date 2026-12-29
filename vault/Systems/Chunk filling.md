---
status: done
tasks: [G1.4.2, G1.9.2, G1.9.7, G1.9.8]
code: [gen.chunk.TerrainChunkGenerator, gen.chunk.ColumnSampler, gen.chunk.Surface, gen.core.Strata, gen.core.SmallRelief, gen.core.Rocks, gen.feature.RocksFeature]
spec: ["Chunk generation, underground and performance"]
updated: 2026-12-23
---
# Chunk filling

## What it does
Turns the 2D maps into blocks when Minecraft asks for a chunk: air above the ground, a detailed surface band,
deep stone below, and water in seas, rivers and lakes.

## How it works
- `TerrainChunkGenerator` (thread-safe) fills each chunk; `ColumnSampler` (one per chunk) reads the region maps per
  column and cross-fades near borders ([[Regions and borders]]).
- `Surface` picks the band: soil, sand, gravel, rock strata (stone, andesite, tuff...), deepslate lower down, snow on
  cold gentle high ground. No 3D noise over the column: deep sections are single blocks.
- **Rock types** (`gen.core.RockField`, G1.9.9): thick beds of hard and soft rock choose the blocks and make cliffs; the folded strata below are the thin pattern inside them. See [[Rock types]].
- **Folded strata** (`gen.core.Strata`, G1.9.2): each rock block has a bed level = y + how far the layers are pushed
  there, and reads its rock from one uneven sequence of beds (54% stone, then andesite, tuff, thin calcite). The fold
  phase is the range axis noise of `RangeField`: its contour lines run along a range, so folds do too and bend with it,
  with no angle to blend. Fold height follows the local wavelength (limbs around 35-60 degrees), folds lean away from the
  range axis, a few-km tilt and small riding folds sit on top. Far from ranges 12% of the folding is left (nearly level).
  Deepslate below y 0 and badlands terracotta stay as they were. The range fields are read on a 16-block world lattice.
- Water: sea up to y 62, river and lake water from the solved levels ([[Rivers and lakes]], [[Continental plan]]).
- World is tall: min y −512 (`tall_overworld` dimension type, `earth` world preset).
- Small relief (`SmallRelief`, G1.9.7.1), added to the height in `ColumnSampler.sampleCore` after the slope detail:
  bumps of up to 1-3 blocks, 13 and 29 blocks across, in rough patches ~300 blocks across (`roughness`), and on slopes
  over 0.3 ledges: steps of 6-12 blocks (tread, short steep riser of bare rock, tread). Both fade out with the same factor as the
  slope detail near rivers and lakes, and below 1.5-8 blocks above the sea, so water and its banks don't change. Near a lake's level they
  keep off the shore further out as well (G1.9.17, [[Rivers and lakes]]).
- Boulders and crags (`Rocks`, G1.9.7.2, G1.9.33): where, shape and material are plain Java; `RocksFeature`
  (`earth_terrain:rocks`, step local_modifications, before trees) places them. Two jittered world grids: boulder groups (24
  blocks; one big, several small) and crags (72 blocks; a jagged rock of 3-5 peaks cut by flat faces, often a lower one beside it,
  rubble around; the shape the user asked for with pictures). Each rock is decided by the ground at its own place, so chunk
  borders don't matter. Boulders: most at the foot of steep faces (`Lie.foot`, big ones farthest out) and on mountains, a few
  beside steep streams, hardly any on open land. Material: the main stone of the local rock, mixed with cobble, andesite and
  tuff; moss in damp forests, grass on ledges; sandstone only in deserts and badlands. A fifth of the groups are
  foreign (one kind per group) and lie only where the map temperature is under 0.32, where ice was. Every column is filled from 2
  below the ground, so nothing floats; none near water, on overhangs, over caves, or in chunks a surface structure reaches into.
  See them: `SlopeView` `flat` (single crags) and `rocks` (real places); count them: `RocksScan`.

- **Overhangs** (`Overhangs`, G1.9.8, 2026-12-19; placed by erosion and rock since G1.9.35, 2026-12-21): the ground is a height map whose steepest faces are 1-2 blocks per block
  (only ~0.3% of steep columns drop 4+ blocks at once), so there is hardly a face to cut under. Instead *lips* stand out of steep ground: each has
  a root column in the slope and reaches outward at the root's height. The ground below is never cut, so no holes and no
  water moves. `ColumnSampler.sample` = `sampleGround` (the height map) + lips: `surfaceY` is the top of the lip, so
  heightmaps, far terrain and structures all agree; the air lies between `roofLo` and `floorY` (`Column.gap`), and
  `Column.groundY()` is the ground without air under it.
  - Where: a rock lip needs a **hard layer lying on a softer one** (`RockField.undercut`, read from the same beds and thin
    layers the blocks show) that comes out of a steep, bare slope. No contact, no lip: basement and shale have (almost) none. Each 8-block
    cell looks for the contact inside it and puts its root there, so neighbours join into one ledge along the slope. The
    underside is the contact and tilts with the bed (`bedLevel`; beds steeper than 0.7 give none).
  - How far (`Overhangs.reach`): more with a bigger step in hardness (from 0.3), a steeper slope, and more blocks worn off by the
    simulation (`preHeight - height`, `ColumnSampler.wornOff`). No noise decides where a lip is; noise only roughens its outline.
  - Sea cliffs: a notch (underside 3 above the water) where the coast is open to the waves (`Coast.exposure` over 0.45: headlands),
    deeper the more exposed and the softer. Where no notch fits, the layers of the cliff give a ledge as anywhere (G1.9.34).
  - No place is favoured or shut out (user, 2026-12-22: "however the erosion maps dictate they should"): forest cliffs count as bare rock by their
    crag share (`SlopeCover.crag`), and a river bend whose bank is too high for turf is tried as rock. `OverhangPlaces` counts it per place.
  - River bends: turf 1-2 thick, 4 blocks above the water, rooted 5-8 blocks from the outer bank of rivers 7+ wide, only where the
    river bends sharply (`Overhangs.BEND`), further out with the bend and the river's width (`ColumnSampler.outerBank`). The bend is
    followed along the river's own course, 12-48 blocks each way; both ways must turn away from the bank.
  - Support: a lip grows block by block from its root, each column sharing a height with its neighbour nearer the root.
    Water stops it; on ground flush with water it ends, because `sampleGround` may still fill that as a strip.
  - Lips are bare rock without sand or gravel (both would fall). Gaps one block high are filled.
- **Sea caves** (`SeaCaves`, G1.7.2.1.2, see [[Coasts]]): the one place where the ground is cut under a roof. `ColumnSampler.sample` = `sampleGround`, then a sea cave
  if the column has one, else lips. Same `roofLo`/`floorY` gap as a lip but with sea water up to 62 in it (`Column.seaCave`, `caveWater`); `Surface.at` gives the water, and
  the two lowest roof blocks and the floor are rock or shingle, never sand that falls. Lips touching a cave are left out.

## Talks to
  Arches (`Column.arch`: open at both ends, far terrain shows the opening) and stacks (`Column.stack`: no gap, the ground itself is lower) come the same way (`SeaArches`).
- **Reads from** [[Regions and borders]], [[Continental plan]], [[Biomes]].
- **Feeds** Minecraft. Vanilla still places ores and vegetation from the biomes' features.

## State
- Works. Caves are dug after filling and ores come from the biomes' features, fitted to the world's height ([[Underground]]).
- Spawn uses vanilla's fallback search and can land on water.

## Gotchas
- Bare rock on slopes goes through `SlopeCover` (G1.9.22): forested biomes (far-forest cover 0.45 and up) keep soil up to face slope 1.45 and are bare from 2.3; ledge risers there are bare only above 1.45. Elsewhere bare from 1.0 to 1.7 as before. On top of that **crags** stay bare in forests (G1.9.29, `SlopeCover.crag`, saved as `Column.crag`): where the ground's own steepness (map slope plus fine detail, times the rock's cliff step) passes ~1.5, sooner on hard beds, with a 170-block noise for where. Smooth, so they are connected faces; the far forest leaves them free of leaves too. `SlopeCover.CRAG_LO` sets how much. Keeps real chunks treed where the Distant Horizons forest shows leaves (face slope under 1.2).
- Deserts are the exception to the weaker shelves (G1.9.21): `RockField.desert(temp, rain)` is 1 in the desert climate and fades out just beside it, and blends both the rock benches (`cliffShare`) and the ledges (`SmallRelief`) back to their old strength. The user wants the layered desert escarpments kept, so check them with `SlopeView` when either changes. In the desert climate itself ledges and chalk benches stand on every rock (G1.9.30); from just beside it outward the rock type counts (no ledges on basement or volcanic rock, few on chalk). Any share that depends on the bed must fade in from the bed's edges (`RockField.bedShelves`): the bench shift is large there, and a sudden change left ground walls of 5+ blocks (river scan walls5 1221 against 379 on main, 226 after the fade).
- Look for straight cliffs every 16 blocks (chunk bugs) and along region borders when testing in game ([[Testing]]).
- Snow layers and ice come from `ClimateFreezeFeature` (`earth_terrain:climate_freeze`), which a biome modifier puts in
  place of vanilla's `freeze_top_layer` in every overworld biome (G1.4.5). Vanilla cools a biome with altitude, so the
  mod's high ground got snow in warm biomes; here only the biome's own temperature counts (< 0.15). Other world types
  run vanilla's feature unchanged.

- `Strata`: `LIMB * LEAN` must stay below 1, or beds cross themselves (`StrataTest.sheetsAreWhole`). `RangeField.beltCoords`
  repeats the half warp of `Terrain.heightAt`: change both together, or folds no longer line up with the ranges.
- To see strata without the game: `gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.StrataPeek --args="<seed> <x0> <z0> 768 maps/s"`
  draws a rock map and a cut, old flat layers against folded ones (`<seed> peaks` lists mountains to look at).

- Thin beaches (G1.7.4): `ColumnSampler.sample` marks dry ground at most 3 above the sea top with open sea within 4
  blocks (`Column.nearSea`); `Surface` gives it sand over sandstone unless the slope is a cliff (>= 1.2), a swamp or
  salt marsh, or snow ground. Rivers and lakes don't count as sea.

- Slope detail (`ColumnSampler.fineDetail`, G1.9.6): one 48-block fbm read as even ripples on every mountainside. Now a
  41-block scale that fades in and out in ~260-block patches, plus a turned 118-block scale: same size overall (sd 0.30
  vs 0.31), peak spacing 44% less regular (`UndulationTest`). Don't warp the lookup: a 30-block warp passed every test
  but looked like marble swirls in a hillshade, worse than the ripples. A 21-block scale made valley sides too steep
  (`RiverWallsTest`). Look at a hillshade (512 blocks, 1 px per block) after changing it; numbers alone don't show this.

- Ground height between map cells is cubic (Catmull-Rom, `ColumnSampler.cubicIn`, G1.9.11), not bilinear: bilinear slopes
  jump on every line through cell centres, which showed as dead straight ridge lines every 32 blocks on smooth
  mountainsides. It still passes through the cell values. Slope, temperature and rain stay bilinear, and so
  does `smoothGround`, which the river network is laid on: on the cubic ground the networks moved and one area
  (seed 42 (3000,3000), riverscan std) got 42 water steps of 3+ blocks. `GridCreaseTest`
  measures how much slope change sits on the grid (peak/mean 16 bilinear, 1.5 cubic).

- Ledges: each layer has its own noise along the slope (`ledges`). With one patch mask for all layers they ringed the
  mountain like evenly spaced contour lines, the same regular look G1.9.6 removed.
- To see 1-20 block detail, region maps (32 blocks per pixel) are no use: `gradlew runBiomeAudit
  -PauditMain=com.earthterrain.gen.chunk.DetailMap --args="8675309 256 out.png x,z slope0.8-0.95"` draws real block heights
  without (left) and with (right) small relief and rocks; `slopeA-B` finds a dry spot of that slope.

- Gullies (G1.9.14, `gen.core.Gullies`): on slopes, part of `fineDetail` gives way to waves whose stripes run downhill
  (2 layers, cells 90/40 blocks, stripes 70/30 apart, finer ones stronger inside coarse gullies). Direction is the
  smooth ground's gradient over +-12 blocks (`GULLY_STEP`), so it doesn't jump at cell lines; strength from gradient
  0.12 to 0.55, so flat ground and summits get none; river and lake fades apply as for fine detail. Gullies are deeper
  than spurs are high (mean slightly negative): steep coasts get a little more sea water (river scan seed 8675309:
  jungle +3%, forest +16% sea; river steps and water above banks unchanged, with and without `--norelief`).

- Overhangs: code that needs the ground itself (caves, anything digging) must use `groundY()`, not `surfaceY`. In a filled chunk
  `CaveCarver.groundBelow` finds it under the heightmap's top. A cave entrance could cut
  a lip's root inside the hill and leave the rest hanging: such an entrance is not made (`CaveEntrances.cutsLip`, `OverhangCaveTest`),
  and vanilla carvers opening at the surface keep the ground rule under lips and their roots (`WaterGuard.keepLips`).
- Overhang cost is in sampling whole columns near water (`sampleGround`, ~35 us each there), not in the lips: keep the map-only tests
  (`Overhangs.fit`) first, and share the owner's river segments and `RockField` with the probe.
- See them: `SlopeView 3d <seed> out.png x,z,-1030,64,15` (blocks in 3D, without above, with below); count them: `OverhangScan <seed>` (about 3 minutes; also prints the
  places with the most of each kind, for `OverhangsTest.SPOTS`), `OverhangScan time <seed>`.

- One cell can give a notch or a ledge: every tile must try the notch fully before the ledge, or two chunks choose differently. Lips are kept per cell
  for the tiles around it (`Overhangs.cells`).
- Is a place left out? `runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.OverhangPlaces --args="1000 42"`: per kind of place, the cells where the
  blocks fall steeply, the rock is bare and a hard layer lies on a softer one, and how many have a lip.

## History
- 2026-12-28 fewer river and lake drawing rules, small relief off lake shores (G1.5.5.4, G1.9.17, [[Rivers and lakes]]).
- 2026-12-28 the fill keeps the ground columns it worked out (`ColumnSampler.keepGround`, up to 4,096 a chunk, under 1 MB, gone with the chunk), same blocks (G5.2.10). Fill in ms, seeds 42 / 8675309, best of 4 rounds in turns,
  other jobs running: 200 chunks at rivers mean 26.7 / 15.1 -> 9.7 / 5.7, 95% 54 / 34 -> 16 / 10; 150 others mean 4.2 / 3.9 -> 3.4 / 3.1. 1,024 or 8,192 columns did no better.
- 2026-12-23 overhangs on bare cliffs in forests, and ledges on sea cliffs and river bends where no notch or turf fits (G1.9.34, feat/overhangs-caves). Share of the
  cells fit for one (seeds 42 / 777 / 8675309, 3000 squares of 64 blocks each): forest cliffs 13 / 0 / 8% -> 50 / 71 / 60%, open ground 60 / 71 / 49 -> 60 / 71 / 50%,
  sea cliffs 62 / 67 / 8 -> 71 / 67 / 23%, riversides 58 / 0 / 13 -> 65 / 0 / 13% (few cells: 21 / 3 / 13 and 66 / 4 / 8). River bends: turf as before (66 / 68 / 45 lips), hardly any
  bare rock there (1 bare cell in 9000 squares). Fit cells without one: the bed dips over 0.7, soil at the root,
  or the contact comes out in another cell; no kind of place by itself. The map-slope minimum of 0.8 (`MAP_SLOPE`, saves time) costs 2-13% more, mostly on open ground.
  Ground sampling per chunk (`OverhangScan time`, best of 5): overhangs add 7.1 / 4.3% (seeds 42 / 8675309), was 5.5 / 2.2%: about 0.05 ms. Tops rise: bump the generator version.
- 2026-12-23 a column looks only at the river pieces in reach of its 16-block tile (`ColumnSampler.close`), same blocks: `ChunkCost` over seeds 42 / 777 / 8675309, medians of three rounds in turns, spread chunks 3.7 / 4.8 / 2.3 -> 2.8 / 4.2 / 1.9 ms, by rivers 16.7 / 7.9 / 4.6 -> 11.0 / 4.8 / 3.8 (G5.2.8).
- 2026-12-22 chunks store the biome checked against the ground, sampled once per column: biome stage 4.6 -> 0.35 ms a chunk (`ChunkCost`, seeds 42 and 777; `-Dstored=map` for the old rule), fill unchanged (G1.4.13, feat/chunk-biomes).
- 2026-12-22 sea arches and stacks (G1.7.2.1.3-4, feat/sea-arches).
- 2026-12-22 sea caves: a gap with water under a roof (G1.7.2.1.2, feat/sea-caves).
- 2026-12-21 terrain batch 40: undercut banks only at bends of the river itself. `outerBank` averaged all river pieces nearby, so joining streams,
  neighbouring rivers and fall pools counted as bends: 274 of 1790 turf lips (seed 42, 16x16 km) stood where the river turns under 40 degrees in
  60 blocks, now 52 of 1418 (nearly all at confluences). Roofed columns at river banks, main -> G1.9.35 in the batch -> now: 46 -> 234 -> 149 / 52 -> 64 -> 52.
- 2026-12-21 overhangs follow hard layers over softer ones instead of a random grid in noise patches (G1.9.35, feat/overhang-erosion).
  Share of bare rock columns with air under them, main -> new, seeds 42 / 8675309: sandstone 5.0 -> 7.8 / 5.3 -> 4.1%, limestone 4.9 -> 2.5 /
  8.1 -> 2.9%, volcanic 4.5 -> 6.5 / 0 -> 2.8%, chalk 0.1 -> 1.4 / 0.4 -> 1.6%, shale 1.6 -> 0.3 / 7.2 -> 0%, basement 1.8 -> 0 / 1.7 -> 0%. Roofed
  columns at river banks 46 -> 228 / 52 -> 76, sea cliffs 18 -> 83 / 6 -> 48. Column sampling per chunk +4% (main +1%). Not looked at in game.
- 2026-12-19 batch 7 check: shares the same with the new bare crags (lips need bare rock by `rockChance`, crags don't count). Of 359 cave
  entrances in steep bare country one left 2 lip blocks hanging; it is no longer made
- 2026-12-19 overhangs on cliffs, sea cliffs and river cut-banks (G1.9.8, feat/overhangs). Share of bare rock columns with air under them, seeds 42 / 8675309 / -6733676438108740264:
  sandstone 5.1 / 5.3 / 2.5%, limestone 5.1 / 8.1 / 5.7%, basement 1.8 / 1.7 / 1.5%, volcanic 4.7 / 0 / 3.3%, chalk 0.1 / 0.4 / 0.5%; none on gentle ground. Mostly 1-3 deep. Not looked at in game.
  Column sampling per chunk +0.4 to +2.5%. Tops rise where a lip stands, so bump the generator version.
- 2026-12-17 gullies running downhill on slopes (G1.9.14, feat/gullies)
- 2026-12-17 uneven ground, ledges, boulders and outcrops (G1.9.7)
- 2026-12-17 smooth ground between map cells, no straight ridge lines along the grid (G1.9.11)
- 2026-12-17 folded strata along the ranges instead of flat stripes (G1.9.2)
- 2026-12-17 no built-up river bank at sea level, channels ease into the sea floor (G1.5.5.23, see [[Rivers and lakes]])
- 2026-12-10 less regular mountain undulation: rough and smooth patches, two scales (G1.9.6)
- 2026-12-09 thin beaches on most low coasts (G1.7.4)
- 2026-12-09 climate freeze: no altitude snow in warm biomes (G1.4.5)
- 2026-12-18 G1.9.21 fewer shelves (feat/snow-shelves): G1.9.7 ledges only in rough patches, from slope 0.45, fewer layers, sloping treads; G1.9.9 rock benches at block scale `RockField.CLIFF` 0.7 -> 0.4, from slope 0.35. Share of slope columns that are level treads (`ShelfScan`, slope 0.5-0.8): seed 42 13.7% -> 6.7% (4.3% with neither layer), 8675309 12.0% -> 4.5%, -6733676438108740264 9.6% -> 2.7%.

- 2026-12-18 (G1.9.23, G1.9.24, feat/rock-surface): sandstone bands never within `RockField.sandCover` of the surface outside deserts/badlands (exposed dry sandstone columns 127/150/104 -> 0 on seeds 42/8675309/-6733676438108740264, deserts unchanged). Ledges scale with `RockField.shelfWeight` (none on basement/volcanic, a quarter on chalk); rock benches a quarter on chalk. Measured with `RockSurfaceScan`: after G1.9.21 tread shares were already low (layered 2-3%, hard 1.5-2.6%, mostly chance near-level spots), so this changes little in numbers.
- 2026-12-18: G1.9.22 forested slopes keep soil (`SlopeCover`): soil share of sloping forest columns 79% -> 99% (seeds 8675309, 42; `SlopeCoverTest`).
- 2026-12-19 terrain batch 5: G1.9.21 had taken most bands and benches off desert escarpments (seed -6733676438108740264 at 1536,-6144: ledge risers 14.9% -> 0.1%, level treads 12.8% -> 4.4% of slope columns); with the desert weight they are back (12.7%, 12.2%). New tool `SlopeView` draws slopes from in front and lists steep desert, hard rock, forest and cliff coast squares.
- 2026-12-19 better rocks (G1.9.33, feat/rocks): crags and boulder groups replace evenly scattered boulders and slabs. Boulders per chunk on seeds 42 / 8675309 / -6733676438108740264, all rocks before -> after: flat 0.10-0.13 -> about 0.03, near cliffs 0.33-0.39 -> 0.24-0.33, steep 0.33-0.41 -> 0.48-0.57 (`RocksScan`)
- 2026-12-19 G1.9.29, G1.9.30 (feat/rock-looks): bare crags in forests, ledges on every rock in deserts. Seeds 42 / 8675309 / -6733676438108740264 (`RockLooksScan`): bare share of steep forest slopes 0.1 / 0.1 / 0.1% -> 5.5 / 6.0 / 5.6%, 77-85% of it in faces of 25+ columns; ledge risers on hard desert rock 0 -> 11.3 / 9.7 / 11.8% (256,3072: 0 -> 14.8%). Other biomes inside the desert climate (mostly stony peaks) get them too: hard rock outside desert biomes 0 -> 0.9 / 0.2 / 1.0%, because a cut at the biome's edge would leave walls. Not seen in game.
- 2026-12-22 gully edges are rounded (`Gullies.RIM`) instead of dropping straight down; see [[Volcanoes]] (G4.1.1.3, feat/volcano-snow-cleanup).
