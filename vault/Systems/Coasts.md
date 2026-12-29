---
status: built, not merged
tasks: [G1.7.3, G1.9.15.1, G1.7.2.1]
code: [gen.core.Coast, gen.core.Erosion, gen.core.Fjords, chunk.WaveWear, chunk.Coves, chunk.SeaCaves, chunk.SeaArches, chunk.OldCoast, chunk.SeaCliffs, "test: gen.core.FjordTest, chunk.WaveWearTest, chunk.CovesTest, chunk.SeaCavesTest, chunk.SeaArchesTest, chunk.OldCoastTest, chunk.SeaCliffsTest, tool chunk.WaveWearScan"]
spec: ["Generation pipeline"]
updated: 2026-12-29
---
# Coasts

## What it does
The shape of a coast comes from the rock it is cut in. Waves wear soft rock back into bays and leave hard rock standing
as headlands with steep faces; glaciers that reach the sea cut their troughs below sea level, so the sea fills them as
fjords. Nothing is placed: the shapes come out of the rock map ([[Rock types]]) and the erosion loop.

## How it works
Design (2026-12-18), in four parts (board G1.7.3.1-4):
1. **Wave erosion** (`Coast.waves`, built): runs in every erosion pass, after glacial carving. A land cell touching
   the sea loses `RATE 2.5 * (e - 0.25)/0.75 / hardness^3` blocks per step, 2 steps a pass; `e` is the share of sea
   cells within 5 cells (160 blocks). Under 0.25 the cell is sheltered (bay heads, lagoons) and is not worn, so a bay
   stops growing once it is deep enough. A cell worn under 1 block becomes shallow sea (-2). Plan rivers (`Trunk`)
   are skipped. Hardness cubed makes shale (0.5) wear ~20x faster than basement (1.35).
2. **Fjords** (`Fjords`, G1.9.15.1, built): worked out on the continental plan, so every region gets the same fjord.
   - Ice gathers and melts along the plan's drainage (rule of `Erosion.glacial`, climate from `ClimateModel` on the whole
     tile, 3 C colder: `ICE_AGE`). It reaches the sea whole where
     the sea at the mouth is under 4.5 C in the plan's climate, not at all over 7.5 C (`Fjords.reaches`, G1.9.15.8; was 4-9 C).
     The plan's climate is 2 C colder at mouths than the regions' (+-3), so on the maps that is about 6.5 to 9.5 C.
   - Along a plan river that ends in a sea of 2+ km2 the ice cuts up to `CUT` 500 blocks, more with more ice
     (`FULL_ICE`) and only between high ground on both sides (`WALL_LO/HI`). Where that gets below the sea, going up
     from the mouth without a gap, the valley floor becomes a trough up to 90 deep and 160-380 wide; the sea fills it.
     So the length is not set anywhere: it ends where the valley floor is too high to cut through.
   - The plan's water level is 0 there, and the rivers above wear down to the head. Sides follow the rock
     (`RockField.stands`): 0.6:1 soft to 1.1:1 hard. `Trunk.hold` keeps the trough open in every pass.
   - Small glaciers without a plan river keep the older rule in `Erosion.glacial`: cells on an ice line that ends in the sea may be cut down to
   `-FJORD_DEPTH 40 * glacier * min(1, q/3)`, fading to 0 at `FJORD_REACH` 2500 blocks inland along the line.
3. **Sea cliffs at block scale** (built): `RockField.coastFade` replaces the old fixed fade (3-45 blocks above the sea)
   in `worn` and `cliff`. From hardness 1.0 to 1.35 it narrows to 1-6 blocks, so hard rock keeps its cliff shapes down
   to the waterline. `cliff` never moves ground across the waterline.
4. **Shore blocks** (built, `Surface`): within 40 blocks of the sea, where the rock at sea level is basement or volcanic
   (`Surface.shingleRock`), beaches are gravel (shingle) and the shallow sea floor is gravel; other rock keeps sand.
   Chalk in a slope (faceSlope > 0.9) near the sea is shown bare, so chalk cliffs are white. Not by exposure yet.
5. **Wave wear** (`WaveWear`, G1.7.2.1.1, built; the coves and sea caves below read it): how many blocks deep the waves cut in
   at the waterline of a hard sea cliff, and whether that goes through to the sea behind. The step before sea caves, arches and stacks.
   - Depth = 40 x waves x weakness x cliff / hardness. *Waves*: share of open water in 16 directions, up to 800 blocks out
     (0 at 0.25, full at 0.6; a straight coast has 0.5); cells sheltered by `Coast.exposure` (under 0.25) are skipped first.
     *Cliff*: from 6 to 14 blocks high within 16 blocks of the shore. Rock softer than limestone (chalk, shale) gives nothing; chalk has its own cliffs (11).
   - *Weakness*: in beds a soft thin layer under a harder one near the waterline (`Overhangs.contact`, the layers the blocks show), most where
     a crack crosses it; in basement and volcanic rock cracks: two sets of gently bending lines, ~44 blocks apart, few of them open.
   - *Through*: along 7 lines inland, up to 80 blocks, the depth cut from both ends against the width. Reaches through: arch. Twice through, or
     a crest under 8 blocks over the sea (no room for 3 blocks of roof over a 5-block opening; it is up to 7 high where the crest allows): stack. Otherwise from 7 blocks deep: cave.
   - *Bending* (G1.7.2.1.7, `waves`): waves turn round a headland onto its sides and run up a cove to its head. So the view also counts from any water in a
     straight line within 48 blocks, less up to 30% for the distance. Through a headland the crack may come out up to 4 blocks beside the line looked along.
     The coves themselves are worked out from the straight view only, so bending did not change where they are.
   - Works on the real blocks near the shore (the map's coast is some blocks off) and on the map further out. Only seed and position count.
   - See it: `gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.WaveWearScan --args="map 42 out.png 6290,3120"`; count: `--args="42 777"`.
6. **Coves** (`Coves`, G1.7.2.1.6, built): small bays the waves cut into hard sea cliffs, at the end of `ColumnSampler.sampleCore`, so height map,
   far terrain and biomes agree.
   - In each 32-block cell the deepest wear of 4+ blocks (`WaveWear.deepest`) opens one cove; of two mouths under 22 blocks apart only the more worn.
     The wear is read on the ground **without** coves (`ColumnSampler.coves` off), or the code would call itself.
   - Length from the wear (`Coves.length`): 11 blocks at the least wear (4) to 40 at 16, growing fastest at little wear, where most coves are (G1.7.2.1.8). Half width 4 + 0.28 x length at the mouth, narrowing to a round head, bent a little. The floor
     is 4-5 under the sea and rises to a small beach at the head; from wear 6 to 10 the beach goes and the sea stands at the foot of the cliff there. Walls rise 2-3 per block by hardness, steeper further up, uneven by noise, bare rock.
   - None within 90 blocks of a river, near a lake, or where the map is over 90 at the head. Ground is only ever lowered.
   - Found coves are kept per world and shared by all samplers (a sampler lives for one chunk).
   - See it: `WaveWearScan` with `coves 42` (count, coordinates, cost); `off` as the first word shows the ground without coves (`off map ...`, `off view 3d ...`).
7. **Sea caves** (`SeaCaves`, G1.7.2.1.2, built): the waves have cut in at the waterline, with sea water on the floor and solid rock over it.
   - In each 32-block cell the deepest wear (waves that bend, ground with coves) of 7+ blocks opens one cave, unless the cell has
     an arch or stack (8. below); caves stay 28 blocks away from those. Of two caves that would meet only the more worn one is cut.
   - The middle line goes inland from the worn spot and turns up to 12 degrees every 2 blocks toward the weakest rock (at most 50 in all), so a cave follows its crack.
     It runs as many blocks behind the cliff's face as the wear is deep (at most 34), as long as there is rock over, beside and 4 blocks behind it.
   - Mouth 5-10 wide and 5-7 high over the water, bigger with more wear; narrower and lower inward, an arched, uneven section. Floor 1-3 under the sea's level, shingle.
     The roof is at least 3-5 thick (more for wider caves).
   - The low foot of the cliff in front (up to 12 blocks) is taken away down to the sea floor, else it would close the mouth. Those columns are sea in the height map.
   - Under the cliff itself nothing changes in the height map: `surfaceY` stays the cliff's top, the gap lies between `Column.roofLo` and `floorY`, `Column.seaCave` marks it
     and `Column.caveWater` tells where its water is. So heightmaps, trees and far terrain keep the cliff (`FarColumn` draws the gap as stone).
   - After shaping: a roof column that hangs on nothing falls (opens to the sky), and columns the sea doesn't reach stay rock. All water is at the sea's level with rock or water beside it.
   - None within 40 blocks of a river or lake. Lips ([[Chunk filling]]) that touch a cave are left out; boulders, structures, cave entrances and carvers keep away ([[Underground]]).
   - Kept per world and shared by samplers, like coves. See it: `WaveWearScan` with `caves 42` (count, coordinates, size); `SlopeView 3d 42 out.png 4032,3440,-1030,72,12`.
8. **Arches and stacks** (`SeaArches`, G1.7.2.1.3-4, built): the later stages of a cave, kept, found and cut by the same cells as `SeaCaves` (`Cave.kind`).
   - Places: `WaveWear.through`, up to three of each kind per cell, 7+ blocks apart, wherever the wear reaches through (not only at the deepest block). The middle line goes
     from the worn block on this side to the most worn one on the far side, and from both straight on (or straight seaward) into the sea.
   - *Arch*: opening 5-9 wide, 5-10 high (higher under a higher crest), wider at the mouths. The roof is 4-5 thick at least, more over a wider span (`thick`). Low ends are open to the sky.
     Roof that doesn't reach from side to side falls: each side is dry ground with water between it and the other, and one crag of it, 5+ over the sea, touches the roof in 3+ places (`SeaArches.spans`). It must be possible to swim from sea to sea.
   - No roof holds there (crest too low for the span, or worn twice through): *stack*. A channel is cut along the same line. The piece of headland beyond it stays, with its foot worn
     off up to 2-3 blocks all round and walls of 2.6-4 blocks per block. It needs 12+ dry columns and 3+ blocks over the sea. No piece beyond the channel: nothing is cut.
   - Waves turn toward a headland's tip from both sides (`FOCUS` 1.5): a stack may also come off where the wear alone reaches only 2/3 through, but then it must be 6+ high.
     Without this rule there were 1 / 1 / 0 stacks on the three seeds.
   - A stack is ground, only ever lowered, in `ColumnSampler.sample` (`Column.stack`): height map and far terrain show it. An arch keeps the cliff's top; far terrain shows its opening (`Column.arch`).
   - Of two that meet (5 blocks of rock between) arches win over stacks, stacks over caves, then the more worn. None within 40 blocks of a river or lake. Structures keep off both.
   - See it: `WaveWearScan` with `caves 42`; `SlopeView 3d 42 out.png -386,-3028,75,64,10` (arch), `5310,4948,1,64` (stack).
   - Since 2026-12-23 an arch is a round vault without noise from block to block; its height changes only slowly along the opening.
9. **High cliffs** (`SeaCliffs`, G1.7.2.1.10; the user allowed raising some hard, open coasts on 2026-12-23): at block scale in `ColumnSampler.sampleCore`, before the coves. The region maps don't change,
   so rivers, lakes and peaks don't either.
   - Where the rock is toughest (`tough`: slow noise, 900 blocks, from 0.1) and hard at the waterline, ground beside open sea gets 16-46 blocks back: a sheer face in the first blocks of land, whole on top, less where
     the land is high by itself. It eases off inland and toward sheltered water with the share of sea around (`Coast.exposure`, 0.34 to 0.08: about 130 blocks inland), and to nothing within 50 (from 200) blocks of a river, 20 (from 90) of a lake, and at deltas.
   - Measured before: within 16 blocks of the shore only 1-3 km per 48 x 48 km stood 30+ high, so high cliffs were too rare for high stacks.
10. **What is left of the old coast** (`OldCoast`, G1.7.2.1.10): large stacks and large arches. The only thing here that stands *above* the map's ground, in the sea.
   - Think of the cliff having worn back: a rib of sound rock between two cracks still runs out from it at the old height. Its foot stands on a shallow bank, for hard shores drop 50 blocks within 40.
   - Place: per 96-block cell the highest cliff (24+ within 24 blocks of the shore) on hard rock that open sea strikes (`OPEN` 0.5), where `tough` is over 0.5, off cracks. Of those within 1000 blocks only the highest stays, so they are a find.
   - The rib runs along the crack direction nearest to straight out, 24-104 blocks, while there is only sea and it is under 70 deep. Cracks that cross it (else its weakest joints) have opened, wider with more wear.
     Where the rock over an opening is thick enough for its span it is an arch (10-32 wide, up to 34 high, now and then two side by side); else, and more often further out, the roof has fallen and the pieces stand alone: stacks.
   - Shape from the rock: a ledge where a softer layer lies on a harder one and at some level joints; massive rock makes thinner slabs with a tilted top, softer rock cones. 0.86-1.12 x the cliff's height. Turf and the cliff top's biome (so its plants) on top.
     Openings are pure curves (`vault`), so they are as smooth as blocks can be. Roofs are checked with `SeaArches.spans`; one that rests on one side only has fallen.
   - Caves, small arches and small stacks keep away from it (`SeaCaves.find`), and so do structures and what digs (`seaCaveBlocks`). `Column.stack` marks it, `Column.arch`/`seaCave` its openings.
   - Kept per world and shared by samplers. See it: `WaveWearScan old 3 <seed>` (list with sizes); `SlopeView 3d <seed> out.png x,z,rot,150,12,90`; `WaveWearScan water <seed>` checks that rivers and lakes stay; `flat` as first word: without the raised cliffs.
11. **Chalk cliffs like Old Harry Rocks** (`ChalkCoast`, `ChalkHeads`, G1.7.2.1.11). Chalk is soft but whole, so the waves cut it back as a sheer wall and the land ends at the brink. Its own case: `WaveWear.HARD` is unchanged.
   - *Cliffs* (`ChalkCoast.top`, in `ColumnSampler.sampleCore` after the high cliffs): wherever the bed at the waterline is chalk (5+ blocks of it below, 24+ above for the full height) beside open sea. Level top 28-46 over the sea, never higher
     than the bed, so the line gets lower and ends where the bed dips. The face stands about two blocks from the water and is two or three wide. Same easing off inland and near rivers, lakes and deltas as the high cliffs. No random choice of coasts:
     the bed is rare enough, and a noise only cut good stretches to pieces.
   - *Coves* (`Coves.chalk`): round, sheer, 36 blocks apart, where the joints are most open. They give way to coves in hard rock.
   - *Headlands* (`ChalkHeads`, kept and drawn by `OldCoast`): at the most exposed point within 1200 blocks where at least half the land around is chalk cliff and 56+ blocks of shallow sea lie before it. It tapers seaward; narrow gaps at the joints cut
     it into flat-topped blocks, each smaller and lower. A gap near the cliff may still have its roof. Elsewhere a single pillar. Nothing within 300 blocks of an old hard coast, or beside rivers and lakes.
   - Calcite all through (`Column.chalk`: no flint, no overhangs), thin soil. Overhangs that start beside it stop at its edge (`Overhangs.grow`).
   - See it: `WaveWearScan chalk 3 <seed>` (`plain` first: without them), `WaveWearScan water` with `-Dchalk=true`, `ChunkCost` with `-Dnochalk=true`.

Switch off to compare: `GenTool --coasts 0` ; `GenTool --fjords 0`, `RiverScan --nofjords`.

## Talks to
- **Feeds** [[Deltas]]: `Coast.exposure` decides how much sediment the waves take.
- **Reads from** [[Rock types]] (hardness per cell, from `Erosion.hardness`), [[Oceans]] (where the sea is),
  [[World generation pipeline]] (glacial carving).
- **Feeds** [[Chunk filling]] and [[Biomes]] through the height map.

## State
- Works: unit tests `CoastTest`, `GlacialTroughTest.glacierReachingTheSeaCutsAFjord`.
- Map seed 8675309 (0,0), 304 px: the coast moves back 0-3 cells, unevenly; inland seas' shores move too.
- Maps seeds 42 and 7 (0,0) with `--coasts 0` vs 1: 2.4% / 1.7% of pixels change, all at coasts; looks the same at 304 px.
- Fjords on real maps (2026-12-19): 34 cut by ice of 600+ blocks on 8 seeds x 82 x 82 km, 17 of them 1,000+; numbers in [[Landmarks]].
- Not checked: riverscan, in game (shingle, chalk cliffs).
- **Old coast and high cliffs** (2026-12-23), 48 x 48 km round the origin, seeds 42 / 777 / 8675309:
  - Places with large stacks or arches 87 / 61 / 81 (one per 26-38 km2): stacks 84 / 42 / 60, arches 53 / 51 / 60, of them two side by side at 6 / 8 / 6 places. Pieces 45+ high 97 / 57 / 82, 60+ high 43 / 25 / 26, highest 85 / 77 / 78.
  - Small ones cut by the waves, before -> after: caves 313 / 162 / 230 -> 348 / 233 / 281, arches 30 / 16 / 17 -> 54 / 36 / 37, stacks 20 / 24 / 25 -> 35 / 27 / 41 (counted just before the last tuning of `TOUGH`, 0.4 to 0.5).
  - Shore raised (16 x 16 km): 10.8 / 7.7 / 6.8 %. Rivers, lakes, the highest peak and everything over 220 did not change. About 1% of the land rose by 5+.
  - Time on seed 42 (busy PC, ms per chunk, without -> with): spread out 3.7-9.7 -> 3.9-5.6; at such a coast 7.7-12.5 -> 13.8-14.4 on the first look, after that no difference that can be told from noise. Regions: nothing changed there.
  - Places (seen from the water; the spots to stand on are worked out, not tried in game):
    - 42: cone 85 high `/tp @s -3253 75 255 facing -3284 85 173`; arch 28 x 30 `/tp @s -6900 75 -5897 facing -6988 85 -5896`; two stacks 55 high `/tp @s 1456 75 -2919 facing 1369 85 -2917`
    - 777: two arches side by side `/tp @s 4 75 3795 facing -56 85 3732`; arch 32 x 34 `/tp @s 1349 75 -3146 facing 1388 85 -3225`
    - 8675309: sheer stack 59 high `/tp @s -5775 75 -2013 facing -5737 85 -1934`; arch with a stack before it `/tp @s 4654 75 -1866 facing 4692 85 -1787`; arch 32 x 34 `/tp @s 7562 75 10912 facing 7524 85 10834`
  - Pictures: ![[coast-large-arch.png]] ![[coast-two-stacks.png]] ![[coast-cone-stack.png]] ![[coast-double-arch.png]]
  - Not checked: in game.
- **Chalk cliffs** (2026-12-23), 48 x 48 km round the origin, seeds 42 / 777 / 8675309:
  - Open chalk shore with a cliff of 20+: 4.1 / 2.4 / 3.5 km -> about 21 / 15 / 17 km, 0.9 % of all shore; 10 / 8 / 7 stretches of 400+ blocks, longest about 1 km. Headlands 21 / 17 / 10 (one per 110-230 km2) with 44 / 31 / 17 blocks and stacks; pillars 34 / 16 / 17.
  - Water (2026-12-28, `WaveWearScan water` with `-Dchalk=true`, every 12th block of 16 x 16 km, without -> with chalk cliffs): rivers and lakes 0 columns changed on all three seeds; land now sea (coves) 444 / 221 / 586 columns, sea now land 110 / 66 / 180, of about 0.9 / 0.9 / 1.3 million land columns; highest ground and everything over 220 unchanged.
  - Hard rock (2026-12-28, `old 3 42` with and without `plain`): the same 87 places, 84 stacks and 53 arches, line for line.
  - Time on seed 42 (ms per chunk, best of three, without -> with): spread out 2.45 -> 2.35 (noise); at two such headlands 4.4 -> 13.5 on the first look, 2.6 -> 3.0 after that. Again on 2026-12-28, two runs: spread out 3.0 -> 2.9 and 2.5 -> 2.2 (noise), at the headlands 4.3-4.9 -> 12.8-16.1 first, then 2.5-2.9 -> 2.5-3.2.
  - Carving there (G5.2.12, 2026-12-29, `CarveCost`: processor time, 36 chunks round 8675309 (-2925,-4322), nine runs of the batch 50 code), without -> with chalk cliffs: first look about 9 -> 12 ms a chunk, after that
    about 5.5 -> 8. So they do make it slower. Of the extra samples a third is the one-time search for headlands (`ChalkHeads.find`), nearly all the rest the ground columns `WaterGuard.ceilings` asks for
    when it keeps caves off the water (among them `Coves.height`, a sixth). Tried, same blocks, dropped because the gain (2-6%) was within the noise: a box round each cove, one lake check per map cell, asking
    for open water before the ground.
  - **Made cheaper, same blocks (G5.2.12, 2026-12-29):** entrances, caves and the biomes' carvers each asked `WaterGuard.ceilings` for the same columns of a chunk, up to three times. It now looks once per chunk and
    sampler (`ColumnSampler.guardLooked`). `CarveCost`, chalk cliffs, two runs each, before -> after in ms a chunk: 8675309 (-2925,-4322) first 13.9 / 14.3 -> 10.4 / 9.6, again 8.3 / 8.7 -> 7.8 / 7.4;
    42 (-2340,-1067) first 15.2 / 13.0 -> 13.9 / 13.9 (noise), again 9.1 / 9.1 -> 6.1 / 6.5. Places without chalk gain at seed 42 too (again 6.9 / 6.9 -> 5.6 / 4.8), at 8675309 nothing clear. Blocks compared: 576 spread
    chunks of seed 42 (`BlockPrint`) and both cliffs. Chalk cliffs still cost more than none; what is left is the search for headlands and the first look. Not built: handing the fill's columns on to the carving, which is a later step of the chunk, so they would have to stay in memory.
  - Places (spots to stand on worked out, not tried in game): 42: five shrinking blocks `/tp @s -2370 75 -960 facing -2340 85 -1067`; 8675309: long white line with coves, headland and pillars `/tp @s -2950 90 -4395 facing -2900 85 -4250`;
    777: row of five blocks at 17244,-11424, `/tp @s 17330 85 -11540 facing 17322 85 -11442`.
  - Pictures: ![[coast-chalk-water.png]] ![[coast-chalk-air.png]] ![[coast-chalk-coves.png]]
  - Not checked: in game.

- Wave wear, 16 x 16 km round the origin (2026-12-21), seeds 42 / 777 / 8675309. Coast 218 / 216 / 448 km; hard and open 41 / 54 / 83 km; of that with a
  cliff of 14+ blocks 11.7 / 6.1 / 4.4 km. **Caves 69 / 39 / 32, arches 0 / 0 / 1, stacks 5 / 4 / 1**: enough places for caves, far too few for arches.
  The "stacks" are small low spurs a crack cuts off, not pillars.
  - Caves: 42: (6290,3120), (7100,3266), (5298,4936), (4172,3166); 777: (2824,-3272), (3656,-3630), (4076,-5042), (1666,-7714);
    8675309: (-7038,-1602), (-1566,-5504), (1850,-1426), (2646,-882).
  - Arch: 8675309 (262,-7504), 16 blocks through, crest 13. Stacks: 42: (7066,2470), (-436,-3036), (-340,-3048); 777: (2194,-3134), (854,1748), (6596,-7120);
    8675309: (7612,-5464).
- **Why no arches, and what they need** (measured before the coves): the wear reaches 10-20 blocks in from a side, so a headland must be about
  16-35 blocks wide with a crest of 10+. Cliff shore on headlands under 40 wide is 2.8 / 1.4 / 1.2 km, but with a crest of 10+ only 0.9 / 0.4 / 0.5 km: narrow ones
  are low, because the ground rises about 1 block per block from the shore. So block-scale coves have to cut back between the hard ribs *and* leave steep sides:
  - cut coves 15-40 blocks deep and 15-30 wide into cliffs of 14+ where the wear is 7+, with sea floor in them, sides of 2-3 blocks per block;
  - what stays between two coves is the headland. 18 of 93 / 22 of 63 / 9 of 39 weak spots have another one 24-56 blocks away, so about 5-11 such
    headlands per seed on this area without any new rule;
  - it lowers ground at the shore, so it belongs in `ColumnSampler.sampleCore` (height map, far terrain, biomes agree) and needs the generator bump.

- **Coves** (2026-12-21), same 16 x 16 km, seeds 42 / 777 / 8675309: **156 / 86 / 75**, of which 65 / 40 / 30 have another within 60 blocks.
  - Largest: 42: (5104,980), (-332,-3038), (-2774,-1592); 777: (2824,-3272), (1590,-7698); 8675309: (-7038,-1602), (-7586,-2224).
  - Wear counted again with coves: caves 69/39/32 -> 30/11/4 (the weakest spots are now coves), **arches 0/0/1 -> 0/0/2**, stacks 5/4/1 -> 4/2/1.
    Arches: 8675309 (262,-7504), as before, and (-7580,-2696), new, between coves: 9 blocks through, crest 10.
  - Cost: on 400 spread chunks no measurable change (2.2 / 2.5 / 1.2 ms with and without, columns only; "without" is this branch with coves off, not `main`).
    The first look at a cell costs more: the 40 chunks with the largest coves took 15-21 ms each the first time against 3-4, no more after that.
    Over all chunks that is 0.01-0.02 ms per chunk.
- **With waves that bend** (G1.7.2.1.7, 2026-12-22), same squares: **caves 95 / 44 / 41, arches 3 / 4 / 2, stacks 15 / 9 / 7**. About one arch place per 55-225 km of coast.
  - Arches: 42: (7082,2450) 14 through, crest 11; (5084,968) 18, crest 18; (-386,-3028) 20, crest 18. 777: (1642,-7698) 11, crest 15; (7690,-6798) 18, crest 12;
    (560,506); (574,-3452). 8675309: (262,-7504) 16, crest 13; (3776,-6242). Most lie on the neck between a cove and the sea, where a crack crosses it.
  - `WaveWearScan` used to drop an arch within 64 blocks of a stack, so older arch and cave counts are a little low. Counted the new way, with coves but
    no bending: caves 33 / 12 / 5, arches 0 / 1 / 2, stacks 4 / 2 / 1.
  - Cost against `main` (gen 40, `ChunkCost`, seed 42, columns only, two runs each): 400 spread chunks 2.3-3.0 -> 2.1-2.5 ms, 108 chunks at three cove coasts 1.4-1.9 -> 1.5-1.8 ms;
    the first time those coasts are looked at 1.7-1.8 -> 2.6-2.7 ms. The bending itself costs the chunk fill nothing until caves and arches read it.
  - The scan also lists the headlands nearest to wearing through: look there first if arches turn out too rare or too many in game.
- Checked in batch 41 (2026-12-22) against `main`, seeds 42 / 777 / 8675309: ground sampled every 24 blocks over 24 x 24 km has the same river and lake columns; 42 river mouths and 11 coves on region borders
  (400 x 400 blocks each, `RiverScan`, `DamScan`) have the same water steps and dams, only more cliff walls. Not checked in game.

- **Sea caves** (2026-12-22), same 16 x 16 km, seeds 42 / 777 / 8675309: **52 / 19 / 29**, 6-18 blocks deep behind the face, 5-8 high. Fewer than the scan's
  cave places (95 / 44 / 41): long low slopes, rivers and lakes near, and arch places are left out. `SeaCavesTest` checks roof, water, order, a region border, digging.
  - Largest: 42: (4032,3440) 18 deep, (6286,3138), (6838,2444) 16, (1442,-2118) 14; 777: (6276,-5444) 16, (7720,-6752), (6590,-7158) 12;
    8675309: (-6704,370) 14, (-7050,-1618), (-6368,806), (1830,-1456) 12. On a region border: 777 (-78,5858).
  - Cost against `main` (`ChunkCost`, seed 42, columns only, two runs each on a busy PC): 400 spread chunks 3.0-4.1 -> 2.7-4.4 ms, 108 chunks at three cave coasts
    2.7-3.8 -> 2.3-2.7 ms: no difference beyond the noise. The first time those coasts are looked at 3.8 -> 5.1-5.8 ms a chunk.
  - Not looked at in game.

- **Arches and stacks** (2026-12-22), same 16 x 16 km, seeds 42 / 777 / 8675309: **arches 3 / 2 / 2, stacks 3 / 2 / 5** (3 / 2 / 4 in batch 44), caves 51 / 20 / 27. Not looked at in game.
  - Arches: 42: (7082,2450) 7 high, (-370,-3030) 9 high and 20 through, (5084,952); 777: (7696,-6784), (574,-3452) small; 8675309: (262,-7504), (3776,-6242).
  - Stacks: 42: (6166,1634), (-3488,-2696), (7042,2476) beside the arch; 777: (1652,-7700), (1614,-7692); 8675309: (-7226,-1156), (-7038,-1642), (368,-7494), (-7048,-1674), (-720,-8012) (the weakest; gone in batch 44, probably from its new sea floor).
  - **Since batch 45** (rounded gullies shift the ground at cliffs by a little), 16 x 16 km: caves 48 / 25 / 20, arches 2 / 1 / 1, stacks 5 / 2 / 5 (before: caves 51 / 20 / 27, arches 3 / 2 / 2, stacks 3 / 2 / 4).
    Half of the spots moved, but they are not fewer: 32 x 32 km on the three seeds together hold caves 290 -> 286, arches 25 -> 19, stacks 21 -> 25. Only the gully shape does it: with the old `Gullies` every spot is back. The biome plays no part. The lists above are older. Now:
    arches 42: (-386,-3028), (5084,952), (9294,2106); 777: (7696,-6784); 8675309: (262,-7504). Stacks 42: (5310,4948), (-3488,-2696), (7044,2476), (6838,2442), (-3290,-154); 777: (2250,-3120), (1652,-7700); 8675309: (-6364,840), (-7224,-1156), (3776,-6242), (-694,-8094), (-720,-8012).
  - Cost against `main` (gen 43, `ChunkCost`, seed 42, columns only, two runs each): 400 spread chunks 2.1-2.9 -> 2.3-2.6 ms, 108 chunks at three of these coasts
    1.7-2.6 -> 1.7-2.4 ms: no difference beyond the noise. The first time those coasts are looked at 4.4-5.0 -> 7.3-9.2 ms a chunk.
  - `SeaArchesTest`: open at both ends, roof held on both sides, water shut in, stacks off the land, same in any order, far terrain, digging. None of the 17 lies on a region
    border, so that is only covered by the cave test (777 (-78,5858)), which uses the same code.

- **How many, over 48 x 48 km** (2026-12-22, `WaveWearScan amount 3 <seed>`, about 3 minutes a seed), seeds 42 / 777 / 8675309 (total). Hard, open cliff shore 59.6 / 34.8 / 38.1 km (132):

  | | caves | arches | stacks |
  |---|---|---|---|
  | before batch 45 | 321 / 182 / 255 (758) | 29 / 16 / 24 (69) | 20 / 25 / 26 (71) |
  | batch 45 | 312 / 182 / 245 (739) | 31 / 23 / 17 (71) | 22 / 16 / 32 (70) |
  | coves spread by wear | 302 / 172 / 220 (694) | 28 / 22 / 22 (72) | 29 / 23 / 25 (77) |

  - **Arches did not get rarer** with the rounded gullies: 43 of 69 stayed, about as many new ones came. The lower counts on 16 x 16 and 32 x 32 km were chance, so nothing was changed for them.
  - Two caves within 8 blocks of each other are rare: only 8675309 (16736,-14510)-(16726,-14510), 4 apart, and (4032,-15592)-(4022,-15602), 7 (terrain batch 46, all three seeds).
  - Now per km of hard cliff: 5.2 caves, 0.54 arches, 0.58 stacks; one arch per about 96 square km.
  - Coves of 12-16 blocks: 1247 of 2467 (nearly all exactly 14) before; now 227 of 8-12, 797 of 12-16, 428 of 16-20, the rest longer. The few caves lost are weak spots the coves now reach.
  - Near the origin now: arches 42 (5084,952), (7044,2476); 777 (7698,-6784); 8675309 (262,-7504), (3774,-6240). Stacks 42 (5310,4948), (-386,-3028), (6838,2444), (-3290,-154), (5114,4296), (-2806,-4234), (-3486,-2694);
    777 (1652,-7700), (2250,-3120); 8675309 (-7230,-1138), (-6364,840), (-720,-8014). Caves 42 (4032,3440), (6286,3138), (-4064,-4682), (4988,4042); 777 (6276,-5444), (1704,-7698); 8675309 (-7052,-1618).
  - **In terrain batch 46** (the shared climate changes erosion a little, so about half the spots moved): caves 313 / 162 / 230 (705), arches 30 / 16 / 17 (63), stacks 20 / 24 / 25 (69).
    Before the rule for the two sides was fixed there were 68 arches, and 10 of them hung on one side only: overhangs with a lone low block on the seaward side, such as 8675309 (10742,-3720). The old rule took everything
    on one side of the straight chord from mouth to mouth as one support, even a single block, and with a bent opening both "sides" could be the same rock. Now none (`WaveWearScan amount` names them, `rests` prints a place).
    Near the origin: arches 42 (5082,952), (7044,2476), (-364,-3030), (9296,2106), (-2966,-2062); 777 (7692,-6796), (1668,-7716); 8675309 (3774,-6240), (17832,-4782). Stacks 42 (6838,2444), (-2806,-4234), (-3488,-2696);
    777 (2236,-3138), (1614,-7692); 8675309 (-7226,-1156). On a region border now: only the stack at 1337 (-66,17012), among five seeds.
  - On a region border before that: only the stack at 777 (24490,20478) of these 149 arches and stacks (`WaveWearScan border <seed> x,z ...`); `SeaArchesTest.stackOnARegionBorder` covers it.
  - Sea columns with a land biome, 128 x 128 blocks of seed 42, batch 45 -> now: stack (5310,4948) 324 -> 21, cave (4032,3440) 459 -> 398, coves (5104,980) 581 -> 94. The rest is the usual ragged
    edge of the 32-block map cells along every coast (`WaveWearScan biome 42 out.png x,z ...` draws it red).
  - Cost against batch 45 (`ChunkCost`, seed 42, side by side): 400 spread chunks 3.5-4.1 -> 3.4-4.1 ms, 108 chunks at three of these coasts 2.0-2.1 -> 2.0-2.1 ms, first look at those 7.6 -> 7.5; the 16 surface biomes
    of a chunk 0.12-0.15 -> 0.11-0.15 ms.

## Gotchas
- Much chalk "shore" is shoals and bars whose map ground lies under the sea; they get no cliff, so counts of open chalk shore are far above what can have one.
- Where waves made sea of land (coves, a stack's channel, the open foot of a cave or arch) the biome is the sea's (`Column.toSea`, G1.7.2.1.9). `sampleCore` knows only the coves;
  `surfaceBiomeAt` and `surfaceYAt` ask `SeaCaves.seaFloor` for the rest. Under a roof the biome stays the cliff's.
- The biomes stored in a chunk (`TerrainChunkGenerator.biomes`) are the raw map's (`biomeAt`), **not** `surfaceBiomeAt`, since the first version: what `Biomes.refine` corrects shows in `/locate`, not in the chunk.
  Only columns that waves made sea (`wornToSea`) take the corrected biome so far.
- Longer coves move the caves, arches and stacks near them. After any change to coves or cliffs look the test spots up again (`WaveWearScan caves 42`, `amount 3 <seed>`).
- Sea caves: `Column.waterTop` stays empty over a cave (the height map sees dry cliff). Code that looks for water in a column must ask `caveWater`/`seaCave` too.
- `SeaCaves` reads the ground with `sampleGround`, never `sample`, or it would call itself.
- Overhanging lips (G1.9.8) follow the new cliff edge, so a few columns beside a cove stand 1-7 blocks higher than without it: not a cove raising ground.
- Wave wear reads many ground columns: test the map first (`Coast.exposure`, sea near), as `Coves.find` does. From `sampleCore` it may only be read
  through a sampler with `coves` off.
- The first try (RATE 7, 3 steps, hardness^2) wore every coast back ~4 cells evenly and ate small islands.
- Inland sea arms count as sea, so their shores are worn as well.
- Fjords (`Erosion.glacial`): only the 0.5 floor may drop to the fjord bottom; the over-deepening limit under the receiver must stay. Replacing it with the fjord bottom let high ice cells up to `FJORD_REACH` inland cut 60 below their receiver, and the new pits differed between neighbouring regions (RiverBorderTest, seed 8675309 region 0,0: 3 broken crossings at 280-500 m; fixed 2026-12-18 in batch 4).

- Fjords, why not in `Erosion.glacial` (measured 2026-12-19): with no plan rivers at all the region's ice still made none.
  Its cut per pass is small, limited by the receiver's level, and reset by the rivers; and a region doesn't see its valley's whole ice.
- The second wearing down of the plan's water levels must touch only rivers that run into a fjord: over the whole tile it
  moved rivers everywhere (riverscan steps of 3+: 15 -> 115).
- Ice streams ending in small hollows below sea level made closed ditches up to 6 km long: hence `SEA_CELLS`.

- Streams coming down a fjord's side (G1.9.15.1, 2026-12-19): all the extra steps of 3+ were streams on the new, steeper sides, none in the fjord
  or where the river meets its head. Fixed in [[Rivers and lakes]] (narrow torrents). Five fjord areas, no fjords -> fjords -> fixed: steps of 3+ 17 -> 45 -> 11, of 2+ 3590 -> 4684 -> 3882, walls 354 -> 507 -> 514.
  The 11 steps left are at seed 7 (24397,-21030), where the mountain falls 1.2-2 per block: a cascade. Walls left are dry rock
  faces on slopes: with `RiverScan --norocks` (rock cliffs off) most go (seed 12345: 152 -> 15, seed 1: 127 -> 2, seed 2024: 47 -> 9).

- The plan's climate grid has 512-block cells, so a narrow bay counts as land and can read 6-9 C too cold: two fjords still lie
  at 9.7 C (seed 1 (12672,-20608), plan 3.2 C) and 11 C (seed 2024 (19328,-1408), plan 1.6 C). Reading the sea cells
  around the mouth (1-5 cells, mean or warmest) doesn't tell them from the cold ones; a 64-block climate at each mouth costs
  0.3 s a mouth and still reads the second one at 5.8 C.

- `OldCoast` columns stand where the map has deep sea: anything that asks `sampleGround`/`sampleCore` sees water there. `sample`, `surfaceBiomeAt` and `surfaceYAt` know them.
- Slope, ledges and point of a cone must together stay under its radius, or it ends far below its height (`OldCoast.wall`). Sizes: use `Rib.high`, what really stands there, not `Piece.high`.
- High cliffs shift coves, caves and small arches along raised coasts: look test spots up again after any change to `SeaCliffs`.

## History
- 2026-12-23 chalk cliffs, coves, headlands and stacks like Old Harry Rocks (G1.7.2.1.11, feat/chalk-cliffs; needs the batch's generator bump)
- 2026-12-28 terrain batch 50: overhangs of other rock no longer reach through a chalk cliff. The chalk columns showed none of it, so its far end hung in the air (one block at seed 42 (-4766,67,-1396), `OverhangsTest`). On 684 squares of 96x96 with chalk cliffs, seeds 42 / 777 / 8675309: hanging blocks 1 / 0 / 0 -> 0 / 0 / 0, columns under or on overhangs 3343 / 2236 / 3192 -> 3260 / 2161 / 3058. With the wide grid and the shelf the large stacks and arches are the same place by place, plus one stack at seed 42 (-23748,-7980); chalk headlands 21 / 18 / 11.
- 2026-12-29 gentler foothills where ranges meet the sea ([[Tectonic plates]], G1.9.37) leave the cliffs as common as they were, though some spots moved. 48 x 48 km, seeds 42 / 777 / 8675309,
  before -> after: large stacks 84 / 42 / 60 -> 91 / 49 / 58, large arches 53 / 51 / 60 -> 56 / 56 / 66; caves 347 / 233 / 283 -> 341 / 245 / 301, small arches 53 / 36 / 37 -> 48 / 38 / 35,
  small stacks 35 / 28 / 43 -> 41 / 33 / 44; chalk headlands 21 / 18 / 11 -> 21 / 17 / 11.
- 2026-12-28 the shelf in front of coasts ([[Oceans]], G1.9.38) leaves caves, arches and stacks as they were: over 48 x 48 km, seeds 42 / 777 / 8675309, the large ones are the same place by place (stacks 84 / 42 / 60, arches 53 / 51 / 60); small ones without -> with: caves 347 / 234 / 283 -> 347 / 233 / 283, arches 53 / 36 / 37 unchanged, stacks 35 / 27 / 43 -> 35 / 28 / 43 (why one on 777 changed was not looked into).
- 2026-12-23 large stacks and arches of the old coast, high cliffs on some hard coasts, smoother small arches (G1.7.2.1.10, feat/big-stacks; needs the batch's generator bump)
- 2026-12-22 an arch needs a real side to rest on at both ends; one-sided overhangs are no longer cut as arches (terrain batch 46)
- 2026-12-22 cove lengths spread by wear, sea biome where waves made sea, amounts counted over 48 x 48 km (G1.7.2.1.5/.8/.9, feat/coast-follow-ups; needs the batch's generator bump)
- 2026-12-22 sea arches and stacks cut from the wave wear (G1.7.2.1.3-4, feat/sea-arches; needs the batch's generator bump)
- 2026-12-22 sea caves cut from the wave wear (G1.7.2.1.2, feat/sea-caves; needs the batch's generator bump)
- 2026-12-22 waves bend round headlands and into coves; arches from a crest of 8 (G1.7.2.1.7, feat/coast-wear)
- 2026-12-21 coves cut from the wave wear (G1.7.2.1.6, feat/coast-wear; needs the batch's generator bump)
- 2026-12-21 wave wear worked out, not used yet (G1.7.2.1.1, feat/coast-wear)
- 2026-12-20 tighter warm limit (G1.9.15.8, feat/fjord-limit, gen 38): the fjord at seed 7 (7552,3712), 10.4 C on the map, read 8.4 C on
  the plan, under the old end of 9 C. 6 x 6 regions, 8 seeds, 600+ blocks, up to 8 C / warmer: 9 / 5 -> 10 / 2; the nine cold ones keep their length and depth.
- 2026-12-19 batch 7 river check with the fjords, standard areas, `--norelief`, main -> batch: steps of 2+ 1843 -> 993, of 3+ 14 -> 1, above a bank 0 -> 0,
  walls 207 -> 235 (about 10 fjord sides; 14 are benches on chalk in one desert area without water, seed 8675309 (5600,2900), G1.9.30)
- 2026-12-19 fjords on milder coasts too (G1.9.15.6, feat/lake-depth). 10 x 10 regions, 8 seeds, cut by ice for 600+ blocks, by the
  map's temperature at the mouth, before -> now: under 1.5 C 10 -> 10, to 5.5 C 10 -> 10, to 8 C 5 -> 8, warmer 9 -> 12 (over 11.5 C 4 -> 2, the
  new ones at 9-11 C are shallow). New: seed 8675309 (24960,-28032), 2.9 km long at 6.7 C; seed 2024 (-30592,9600), 2 km at 6 C.
- 2026-12-19 streams on fjord sides without water walls (G1.9.15.1)
- 2026-12-19 fjords cut on the continental plan (G1.9.15.1, feat/fjords; needs the batch's generator bump)
- 2026-12-18 design; wave erosion and fjords built (G1.7.3.1-2, feat/b4-coasts)
- 2026-12-18 sea cliffs at block scale and shore blocks (G1.7.3.3-4, feat/b4-coasts)
