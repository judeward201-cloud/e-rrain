---
status: needs work
tasks: [G1.3.2, G1.5.2, G1.9.32, G1.9.15.2.5]
code: [gen.core.Hydrology, gen.core.Trunk, gen.core.RiverNetwork, gen.core.Rivers, gen.core.LakeBeds, gen.core.GiantFalls, gen.chunk.GiantGround, gen.chunk.ColumnSampler]
spec: ["Sources and rivers", "Lakes", "Height above nearest drainage (HAND)"]
updated: 2026-12-29
---
# Rivers and lakes

## What it does
Rivers start at sources in wet high ground, meander down valleys cut into the rock and reach the sea; lakes fill
basins and drain through outlets. Water never runs uphill and never stands as a wall.

## How it works
- **Two kinds of river:** big ones from the [[Continental plan]], and each region's own smaller rivers from sources
  (`RiverNetwork`). Both use `Rivers` for the same meandering shape and the same level solver.
- **Plan rivers are part of each region's drainage** (`Trunk`, G1.5.5.2.1, 2026-12-10): the plan river's path as a chain
  of region cells. Every trunk cell flows into the next one, through a bed just below the ground beside it
  (`Drainage.compute` with a trunk), in every erosion pass and in the final hydrology, so streams run into the plan river
  instead of cutting a second valley beside it. In `RiverNetwork` the trunk's edges are hidden and carry the plan levels;
  streams end on the plan river's path, keep their own width into it, and lose their meander warp within 5 cells of it.
- **The plan alone sets the plan rivers' water levels and widths** (`ContinentalPlan.waterLevels`, G1.5.5.2.2,
  2026-12-11): the ground along the paths, cut so it never rises downstream, worn smooth with the regions' stream-power
  rule (`PROFILE_CARVING` 3, less at the head: `HEAD_SHARE`), then solved. Every region then holds its ground to that
  (`Trunk.hold`, in each erosion pass and before the final drainage): trunk cells just above the water, banks within 48
  blocks of the channel never below it. A steep river is narrow (`WIDTH_DROP`: 1.5 blocks of its own drop to each side).
  Where the level stands above the ground (`pool`) the basin becomes a lake. Streams never run below the plan river
  they end in (`RiverNetwork.streamsStayAbove`).
- **Levels are solved over the whole network**, not per path: never rising downstream, tributaries meet at the
  river's level, region rivers come down to a plan river's level before joining, rivers pass through lakes at the lake level.
- **Streams on very steep ground** (G1.9.40): the bed is cut up to `Rivers.MAX_CUT` 8 deep to keep the water under 0.8 blocks of fall per
  block. Where that isn't enough it is cut deeper, up to `Rivers.DEEP_CUT` 24, until it falls by `Rivers.STEEPEST` 1.6 per block. Only region
  streams (`RiverNetwork`); the plan's levels use the old rule, so the region maps don't change.
- **Region river paths follow the ground** (`Rivers.valleyPath`): meander warp (weaker on steep ground), nodes moved
  to the lowest ground within 12 blocks, then the points of a cell move sideways together as one smooth bulge (up to
  6 blocks) toward the lowest ground. Rivers are no wider than their valley floor (`Rivers.valleyFloorHalfWidth`).
  Then `RiverNetwork.smoothNodes` evens out the bends at the nodes, along the main river (the upstream cell with the
  most flow); tributaries follow the moved node. Two passes: slope-following receivers (G1.5.5.7) turn between
  neighbouring cells more often (47% sharp node bends unsmoothed), and one pass left 15%, two leave 8%. More passes
  take the river off the valley floor and add water steps on steep ground (G1.5.5.9).
- **No shared banks between separate rivers** (G1.5.5.8, 2026-12-09): `RiverNetwork` used to cap a river's level at a
  nearby separate river's level plus the bank rise between them ("cross caps"). On steep slopes that dragged the
  upper stream into a gorge 20-40 blocks below the ground (seed 8675309 coast: 42% of river columns). Removed: each
  river keeps its own valley; RiverScan finds no water above a bank without them and fewer steps (mountain area
  5600,2900: steps>=3 116 -> 3, walls>=5 78 -> 10).
- **Lake beds** (`LakeBeds`, G1.9.32): erosion silts hollows up, so wide lakes were 1-5 deep. The drawn bed is lowered by the
  distance to the nearest map cell that is no lake (or a dry flat in one): nothing for 20 blocks, then falling by up to 1 in 6,
  levelling out toward 45 deep. So 100 wide gets about 3 in the middle, 250 about 13, 450 about 23 (round lakes; arms and islands make it less), with +-20% noise; a bed that was
  deeper stays, shoals keep gentle sides. It is the very last step of `ColumnSampler.sampleCore`, after water and biome are decided:
  shores, levels, banks, rivers and biomes can't change, and the region maps don't know about it (they keep the shallow bed).
  Distances come from the regions that own the cells, so there is no seam. Compare: `RiverScan --nolakebeds`, `LakeDepthDiag`.
  Two limits: at most 3 blocks deeper per block the ground lies under the shoreline (`SHOAL`), and beside a river crossing or
  passing the lake at another level 0.4 per block away from it (`SIDE`). Mean / deepest, before -> now: the wide lake at seed 42
  (2150,10300) 2.9 / 6 -> 5.0 / 14; the already deep one at (-12650,2400) 14.8 / 30 -> 18.3 / 33.
- **Lakes** (`Hydrology`): touching lake cells share the lowest level. Rims hold: ground just outside a lake rises to
  a rim flush with the water (`ColumnSampler.lakeRimFloor`). A river higher than a small lake it crosses covers it (a pool in the river).
  A column collects the lake cells near it once (`nearLakes`: level and distance from the drawn area); rim, fades and mouths all read that list.
- **Receivers follow the true slope** (`Drainage.compute`, D8-LTD, G1.5.5.7): each cell flows to one of the two D8
  neighbours bracketing the downhill direction of the filled surface, carrying the sideways error (damped 0.9) from its
  biggest upstream donor; below 0.05 blocks/cell it takes the steepest drop. Used by erosion, hydrology and the plan.
  River cells in straight runs of 8+ cells: 24-25% -> 5.5-8.5% (`StraightReachTest`).
- **Vertical waterfalls** (`Falls`, G1.9.15.2.1) on side streams and headwaters only: never on plan rivers or streams over 14 wide,
  which are boated. Not placed: read from the solved levels and the rock (`RockField.hardness` along the bed). Where a stream leaves hard
  rock (1.05+) for rock at least 1.4 times softer, the soft part is worn to a gentle bed (1 in 20) graded up from where it ends (110 blocks at
  most), and the height left over is one drop at the edge. That lowered part is the short gorge. A bigger stream and a larger contrast in hardness
  wear out a taller fall (5 to ~25 blocks). Above the lip the water is cut to nearly flat for 9-28 blocks; where the ground is too steep
  for that, the stream stays a cascade. Caps are lowered, then `Rivers.solve` runs again with the lips, so levels still never rise downstream.
  `RiverNetwork.level` is the water *below* a fall, `drop` its height, `falls` the list.
  In blocks (`ColumnSampler.behindFall`): river pieces above the face have no say below it and the other way round, which
  makes the face vertical, a shallow horseshoe round the plunge pool (an extra piece, wider and deeper for tall falls and big streams).
  `Column.fallTop`: falling water in front of the face, laid as the game's own flow leaves it (level 1 at the lip, then 8). Spray and roar: [[Waterfall mist and sound]].
- **Staircase falls** (`Falls.stairs`, G1.9.15.2.10): where the stream below a lip meets hard beds, each holds a shelf. `RockField.blockHardness` is read down the
  rock: a bed 1.3 times harder than the block on it and 3+ thick catches the water, which may lie worn up to 6 blocks into it. The water runs over it to where the ground
  falls away (45 blocks at most, at least as far as its pool needs), and drops again there if the same bed lies at that point; 4+ blocks per step. The last drop ends in a
  gentle bed as a single fall does. Basement and one thick bed have no such layers, so they keep one drop. The series may go further down than the single
  fall would (whose height the stream's size limits). Each step is a `Falls.Fall` of its own (`step` 0, 1, 2 ... downstream); two can lie in one cell, told apart by `k`.
  `RiverScan --falls` lists the steps, `--whystairs` says why a fall has none, `--nostairs` turns them off.
  Counted on 2026-12-22 (gen 43), 4 regions each: seed 42 (0,0 to 1,1) 5 staircases and 9 caves on 51 falls; 777 (-2,-2 to -1,-1) 8 and 16 on 103; 8675309 (0,0 to 1,1) 2 and 4 on 13.
  Good ones: staircase seed 8675309 (1889,10331), 42 (83,8159), each with a cave behind the top fall; cave seed 42 (616,9622), 8675309 (3087,9269). River changes upstream move them.
- **Rock round a fall** (`FallRocks`, G1.9.15.2.8): near a face every column is worked out twice (`ColumnSampler.fallRocks`), as ground above the fall and as
  ground below it. For each height between the two, `FallRocks.out` says how far the rock stands forward of the plain face (up to 13 blocks) or is worn
  back (up to 8). Hard layers (`RockField.blockHardness`) stand out, with air under them where the rock below is much softer; rock without layers breaks along joints into
  blocks ~4 wide, each broken off at its own height. The face leans back to a worn rim with one block of soil (`Column.thinSoil`). At the foot lies rubble of cobble,
  stone and andesite, mossy in damp forests (`Column.rubble`), higher under a taller face, with single blocks round and in the pool. Bare rock shows in patches in the gorge's sides
  (`FallRocks.gorge`). Everything is scaled by the height of the face at that place, so it ends by itself at the sides.
  - Water: within 2 blocks of the water above nothing changes, full wear only from 6, so the face right beside the water stays sheer and no bank opens. Pool columns are
    only filled from 6 blocks off. No hollow under a ledge beside water.
  - A ledge with air under it is only made if rock can be followed back from it to the face (`held`), else it is filled. Cave entrances keep off the whole face (`holdsLip`).
  - See it: `SlopeView falls <seed> out.png x,z,15,64,20` (without above, with below; looks at the fall). `FallRocksTest`
- **Caves behind falls** (`FallCaves`, G1.9.15.2.9): soft rock under a hard lip is worn back 3-7 blocks behind the falling water, 2-6 high. Read per fall
  (9+ high) from `RockField.blockHardness`: the lip is the 3 blocks under the stream, the hollow starts where the rock is 1.35 times softer and
  stays in the lower half of the face; taller and softer is deeper, less than 3 deep is no cave. `ColumnSampler.fallCave` cuts it after everything else, as `Column.roofLo`/`floorY` with
  `fallCave` set, so the bed on top and the height map stay. Under river water too: 3 blocks of rock stay under the bed, and no air beside water higher than the floor.
  The floor is level with the pool's water, so it is dry. `WaterGuard` keeps carved caves 12 under the floor; `holdsLip` covers its whole depth.
  See it: `SlopeView caves <seed> out.png x,z,25,40,8` (below: without the falling water).
- **Giant falls on main rivers** (`GiantFalls`, G1.9.15.2.5): the one exception to boatable main rivers, each with a way round on foot. Not placed: read from the plan's own
  river profile and the rock. A site is a river of 100+ plan cells of flow, running nearly level (6 up in 200 blocks) over 40 blocks of hard rock (1.3+), then coming down over rock
  at least 1.25 times softer or off a steep edge (plateau, fault). The height it would lose over the next 2,200 blocks is gathered in one drop of 36-68 blocks at the lip, more with
  more water and contrast; below it the bed is gentle (`BED`) up from where the old bed reaches that level: the gorge it has worn back. Only ever lowered; plan rivers joining in the
  gorge are worn down to it. At most the 2 strongest sites per plan tile, 16 km apart; none within 520 blocks of a region border (so nothing is blended), with another river
  beside the face, or where the river bends back past it.
  - Levels: `Segment.fall` (always at carve point 4, `waterLevel` there is the water *below*; `levelBefore` the end of a stretch) and `Segment.gorge`. `ContinentalPlan.carve` and `Trunk.floors` leave out river
    pieces on the other side of the face (`parted`) and give the gorge narrow steep sides. `RiverNetwork.giantFalls` puts an edge point exactly on the lip; from there it is an
    ordinary `Falls.Fall` (with `giant` set), drawn, worn (`FallRocks`) and hollowed (`FallCaves`) like the others.
  - **The way up** (`GiantGround`): on one side (`way`: never the side the river bends to, else the gentler one) the wall has slumped to a slope of 0.55 per block, from the pool's bank to an old terrace level with the
    lip, and the face runs out along it. The other side stays a wall. It also lifts the ground above the lip, which the 32-block map cells blur.
  - See it: `GiantFallCheck` (test class, main; args `seed label out.png [x,z ...]`) draws each fall and the walk, counts spills and water steps. `GiantFallDiag` lists sites, with `all` also why others were left out.
    `SlopeView falls <seed> out.png x,z,0,240`. Tests: `GiantFallsTest` (fast), `GiantFallWalkTest` (slow). `BoatScan` calls them `giant`: they don't end a boat's way (`--nogiants` turns them off).
- **Boats climb 1-block water steps** (`boat.BoatClimb`, `BoatMixin`, G1.9.15.2.3): a vanilla boat slides in under the upper water and sinks. At a step
  ahead of it the boat now counts as floating a little below the surface, so vanilla's own buoyancy lifts it (about a second per block, slowed down meanwhile). All boats, rafts and
  chest boats, with any rider; runs where the boat is steered (the rider's client, so it must have the mod). Not up 2 blocks at once, falling water or land. Any 1-block water step counts, also one a player built:
  water that stands level has no steps, so no check for a river.
- **HAND** (height above nearest drainage) is stored for later flood work ([[Floods]]).

## One river network (design, G1.5.5.2, 2026-12-10)
Goal: plan rivers and region rivers are one network with one set of water levels, settled when the region is built, and
chunk filling only draws it. Plan rivers stay global (the same in every region); regions fit their own rivers to them.
1. **One drainage** (G1.5.5.2.1, done): plan rivers are cells of the region's drainage (`Trunk`), see above.
2. **The plan sets the levels** (G1.5.5.2.2, done): the trunk's water level comes from the plan alone (`carveLevel`, already
   solved over the whole plan network) and erosion holds trunk cells at it, so streams grade down to that level by
   themselves and no stream arrives below it. `PlanLevels` (levels read back from the finished, blended ground, per
   segment with a 2048-block window) is gone. `Trunk.hold` keeps the ground beside a steep trunk up and cuts a valley floor as wide as the channel; the chunk sampler builds banks up beside plan rivers (Gotchas).
3. **One drawing path** (G1.5.5.2.3, 2026-12-12): `ColumnSampler.prepareRivers` draws only the regions' network edges;
   a plan river is its trunk edges (`RiverNetwork.plan[e]`, kind 2), owned cell by cell like any river, so every region
   draws it the same. Width rule: a trunk cell takes the plan's width at its point (`Trunk.halfWidth`, the width
   `Trunk.hold` keeps a floor for, not narrowed again); other cells their flow's width, at most the valley floor.
   `insidePlan`, `planCap` and `hidden` are gone (streams are drawn into the plan river; `streamsStayAbove` keeps them
   at or above its level). RiverScan, 42+3 standard areas (`tools/riverscan.py`): main walls 72, steps>=2 2179; branch
   72 / 2147, water -3.5% (lowland plan rivers -3..-6%: the trunk path between cell points is less winding than the
   plan's own path). Trunk width = max(plan, flow): walls 324 (wider than the held floor), so don't.
Then G1.5.5.1 (routed plan paths) can go on: a routed path only moves the trunk cells, and the regions follow.

**What was left over** (G1.5.5.2.5, 2026-12-28), measured with `LeftoverDiag` on 27 regions of 4 seeds, about 11,000 plan river cells:
- **Length:** plan rivers were drawn 5.0% shorter than planned and up to 21 blocks beside their path. 3.6% of it came from `smoothNodes`, which also smoothed stretches that already follow the plan's
  smooth path; it leaves those alone now. More pieces per edge are not worth it: 8 instead of 4 would win back 0.7% for twice the pieces.
- **Cells without an edge:** on land they all have less water than `Trunk.DRY_FLOW`, on purpose. Cells at or under sea level had none even inside a pocket the river goes on through
  (`Drainage.throughPockets`), so where the drawn ground stood a little higher the river was cut by dry land (seed 6686600550379519916 (-905,-11795), 18 blocks) or stopped in the
  sand before the sea (8675309 (-4223,5015)). Pocket cells are edges now, and `RiverNetwork.mouths` leads a plan river over the last sand (at most 4 cells, while there is land on its way).
  So a river edge's next cell is `RiverNetwork.down`, not `RegionMaps.receiver`, which is -1 in the sea.
- **Narrow starts at region borders** (`fed`): 8 of 241 rivers coming in over a border start narrow and only 1 is over 3 blocks narrower than it came in, for another reason. Left as it is.
- River scan, all 50 areas, before -> now: water +0.7%, steps of 2+ 242 -> 242, of 3+ 0, walls 1053 -> 1053; dams on 47 areas 69 -> 67 (both without ponds). Drawn length 98.7% of the plan, at most 10 blocks beside it. `RiverMouthTest`.

**Over plan tile borders** (G1.5.5.30, 2026-12-22): both plan tiles read the rivers that cross their border from one shared strip of
land (`PlanGates`, [[Continental plan]]), so a river goes on in the next tile, one way and at one level (`ContinentalPlan.holdStarts`). `Trunk.toEnds`
adds the way beyond the border, or the river's last cell in the first tile would end it there.

## Talks to
- **Ends at** the head of a delta where there is one: its branches are ground cut below the sea, not part of the network ([[Deltas]]).
- **Reads from** [[World generation pipeline]] (terrain, flow), [[Continental plan]].
- **Feeds** [[Chunk filling]] (water blocks), [[Biomes]] (river biome), later [[Floods]].

## State
- Works: solved levels, valleys to the sea, lake outlets keep the lake level.
- Known problems: a river from outside a region's grid is too small in that region's erosion ("What is left at region borders"); plan rivers look straight on mountains.

## Gotchas

- Levels next to a giant fall: use `Segment.levelBefore(k)` for the lower end of a stretch, not `waterLevel[k + 1]`, or the drop is smeared over 32 blocks.
- The terrace above a giant fall follows the river's unrounded level away from the water (`GiantGround.shape`, `level`): with the rounded one it was flat steps with ruler-straight edges, and it must run out upstream along a winding line (777 (42865,26376)).
- Anything that lets one river piece shape ground beside another must ask `behindFall` near a giant fall, or the water above the lip and below it pull each other's banks.
- Terrain batch check 2026-12-17: RiverScan counts ledge risers of G1.9.7 small relief as ground walls (walls>=5 26124 vs main 12). Scan with `--norelief` (RiverScan flag; `RiverScan.scan(..., relief=false)` in tests) to judge rivers. Without relief the batch has walls 39 (main 12) and steps>=3 87 (main 29): ridge lines account for ~20 (`low_5254_8070`), plateau escarpments for the rest (rivers crossing a 35-85 block escarpment make 3-4 block water steps and up to 12 block walls: seed 42 `low_6022_8582`, `low_6790_8838`). No water above its bank (above2 0).
- Lake cells are drawn as discs (`ColumnSampler.lakeEdgeDist`, radius 0.85 cells +- 0.15 noise), not 2-cell squares: squares left straight shores with right-angle steps (G1.5.5.18). A radius above 1 cell reaches into lower rivers beside the lake and makes 3-5 block steps (riverscan `usr`, `val`). Inside a lake's area a river channel at most 1 below the lake is cut on into the lake, so ground that rounds to the lake's top block doesn't stand as a dry strip between them (G1.5.5.12); lower rivers are left alone (that made steps).- Plan levels can lie far below the ground (PROFILE_CUT 40) or above it on one side (steep hillside), and the plan
  rivers are narrower than on main. Checker 2026-12-12 found V-shaped ravines and rims: RiverScan walls>=5 279 vs main's
  156 (seed 42 (19710,13196): the channel's ragged edge, up to 1.4 half-widths out, was drawn over hillside 5-14 blocks
  above the water; seed 8675309 (40828,38000): a steep mountain river on a hillside, ground 8 below its water beside a
  one-block rim; (40626,37793): a steep plan river beside a big one 15 blocks lower). Fixed 2026-12-12 (fixer):
  `Trunk.hold` also caps the ground (a valley floor flush with the banks out to 1.45 half-widths + 16 blocks, then
  rising 0.5 per block, `VALLEY_*`); `ColumnSampler` builds the bank up beside plan rivers (`PLAN_FILL_FALL` 1 per
  block from each plan river's own level). The bank never covers a channel: the rules for that (`PLAN_OWN_DROP`, `planOver`) are gone
  since 2026-12-28, see "Drawing rules taken out". Don't cap that bank by the blended water level: walls went 18 -> 67..90 at (40832,38016).
  RiverScan, 42 areas (sel/val steep lists + 12 seed 42/1337 areas + w1..w5): main walls 174, steps>=2 2191; branch
  before the fix 348 / 2205; after 161 / 2041, water -1%.
- The trunk must be unbroken: two segments share the cell where they meet, and the one further downstream has to own it.
  A rounding error in the comparison (flat rivers, equal levels) once ended the river there and a full-size region river ran on beside it (`TrunkTest`).
- The flood in `Drainage.compute` reaches a trunk cell only from its own next cell. Without that, lower ground beside the
  river was reached first, the forced receiver was not lower, and the plan river's flow leaked out next to it.
- Reading a river's level from the ground across its channel must count a lake as its water, not its bed (`RiverNetwork.overLakes`): wide rivers came into a lake 4-5 blocks below it, the lake standing as a dam beside them.
- A plan river that ends at the edge of its plan tile (65,536 blocks), not in the sea, must stay up at the land there:
  kept below the lowest dip upstream it ended in a 45-block pit (seed 42, (1408, 10624)). Don't fill every basin of the
  raw terrain instead: that made lakes and walls everywhere (walls 156 -> 77,000 over the 45 scan areas).
- Cut the profile so it never rises *before* wearing it down. The other way round leaves flat water, then a drop.
- A wide river on a steep winding stretch lies beside its own next bend: a water step between them. Hence `WIDTH_DROP`.
- Two plan rivers that run side by side before they meet, the side river steep, still make a wall between them (seed
  8675309, (40626, 37793)): the paths are the cause (G1.5.5.1).
- D8-LTD (G1.5.5.7) costs some water steps: RiverScan steps>=2 as a share of water columns, main -> LTD (2026-12-10):
  seed 8675309 steep coast 2.4% -> 4.1%, mountain (3000,900) 5.1% -> 5.5%, seed 42 (3000,3000) 0.2% -> 1.6%; other areas
  about the same, and fewer ground walls in the mountains. Water above a bank stays 0.
- `check.ps1 -Areas` scans for the `chunk` and `core` scopes, without small relief (G5.4.6, G5.4.15).
- Climate feeds the river plan (rain, glaciers), so any climate change moves rivers. Layout-tuned tests (`RiverIncisionTest.coastalStreams...`, `BanksCheckTest.lowlandBanks...`, `StripTest.lakeStripOneAboveFilled`) sit on one spot each and swing a lot between nearby windows (banks 0-56%, strips 0-8): after the climate halo (G1.5.3.1) their limits were widened and the coastal test now also asserts no river water below sea level. The coastal stream at (3300..3480, 2540..2680) seed 8675309 has ~70% of columns >20 below the ground (river cuts a steep-coast gorge): still open under G1.5.5.
- D8-LTD needs donors handled before their receiver: `Drainage.compute` walks the pop order backwards (upstream first). A receiver must stay strictly lower on the filled surface, or flow could cycle (`DrainageLtdTest`).
- Banks start flush with the water (`ColumnSampler.BANK_START` -1), raised by the river's drop over ~2.5 blocks so a bank
  is never below the water just upstream of it. `sample` also raises a dry column beside river or lake water to that
  water's top, so water never spills. Don't start banks higher: at +1 they stood 2 blocks over every river (user
  screenshots, 2026-12-08).
- The lake detail fade (`lakeFade`) must ease out with distance from the lake's drawn area: switching it on per
  cell made 12-block ground steps at the area's edge.
- Thin dams (G1.5.5.21, 2026-12-15), counted by `tools/damscan.py` (`DamScan`). Two causes, both inside one river, not
  between two: (1) the ragged edge was a share of the width (30% + 10%), so on a wide river it moved further than its noise
  is wide and broke the edge up into pools behind strips of land; now at most `LOW_BAY_MAX` 8 and `FINE_BAY_MAX` 1.5 blocks.
  (2) On a steep plan river the bank of its own upstream pieces reached over the channel just below them, as arcs of land
  1-2 blocks wide; since 2026-12-28 no bank covers a channel at all (G1.5.5.4).
  Strips beside the ponds of a [[Floodplains|floodplain]] are no dams and left out since 2026-12-28 (67 of 73 in the `low` areas; `--ponds` counts them).
  Left: lake and sea ponds on flat shores, region rivers side by side at other levels, plan rivers dropping more than 3
  blocks within a channel width (seed 6686600550379519916 (-6584,3673)), a lake 2 above a river (seed 42 (3285,3477), G1.5.5.19).
- Where a river meets a lake (`RiverNetwork.backwater`, `outlets`, 2026-12-15): a lake holds the river running into it up to
  its own surface when the river is at most `BACKWATER` 8 blocks below (2 until 2026-12-19; 0.2 below rounded to a one-block ledge across open
  water, seed 8675309 (40633,38717)); the outlet comes down at 1 in 24 instead of 2-3 blocks at the lake's edge
  ((40437,38760)), not past a lower lake. Inside a lake the river's channel is cut on into its bed at any depth.
- Thin strips of land flush with the water or one block above it, between two bodies of water at the same level
  (river and river, river and lake, two lake basins; up to 5 blocks wide), are drawn as water (`fillStrip`, 2026-12-09,
  G1.5.5.13). Points of land where two rivers meet stay flush with both: they are not strips (`StripTest` allows ~35
  of them per 80x70 blocks on the user seed). A strip column next to dry ground lower than the water is kept, or the
  water would spill.
- `sample` reads its 4 neighbours once (shared by the strip and spill checks) and up to 8 more for strips, through
  `sampleCore`. Columns more than `DRY_MARGIN` (4) blocks above the blended water level skip all of it (G1.5.5.14,
  2026-12-09: ~26% faster near water than before; `SampleSkipTest` checks the skip changes no column). The result must not depend on the
  rectangle given to `prepareRivers` (neighbours may lie up to 8 blocks outside it): `BanksCheckTest` guards this.
- Never move the points of a river path one by one to fit the ground: each picks its own side and the river zigzags
  every ~10 blocks (seed 8675309: 24% of in-cell bends over 40 degrees, vs 15% for the plain warp). Move them together
  as one smooth offset. `RiverKinkTest` guards this.
- A plan river can stand ~10 blocks above a region river valley that runs right beside it (seed 2025, (3056, 4047)):
  the plan level is capped only from the ground across its own channel, and the other river's banks lower the ground
  next to it. Same on main before 2026-12-08; needs plan and region levels solved together (G1.5.5.2).
- **Islets in a lake are no shore on the map** (G1.9.32, batch 7): fine detail lifts a lake cell's ground to the water, so the map's
  distance says 130 blocks while dry ground is one block away, and the bed fell 16 blocks there (seed 42 (-12654,2397)). The
  ground's own depth has to limit it, measured from where it would be dry (`floor(lakeS) - 1`), not from `lakeS`; and without a river's
  channel, which can cut through an islet.
- Falls lie wholly in one region's own cells (`Falls.own`), so neighbours never disagree; near region borders there are none.
- `RiverScan` skips drops of 4+ (walls of 5+) round a fall's face and prints the number of falling-water columns; water above a bank still counts there.
  `--nofalls` switches falls off, `--falls rx0,rz0,rx1,rz1,n` lists them by region with n profiles.
- RiverScan PNGs shade height in 64-block bands: the rings are the renderer, not terraces.
- Water walls are the classic bug. Count them headless with `runRiverScan` before going in game ([[Testing]]).

- Rivers and lakes are drawn over land biomes, so vanilla's "no villages in river biomes" doesn't help: surface structures are
  kept off river and lake water by `StructureFit` and `StructureWater` ([[Structures]]).

- Plan rivers as trunk edges (checked 2026-12-12): an edge between two cells of one plan river follows the plan's own path (`RiverNetwork.toTrunk`), not the chord between the cell points, which cut every bend (-6% length, -3.5% scan water on lowland). A trunk edge starts at full plan width even when unfed (a trunk cell whose upstream cell is outside the grid or a gap got a 1.5 trickle start: 27 of 344 edges in one region). Trunk cells with cell height <= 0 (the sea mouth) have no edge (no receiver): not gaps on land. Diagnostic: `TrunkDiag` (args seed x z ...).
- River ends (G1.5.5.23, 2026-12-17, user spots on seed 8675309), three causes:
  (1) A lake cell on a river's way had no channel, but a lake of one or two cells is mostly ground above its own level: ten
  blocks of land dammed the river ((41089,38636)). `RiverNetwork.lakeCrossings` gives such cells an edge at the lake's level;
  cells that are all open water still have none. So an edge's cell can be a lake (`river` 0): ask `edgeOfCell`, not `river`.
  (2) Plan cells the region's water doesn't run through (flow under `Trunk.DRY_FLOW` 75) were drawn at the plan's
  full width with a trickle's depth: round shelves 1-2 deep ((40300,38770), (40132,38747), (39650,38520)). `Trunk.dry` leaves
  them out. Flow from over the grid's edge isn't known, so cells downstream of the edge never count as dry.
  Don't test against a share of the planned flow: that dropped real rivers smaller than planned (seed 42 (9328,12432)).
  Plan rivers also begin narrow and are never wider than their own flow makes them (`cellHalfWidth`), or the first cell with
  water stood there as a blunt river end 100 blocks wide.
  (3) The built-up bank of a plan river went on over the sea floor, a ridge round a pit ((39749,38554)): none at sea level now,
  and the channel eases into the sea floor over `MOUTH_EASE` 10 blocks of depth.

- Rivers at region borders (measured 2026-12-17, G1.5.5.24, `RiverBorderScan`; 18 regions, 3 seeds, on feat/river-ends). Plan rivers
  always continue. Region rivers often don't: of 187 border crossings 57 end dead at the border (no river in the next region's
  cell) and 45 begin there out of nothing; 74 of these 102 have no partner within 48 blocks (main: 112 of 206, 80). Examples:
  a river 40 wide stops at (-8167,9836) on seed 6686600550379519916; (879,8178) and (6301,8208) on seed 8675309.
  In 52 of the 102 both regions have about the same flow in the cell, but only one marks it as a river: marking starts at sources
  (`Hydrology`), and a likely reason is a source further than the 768-block margin upstream, which the next region never sees
  (not proven). In the other 50 the flow differs: the two regions drain that ground differently.
  This is not where the thin dams come from: 10 of 108 dams lie within 64 blocks of a border (5.7% of the river length does).
  **Fix (G1.5.5.24):** `RiverNetwork.borderRivers` marks, before a region's network is built, every river of a side neighbour
  that crosses into this region (neighbour-owned cell, receiver here, or the other way round), and follows it down this
  region's receivers, from the cell and from the neighbour's receiver, to the next river, lake or sea. Only the finished maps
  of the region and its four side neighbours are read (no networks), so the result doesn't depend on build order
  (`RiverBorderTest`); `network.river` holds the marks. `prepareRivers` starts a river coming over a border no higher than it
  left (`inflowEnd`). Broken crossings 102 of 187 -> 24 of 209; dams in the fixed areas 108 -> 109, near borders 10 -> 10.
  Gotchas: importing all of a neighbour's rivers in this region's cells (not just the crossing ones) doubled the small
  streams along the border, dams near borders 20 -> 122. Left: 14 ends are rivers the region itself only got from another
  neighbour (one step of carrying only); 10 starts lie within 48 blocks of the river they belong to. Building a network now
  loads the four side regions.
  **Water in plan rivers (G1.5.5.33):** whether a small main river has water (`Trunk.DRY_FLOW` 75) was each region's own guess, and side
  streams near a grid's edge drain differently in the next region: seed 8675309 (29312,57184), flow 315 against 71, a river on one side
  and a dry valley on the other. `RiverNetwork.planFlow` agrees it before the network is built: of the regions that see all of a cell's water,
  the one with the most counts; where none does, the plan's width. It also sets the width, and past the neighbours' grids the river goes on
  with that water. A diagonal region is loaded only if a main river runs through the shared corner. Gotcha: `RegionMaps.river` and `Trunk.dry` still
  hold the region's own view; read `RiverNetwork.river` for what is drawn. Check: `BorderAgreementTest`, `BorderClimateScan`.

## Boats on main rivers (G1.9.15.2.4, G1.9.15.2.2)
- A vanilla 1.21.1 boat can't climb even one 1-block water step (tested on a server: it slides in under the upper water and sinks; going down is fine).
  `Boat.getStatus` counts it as under water before its floating is worked out. Ours climb one block at a time (`BoatClimb`, see How it works).
- **Test:** `gradlew runBoatScan --args="--seed 42 --list"` (`BoatScan`; `--rivers` 4, `--tile`, `--regions`, `--threads`). Follows the longest plan rivers of a plan tile up from the sea on
  drawn columns, the way with the fewest obstacles, boat = 2x2 water columns. 1-block steps are passable; falls of 2+, three steps right behind each other, narrow and dry places stop it. Cut into stretches of 2,000 blocks that run in parallel (`--split`), 2-3 minutes a seed; same stops as in one go (`--split 0`).
  `--oldLevels --openChannel 0` shows the rivers without G1.9.15.2.12.
  `BoatScanTest` follows the lowest 3,000 blocks of one river (slow). Overhangs above the water are not checked.
- **Result 2026-12-22** (gen 40, 4 longest rivers of tile 0,0 per seed), how far a boat gets of all blocks of river, vanilla -> climbing:
  seed 42 10.8% -> 82.2%, 777 10.3% -> 96.2%, 8675309 7.4% -> 79.7%. 7 of 12 rivers are open to the head; no falls on any. A river has 99 to 733 steps, in rapids 100-300 blocks apart on average.
- **Breaks in the rivers, partly fixed 2026-12-22 (G1.9.15.2.7, feat/river-breaks):**
  - A plan river's cells in a small pocket at or under sea level (`Drainage.POCKET`, 256 cells) counted as the sea: the river ended there and `Trunk.dry` left the
    rest undrawn (seed 42 (49697,41217), 400 blocks). `Drainage.throughPockets` lets the river pass on when it has land further down. A patch that touches the grid's edge still ends it.
  - The pocket's size counts past the grid's edge too (`seaBeyond`, ground before erosion), so two neighbouring regions judge it alike. No river was found cut off by this.
  - **Dams, solved 2026-12-22 (G1.9.15.2.12, feat/river-levels):** where a river fell steeply or dropped into another one, the built-up bank of the higher water lay across the lower channel.
    The plan now gives rivers levels that fit, and the channel is kept open. Of 23 dams on the 12 rivers looked at, 22 came from a river's own steep bends, one from two stretches side by side, none from crossings
    (those were on smaller rivers). Three rules in the plan:
    1. `Drainage.uncross` (plan only): two plan rivers could run through each other over the two diagonals of a square of four cells, up to 87 blocks apart in height (seed 777 (62972,23256)). The one with the higher
       receiver takes the other's, so it joins it. Crossings per tile 12 / 24 / 8 -> 0.
    2. `RiverLevels.meet`: water closer to a lower channel than its height above it comes down (never below the levels the next tile knows at the border), and the drop moves up the river. A river with twice the water is a bigger one:
       side rivers are down at its level where they reach its edge, not its middle.
    3. `RiverLevels.narrow`: a wide river closes in like a funnel above a steep drop, down to a half-width of 3; its round end lay over the chute.
    The whole channel stays open (until 2026-12-28 only half its width, `OPEN_CHANNEL`). **It needs these levels:** without them (batch 42) the dams became steps up to 11 high.
  - **Result** (tile 0,0, 4 longest rivers, seeds 42 / 777 / 8675309): boats get 89.7 / 86.0 / 67.6% (gen 43) -> 99.8 / 99.9 / 99.4%. On the rivers' own line round 29 spots with dams: dry blocks 1,056 -> 0,
    no step of 3+, steps of 2 at 4 places, all on steep small upper stretches (main 2). `RiverScan` on the same 29 squares: steps of 2+ 56 -> 34, water above banks 0. Tile-edge and lake spots of G1.5.5.30 unchanged. The plan tile takes about as long as before.
  - **Torrent that stopped a boat, solved 2026-12-22 (G1.9.15.2.13, feat/rapids-deltas):** seed 8675309 (39026,59026). The river went from 3 to 18 blocks half-width within 19 blocks at the foot of a steep stretch, and winds back past it:
    the wide level water reached over the torrent, and its level, blended in, pulled the torrent down 7 blocks at once. `RiverLevels.narrow` now also holds the lower water back (`OPEN_BELOW`): it opens only as far as it has room beside
    the torrent. Water levels don't change. Steps of 2 there 3 -> 0, walls of 5+ 11 -> 0; at the 49 steepest spots of three seeds steps of 2+ 34 -> 23, no dry blocks. `BoatScan` 99.8 / 99.9 / 99.7% (was 99.4%), nothing stops a boat on the 12 rivers.
    A gentler steepest slope (`PROFILE_SLOPE` 0.4) left a step of 2 there. Plan tile time unchanged (0.09-0.10 s). `LineScan --steepest 16` finds steep spots by itself; `SegPeek` prints planned and drawn segments round one.
  - **In terrain batch 46** boats get 99.8 / 99.9 / 98.6% (`main` 99.4% on 8675309): three 1-block steps in a row at (38533,59005) stop the boat, because the side river that joins there changed with the shared climate. Solved, see G1.9.15.2.16 below.
  - **Rivers that ended high above the sea, solved 2026-12-23 (G1.9.15.2.14, feat/river-leftovers):** seed 777 (4738,50094), 16 dry blocks. The round head of a fjord's trough ([[Landmarks]])
    reaches back over the river's last stretch, up to the trough's half-width; the plan still had the river 16 above the sea there, so it ended on top of its own bank. `ContinentalPlan.mouths` brings a river down to
    sea level where the regions' sea begins: in a fjord's trough (`Fjords.water`), and on a steep coast where the sea begins between two carve points. A river that is held up from the next
    tile (`holdStarts`) comes down to its mouth too. Plan points more than 2 above a sea they have reached, seeds 42 / 777 / 8675309: 27 / 10 / 6 -> 2 / 0 / 0 (the 2 are at (232,4499), beside a tile border, where the level the next tile knows is probably what holds them up).
  - **Three steps in a row in a hairpin, solved 2026-12-23 (G1.9.15.2.16):** seed 8675309 (38533,59005). A river doubles back on itself at a junction, its two arms in one channel, and fell 4-5 blocks from one arm to the other.
    `RiverLevels.bends`: such water stands level round the bend, the drop moves up the river. Bends that still fall more than a rapid: 82 / 91 / 120 -> 61 / 70 / 65; none of them stops a boat on the 12 rivers.
    Checked on the drawn water in terrain batch 47, at every bend of that list: places with three 1-block steps in a row 23 (main) -> 26, such steps 95 -> 86. So the rule solves the known place (3 -> 0,
    `BoatScanTest.noStepsInARowInAHairpin`) but not steep hairpins as a whole; at some the drop only moved. `RiverLevelsTest.steepBends` counts arms within `ONE_CHANNEL`, like the rule. Counting only arms whose narrowest
    channels touch (95aa5c2) left out 7 of the 18 bends with steep drawn water.
  - **Result:** `BoatScan` 99.8 / 99.9 / 99.9% (batch 46: 98.6% on 8675309), nothing stops a boat. `LineScan --steepest 16`, steps of 2+: 14 / 11 / 7 -> 15 / 11 / 5, dry blocks 0 / 3 / 0 -> 0 / 1 / 0. A plan tile takes about 10 ms longer (best of 4: 114 / 109 / 110 -> 122 / 126 / 116 ms); chunk filling itself is unchanged.
  - **Side streams near giant falls (G1.9.15.2.15):** batch 46 left 2 steps of 2 at 777 (-9246,-5033) (10 before) and 1 at 8675309 (56471,-42762) (9 before), none at (33541,49697) and (33817,49584). The three are on
    trickles 3 wide where the hillside itself falls 0.8-1.1 per block: cascades, left as they are.
  - `BoatScan --near x,z` follows only 400 blocks up and down a spot (seconds). It called a giant fall "narrow" because climbing 48+ blocks cost more than the dry rim beside it. `CellStages` prints a map cell's height after each stage
    of the region pipeline; `SegPeek` also lists the map cells.
  - **Quick check:** `LineScan` (test class, main) walks the drawn centre lines round given spots and counts dry blocks and steps, half a minute for 10 spots. `PlanClashDiag` says why a stop is there. Use `BoatScan` only for before and after.
- **Rapids (G1.9.15.2.2, on since 2026-12-22, feat/rapids):** `ContinentalPlan.RAPID` = 3 rounds the plan levels down to flat reaches 3 blocks apart (`reach`), so the 1-block steps
  come in groups with longer flat water between. 0 = off. Compared with `runBoatScan --rapid N --rivers 2`, groups of steps and typical flat water:
  seed 42 230 / 1594 (off), 206 / 2087 (2), 160 / 2606 (3), 147 / 2708 (4); seed 777 222 / 3808 (off), 131 / 4061 (3). Boats get equally far at every value.
  `runRiverScan --norelief --rapid 0` against 3 on 8 areas of 400-500 blocks: no new dams, walls or water over its banks.
  Rapids lie at fixed heights, not where the rock is hard. Not seen in game.
  Batch 42 check, rapids alone against main on every 256-block square with a main river in 119 regions of the three seeds (10,880 squares; before the bank and strip fixes): no water above its banks,
  steps of 2+ 3,539 -> 3,904, of 3+ 496 -> 431, highest step no higher. Lakes on main rivers can stand up to 3 lower: at (38144,64256), seed 42, the shore moved in about 100 blocks and low islands appeared.

## What is left at region borders (G1.5.5.3, 2026-12-23)
Counted with `RiverBorderScan` over the east and south borders of 21 regions (7 each on seeds 42, 777, 8675309; the same before and after batch 47):
- **Rivers:** 213 crossings, 3 broken (was 24 of 209 after G1.5.5.24): 42 (2400,8199), 42 (24040,8221), 777 (-9581,-7). All are streams of flow 1-14 that end 0-59 blocks from another river.
- **Lakes:** 41 at a border: 12 on both sides at one level, 27 whose shore is there in both maps, 2 cut off (42 (8192,7888) and (4112,8192)).
- **Drawn water** (`--steps 10`, 96-block windows): steps of 2+ per 1,000 water columns 4.1 at crossings, 3.6 well inside regions; steps of 3+ in 6 of 213 windows against 2 of 150.
- So ownership by square cells stays: the warp would move the cut, not remove it. `RiverBorderTest` keeps the counts.

**Solved by G1.5.5.36** (the wide grid in [[Regions and borders]]): in the window 42 (7900..8500, 7800..8300) steps of 2+ 544 -> 4, of 3+ 135 -> 0; the river crosses at 227 and 231. The two weaker cases went too: 42 (4087,8244)
steps of 2+ 22 -> 0, 8675309 (5576,8184) 16 -> 1. `RiverBorderScan` on 21 regions: broken crossings 4 of 207 -> 2 of 205, lakes cut off 3 of 39 -> 2 of 38, crossings with a step over 3 blocks 17 -> 8. How it was:

**The one bad place:** seed 42 (8198,8036). A river with half-width 40 (flow 985) comes from the west at 227 and stops in a hole; the water beyond stands at 257 (62 steps of 3+).
Both regions send it down the same valley, but region 1,0 sees a flow of 55 there, not 985: some 900 cells of the catchment lie outside its grid (768-block margin), so its erosion leaves a sill 30 blocks high
where region 0,0 cuts through. Weaker cases with the same look: 42 (4087,8244) 218 against 228, 8675309 (5576,8184) 228 against 220 (cause not traced).
Nothing in the river network can mend this, the ground itself differs. A fix has to give the erosion the water that comes in over the edge of its grid, agreed between regions
(from the plan's strips, as `ContinentalPlan` does between tiles), or a wider margin, which costs region time. `DrainPeek` prints where a cell's water goes in two regions.

**Tests on one window (G1.5.5.17):** `RiverIncisionTest` and `BanksTest` sum over up to 16 windows a region, which `IncisionScan.some` finds on the map (steep coast, high ground, lowland, lakes). The gorge to
sea level at 8675309 (3300..3480, 2540..2680) is gone: no river there. Over 130 steep-coast windows 0.35% of river columns lie more than 20 below the ground, none over 20% in one window; in the mountains 0.2%.
Limits: 50% in any one window, 5% (coast) and 3% (mountains) over all.

## Drawing rules taken out (G1.5.5.4, 2026-12-28)
Nine rules in `ColumnSampler` patched levels that did not fit. Since the plan solves levels where rivers meet (`RiverLevels`) and rim and bank share one
slope (`lakeBank`), they had nothing left to do:
1. `toLowerRivers`, `STEEP_BANK`: a plan river's bank brought down to lower rivers in its way.
2. `planBank` and its list of banks: that, for every river piece apart. The bank is now simply the highest one (`planFill`).
3. `underFill`, `planOver`: a channel under a higher plan river's bank was bank.
4. `PLAN_OWN_DROP`: a plan river's bank counted 3 lower in its own channel.
5. `OPEN_CHANNEL`: the middle half of a channel was free of rule 3.
6. `OPEN_BANK`: how steeply the bank rose from that open half.
7. `FOREIGN_DROP`: a region river far below a plan river had no say in its water level.
8. `LAKE_RIM_DROP` (`dryRim`, `lowRiver`): a dry lake rim gave way to a river 8 or more below.
9. Water beside a plan river read as that river's level (`lastRiverTop` raised to `planTop`).

Compared with `main` (gen 49) column by column, small relief off, on the 50 standard scan areas and 13 old problem spots of these rules: 85 of 13.6 million columns
differ, 57 when overlapping areas count once. All looked at: scraps of dry bank in a river's channel that are water now, joined to the river
(seed 42 (53598,42845) and (1072,11312), seed 8675309 (58517,50832) and (58926,51003)); three water columns one block lower; and one column that closes a leak beside a swamp pond (below).
On very steep plan rivers (0.7 blocks down per block and more) there is more of it: the old rules left single pillars of bank in the water, which are gone, and water beside
some of them is one block lower (192x192 blocks each at seed 8675309 (39103,58989) and seed 1337 (18420,44800): 31 and 14 columns land -> water, none the other way, 34 and 13 one lower).
`BoatScan` (tile 0,0, 4 longest rivers), share a boat that climbs one block gets, `main` -> now: seed 42 99.8 -> 99.8%, 8675309 99.9 -> 99.6%, 1337 97.0 -> 99.4%. No falls, narrow or dry places.
Seed 1337's steep place (18420,44800) is gone; seed 8675309 has a new one at (39103,58989), 250 blocks below the river's head: three steps right behind each other. The water on the river's line there
is the same as on `main`. Traced with batch 50: the levels are the same column by column. `main` has a dry pillar of bank at (39103,58989) that kept the scan off that row; it is water now, and that row climbs
699-700-701-702 in consecutive blocks, as it did behind the pillar. Two rows north (z 58986 and 58987) a boat has 701 twice, so it can pass there: the scan's choice of line, no new obstacle.
If a bank covers a channel again, look at the levels first, not at the drawing.

The leak: `Floodplains` now holds the water of a pond at low ground beside it however little of a swamp that is (seed 42 (16143,12841) stood 4 under the water beside it).

## Small relief at lake shores (G1.9.17, 2026-12-28)
Bumps put shore columns above or below a lake's water, or on the other side of what `fillStrip` fills, and the shore jumped with them. Small relief now leaves
ground alone that is within `SHORE_LEVEL` (2) blocks of a lake's level, out to `SHORE_OUT` (`STRIP_RUN` + 1) blocks from its drawn area, and eases back with height and distance
(`lakeFade`). Columns small relief turns from land to water or back, over the same areas: 2,715 -> 0 (the lake at seed 8675309 (3377,5400): 669 -> 0).
Test: `LakeShoreTest.bumpsLeaveLakeEdgesAlone`. Shores move a little against older chunks, so it needs the batch's generator bump.

## History
- 2026-12-29 terrain batch 52, all features together (`testAll` 800 tests, none failed). Standard areas main -> batch: steps of 2+ 547 -> 547, of 3+ 0, above bank 0, walls 1092 -> 1092. 207 areas of 200 x 200 (some overlap)
  round the steepest streams at sea mouths, lakes and region borders (18 regions a seed, 42, 777, 8675309): steps of 3+ 192 -> 109, of 2+ 9154 -> 8949, walls 452 -> 411, above bank 0. Two got worse, both by the
  deeper cut (G1.9.40) alone: 777 (-23123,-21214) walls 28 -> 59 (steps of 3+ 59 -> 50), 777 (-245,-3589) one step of 3. At the first the hillside falls about 2.4 a block for over 100 blocks: the cut soon
  reaches all 24 (`DEEP_CUT`) and stays there, so the stream runs as steeply as before, only in a deeper trench. The cut helps where the steep piece is short. `DEEP_CUT` 16 or 12 there: walls 47 / 39, steps of 3+ 53 / 57.
- 2026-12-29 a river leaving a lake cuts into the lake's edge (G1.9.41, claude/river-drops; `RiverNetwork.lastInLake`, `LAKE_LETS_GO`). A river crossing a
  lake's dry ground was held at the lake's level for the whole cell, but its path can run on over a hillside: at seed 42 (23569,11263) it stood 12 blocks above
  the ground and then dropped 24 over 7. Now the lake holds it only up to the last point over the lake's own water; after that it is an ordinary stream, sunk into the
  ground (and may have a fall by the rules of `Falls`). Steps of 3+ (140 x 140): 42 (23569,11263) 12 -> 0, 8675309 (37957,61445) 9 -> 0, (42156,57643) 2 -> 0; steps of 2+ 134 -> 79,
  walls 42 -> 24, water 8,697 -> 7,670 columns, because the wide level water over the dry rim is gone. Standard areas the same (547 / 0 / 1092, above bank 0). `SteepStreamTest`.
  Left: 8675309 (46771,56372), 3 steps of 3-5 and 6 walls (was 4): another cause, a steep stream runs down along a lake's corner before it flows in.
- 2026-12-29 stream stubs at region borders (G1.9.41, `RiverNetwork.OWN_BORDERS`). Near a corner a region believed a neighbour about a river between itself and a third region, which
  lies diagonal to that neighbour and never asks it: the river was drawn to the border and nobody took it on. Now only the region behind that border counts. `SteepDropDiag stubs`
  over 72 regions of seeds 42, 777 and 8675309, about 127,000 stream cells: 186 stubs of one cell, 18 -> 8 of them 3+ blocks off or ending in the ground. `RiverBorderTest.noStubsNearACorner`. `RiverBorderScan` over 14 regions of 42 and 777: broken crossings 7 -> 5, whole ones 198 -> 191 (streams both sides had only by hearsay are gone on both).
  Left: 4 end in the ground because the two maps send the border cell to different cells behind the border (42 (16399,75), (131063,10753), (106467,57305), 777 (-8184,-2397)), 4 join a
  stream at another level, which the drawing evens out. Mending the first kind means drawing that cell the neighbour's way; not done, it is rare and could double streams.
  Whether batch 50's stub at 42 (16392,4510) was of the mended kind can't be told any more: it is not near a corner, so probably of the first kind left.
- 2026-12-29 very steep streams fall evenly (G1.9.40, claude/stream-steps). What `MAX_CUT` couldn't even out came in one piece, 15 blocks over 6.
  Seed 8675309 (3179,7345): steps of 3+ 5 -> 0, the wall gone. Stream pieces falling over 1.7 per block on seeds 42 and 8675309: 62 in 26 regions -> 7 in 31.
  The 16 steepest places (140 x 140 each): steps of 3+ 118 -> 32, of 2+ 2511 -> 2516, walls 147 -> 119; three of them got one or two steps of 3 they
  didn't have. Standard areas the same to the block (547 / 0 / 1092): none is that steep. A `STEEPEST` of 1.2-1.4 was no better.
  Left: 26 of the 32 are at four spots no setting changes: 42 (23569,11263), 8675309 (37957,61445), (42156,57643), (46818,56424). At the first a river is
  held level (561.5) up to a hillside edge and drops 24 blocks over 7; the others were not traced. Not seen in game.
- 2026-12-29 the 11 dry walls at seed 42 (16392,4510) (G1.5.5.37) are gone since batch 51; no code change. In batch 50 three streams met there within
  30 blocks on a region border, one a stub of a single cell lying flat 20 blocks below the others, and their banks met in walls. The western stream runs
  elsewhere now. The cause is not mended, so it can turn up at another border. `SteepStreamTest` watches the spot.
- 2026-12-29 `LakeBankTest.noDryWallBesideLake` (G5.4.31) has a strong lake again, seed 8675309 (46832..47184, 55152..55376), and counts the faces without
  the rule as well (`ColumnSampler.rimBank`), so it fails when its lake no longer shows anything. `LakeWallSearch` finds such lakes: of 685 places
  in 23 regions the rule acts at 6, and only 5, all along this one lake, have 5 or more faces without it.
- 2026-12-29 Terrain batch 51: a ledge at a fall counts only when rock standing on the ground holds it (`ColumnSampler.ledgeHeld`); on a steep hillside a pillar of three blocks hung in the air (seed 42 (943,8093)). Rock lips right beside a stream stay a block lower (`Overhangs.grow`). Known: a stream 3 wide falls 3 a block over 5 columns at seed 8675309 (3179,7345), where the ground drops faster than `Rivers.MAX_CUT` can even out.
- 2026-12-28 plan rivers keep their planned bends and run on through pockets under sea level and the last sand before the sea; `DamScan` leaves out strips beside floodplain ponds (G1.5.5.2.5, feat branch for terrain batch 51). Not seen in game
- 2026-12-28 nine drawing rules taken out of `ColumnSampler`, lake cells read once per column, small relief keeps off lake shores (G1.5.5.4, G1.9.17, feat/lake-drawing; river scan with small relief: steps of 2+ 241 -> 241, of 3+ 0, water above banks 0, walls 5,650 -> 5,644). Not seen in game
- 2026-12-23 rivers and lakes counted at region borders, river tests over several windows; no terrain change (G1.5.5.3, G1.5.5.17, feat/river-region-edges)
- 2026-12-23 `riverscan-areas.txt`: 9 new lowland areas (`AreaPick`), 7 lake dam areas in a new group `dam` (G1.9.12, G1.5.5.2.4, feat/scan-areas). Totals of older scans don't compare with new ones; scan both sides again
- 2026-12-23 rivers run down to the sea at fjord heads and steep coasts, level water round hairpin bends (G1.9.15.2.14-16, feat/river-leftovers; needs the batch's generator bump). Not seen in game
- 2026-12-22 neighbouring regions agree how much water a main river has (G1.5.5.33, feat/region-borders; needs the batch's generator bump)
- 2026-12-22 levees, backswamps and oxbow lakes beside big slow rivers, channels unchanged (G1.7.1, [[Floodplains]])
- 2026-12-22 wide water opens gradually below a torrent (G1.9.15.2.13, feat/rapids-deltas; needs the batch's generator bump). Not seen in game
- 2026-12-22 giant falls on main rivers with a way round (G1.9.15.2.5, feat/giant-falls; needs the batch's generator bump). 14 falls on the 4 plan tiles round the origin of seeds 42, 777 and 8675309 (list in [[Landmarks]]), 48-69 high and 41-122 wide: a walk of 181-400 blocks round every one, no water over a bank. `BoatScan` as before (99.8/99.9/99.4%), but none of its four longest rivers per seed runs over a giant fall. Steep side streams near two falls still have 2-block water steps. Not seen in game yet.
- 2026-12-22 main rivers never cross, their levels fit where they lie side by side, and the channel stays open: no more dams (G1.9.15.2.12, feat/river-levels; needs the batch's generator bump). Not seen in game
- 2026-12-22 worn rock round the vertical falls instead of a flat wall (G1.9.15.2.8, feat/fall-surroundings; needs the batch's generator bump). Best to visit, seed 42: (12234,166) and
  (616,9622). Not looked at in game yet
- 2026-12-22 Rapids of 3 blocks on main rivers switched on (G1.9.15.2.2, feat/rapids)
- 2026-12-22 terrain batch 42 check: a bank takes its steepness from the river with the nearest edge (a flat main river 150 blocks off made a step of 5 beside a steep stream, seed 8675309 (3003,7504));
  the strip fill leaves ground 3 or more above the water alone (loose puddles in a bank, seed 42 (53619,42829)); open channel switched off
- 2026-12-22 Main rivers go on through pockets under sea level; an open channel under higher banks, off (G1.9.15.2.7, feat/river-breaks)
- 2026-12-22 `BoatScan` follows main rivers up from the sea (G1.9.15.2.4, feat/boat-rivers); a switch for rapids, off. No change to worlds
- 2026-12-22 boats climb 1-block water steps (G1.9.15.2.3, feat/boat-climb). In game, built channels: oak, chest boat, raft, with a villager and with a paddling player; upper water 1 and 3 deep;
  four steps 2 and 3 blocks apart. Three steps right behind each other (1 block apart) stop it, like a fall. Not tried on a generated river yet. `BoatClimbTest`
- 2026-12-21 vertical waterfalls on side streams (G1.9.15.2.1, feat/side-falls, on feat/river-fall; needs the batch's generator bump). Seed 42 regions
  (0,0)..(1,1): 41 falls, 34 of them in the mountains of (0,0), 5-23 high. Spots: (12234,166) y 418 -> 395, (6342,5581) 655 -> 641,
  (2145,7587) 558 -> 544, (616,9622) 317 -> 301. Flat water above needs gentle ground: without that rule there were 228, with sloping water above the lip
  and steeper cascades. Not looked at in game yet. `FallsTest`
- 2026-12-20 plan rivers leaving their plan tile flow on downhill instead of standing level back to the edge (G1.5.5.29, feat/river-fall)
- 2026-12-20 the bank of a plan river above a lake slopes down into the lake (G1.5.5.28, feat/lake-wall)
- 2026-12-19 undercut turf over the outer bank of some river bends (G1.9.8, [[Chunk filling]]); beds, levels and bank ground unchanged. `RiverScan` without relief leaves overhangs out: their edges are intended walls
- 2026-12-19 batch 7 check: lake beds fall gently round islets (wall of 16 under water -> 4)
- 2026-12-19 wide lakes get deep beds (G1.9.32, feat/lake-depth; needs the batch's generator bump for the fjords only)
- 2026-12-17 rivers go on across region borders (G1.5.5.24, feat/river-borders)
- 2026-12-17 rivers run through small lakes, no plan river where no water runs, river mouths without a ridge (G1.5.5.23, feat/river-ends; generator version bumped once for the terrain batch)
- 2026-12-12 one drawing path: plan rivers drawn as trunk edges of the region networks, one width rule, `insidePlan`/`planCap` removed, generator version 24 (G1.5.5.2.3, feat/one-draw)
- 2026-12-12 valley floors as wide as the plan channel, built-up banks beside plan rivers: walls back below main (G1.5.5.2.2 fixer)
- 2026-12-11 the plan alone sets the plan rivers' levels and widths, `PlanLevels` removed, generator version 15 (G1.5.5.2.2, feat/plan-levels)
- 2026-12-10 plan rivers are part of the region drainage, streams join them (G1.5.5.2.1, feat/one-network)
- 2026-12-10 river cells join in smooth bends: 37% -> 8% of node bends over 40 degrees (G1.5.5.9)
- 2026-12-12 round lake shores, rivers run on into lakes (G1.5.5.18, G1.5.5.12)
- 2026-12-09 villages and other jigsaw structures kept off river and lake water (G1.5.5.15)
- 2026-12-09 `sample` skips neighbour checks for columns clearly above the water, shares neighbour samples (G1.5.5.14)
- 2026-12-15 rivers join lakes at the lake's level, outlets fall gradually (G1.5.5.21)
- 2026-12-15 thin dams across and beside rivers: edge raggedness limited in blocks, a river's own upstream bank no longer
  crosses it (G1.5.5.21)
- 2026-12-09 strips between same-level rivers and strips one block above the water filled (G1.5.5.13)
- 2026-12-08 banks meet the water, lake shores shelve gently, thin flush strips between waters filled (G1.5.5.10)
- 2026-12-08 river paths follow the valley floor, width limited by the floor, no gorges from plan rivers over the sea (G1.5.5.6)
- 2026-12-07 lake rims hold, rivers arrive at lake level (87d3b87)
- 2026-12-07 one solved level per river network, valleys reach the sea (3ccb55a)
- 2026-12-09 cross caps between separate rivers removed, no gorges on steep coasts (G1.5.5.8, feat/shared-banks)
- 2026-12-09 receivers follow the true slope direction (D8-LTD), fewer straight reaches (G1.5.5.7, feat/d8-ltd)
- 2026-12-12 check: trunk edges follow the plan path, full width from the first cell (water -1.8% vs main instead of -3.5%)

- 2026-12-18: lake rims hold against a low river's valley (rim floor applied again after the valley side, G1.5.5.25); a river leaving a plan river's end starts at the plan level (G1.5.5.26).
- 2026-12-18: a river one block below a lake, in or at the lake's drawn area, takes the lake's water top, so no step at the lake edge (G1.9.19; rock benches made outlets steeper).
- 2026-12-17 (G1.5.5.22, feat/dams-2): `fillStrip` also runs on flat shore at sea level and fills strips between sea ponds as sea (no river flag). damscan 125 -> 107 dams (sea ponds 72 -> 57), but dry bits 142 -> 204; widening the sea strip to 9 made it worse (ragged per-column decisions).

- 2026-12-18 batch 3 check: the SpotFinder-based tests StripTest (2), DamTest.riversMeetTheirLakeLevel, LakeShoreTest.riverReachesLake, OneNetworkTest.planRiverArrivesAtTheLakesLevel, RiverEndsTest.noWideShallowPlanRiverWithoutWater fail with the same numbers on main (gen 32) at the same spots: old defects the new spots expose, not batch regressions. RiverScan standard areas (3 seeds) are unchanged between main and batch. SpotFinderTest areas must contain rivers (seed 8675309 3600..4111 x 7900..8411 does).
- G1.9.18 (2026-12-18, feat/b4-water): a lake's drawn area reaching over a region river 2+ blocks lower beside it stood 3-5 above the river. Within (lake - river level + 1) blocks of the channel edge the lake now stops and the ground is a bank rising 1 per block from the river's water (`ColumnSampler` `bandFloor`). riverscan --norelief standard areas: steps>=3 142 -> 34, walls5 672 -> 362 (all in `low_1158_7558`), above2 0. `LakeBesideRiverTest`.
- 2026-12-18 (G1.5.5.27, feat/g15527, WIP): strips StripTest still counted were judged on raw `sampleCore` columns, but the water beside them was often itself a filled strip, so `waterAlong` found no water within `STRIP`. Now it looks on to `STRIP_REACH` 11 over ground at most 1 above the strip column (lake/river water only; sea ponds got worse with it), and a lower dry neighbour no longer blocks a fill if it gets raised to the water itself (`raisedTo`). StripTest spots (2992,6144) 23 -> 10, (6848,8000) 10 -> 0. Left: (4880,7776) 22 (limit 9): a lake inside a wide river, 1-3 flush shore columns on its east rim between the lake and the river's bend; raw columns show no water within 11 on the far side. Diagnostic: `StripDiag` (seed x z, -Dmap=1 via JAVA_TOOL_OPTIONS for a text map).
- 2026-12-18 (terrain batch 4 check): `fillStrip` decides for a whole run of flush ground (`stripTop`, `STRIP_RUN` 11 blocks wide, replaces `STRIP_REACH`/`waterAlong`). Testing each side on its own (11 each way) filled only the middle of runs 12-21 wide and left both ends as 1-5 block strips. A low dry neighbour also no longer blocks a fill when it lies in a strip at the same level itself (hollow at a river/lake meeting). Gotcha: such a hollow (at most `HOLLOW` 2 deep) must then be filled or raised flush itself, or the filled strip stands over it (LakeBesideRiverTest, 22 columns). StripTest (4272,8016) 82 -> 4, (4880,7712) 12 -> 0. Wider limits leave more (15: 8, 21: 12). That spot had no river before the fjord fix moved the layout: the gap in the filler was older.
- 2026-12-18 (G1.5.5.27, feat/g15527): river mouths at lakes. A river less than a block above a lake (one block higher water top), in the lake's drawn area, takes the lake's level, so no step or dry flush rim at the mouth (DamTest (4928,7680) 16 mouth steps -> 0, LakeShoreTest's dry river->lake strips). Lowering by a whole block made a 2-block step where the lake area starts in a wide river, hence the "< 1 above" limit. Lake shore columns that round dry (flush) within `STRIP` of a river at the lake's own top are cut one block under water: the flat band between a lake and a wide river at the same level was too wide for the strip fill (StripTest (4880,7776) 22 -> 0). Test fixes, not looser limits: OneNetworkTest counts walls beside water only (the 62 near (1348,2932) were dry mountainside 80-100 blocks off); RiverEndsTest's shelf counts river/lake water only (794 of 1202 at (2800,6400) were sea-level flats). Diagnostic `MouthDiag` (seed x z: mouth steps + RiverScan; seed x z dx dz: columns along a line; seed x z shelf: shallow map).
- 2026-12-18 (G1.5.5.27, feat/river-leftovers, on batch 4): the last old defects of the SpotFinder tests.
  (1) A lake across a region border had two levels, each region's own (416 / 409 at seed 8675309 (4002,8197)): a wall of water
  along the border. `LakeLevels` gives all parts the lowest level found (parts up to 24 apart; finished maps only, so build order
  doesn't matter); `RegionMaps.lakeSurface` stays the region's own answer: **read `ColumnSampler.lakes(r)` for the level that is drawn**.
  Water steps >=3 there 153 -> 0 (`LakeBorderTest`).
  (2) The bank from a plan river or lake rim down to a much lower river beside it fell 1 per block and was cut off by the lower
  channel as an 8-14 block face (seed 42 (-285,4403)). `toLowerRivers` slopes it evenly from one water to the other, at most 2 per
  block (`STEEP_BANK`), into the lower channel if there is no gap. Inside a plan river's channel a region river more than 4 below
  (`FOREIGN_DROP`) has no say in the water level (it made pits along the bank). Walls by water near (-300,4468) 75 -> 0.
  (3) `RiverEndsTest` counted every 1-2 deep column, which a wide river's normal sloping edges fail (725 at (4240,7632), in bands 2-5
  wide). It now counts wide shelves only (nothing dry or deeper within 4 blocks): 0-19 at its spots, 4402 on a real one.
  `noStrayBitsInSteepRiver` (4336,6064) was already down to 1 bit with batch 4.
  riverscan --norelief vs batch 4 (772e372): steps>=2 1833 -> 1834, steps>=3 62 -> 62, above2 0, walls5 379 -> 387 (all 8 in seed 42
  `sel_53126_42374`). The shelf at seed 42 (2192,10416) is a lake, see G1.9.27 below.
- 2026-12-19 (feat/river-steps, on feat/river-leftovers):
  (1) G1.9.25, `low_6790_8838`: a river stood 4-5 blocks over the sea at (7061,9100). Cause: the coast waves of G1.7.3 (`Coast.waves`;
  switched off: steps>=3 0) turned the river's last cell into sea, and the last level was read from the cliff top there. A
  region river whose next cell is sea now ends at level 0 (`RiverNetwork.build`), and falls to it over its last pieces.
  (2) G1.9.28, `sel_53126_42374`: walls beside water, and loose water columns 3-5 deep in the bank between two bends of one steep
  plan river ((53585,42832), (53589,42836)). `toLowerRivers` lowered only the river piece with the highest bank; where the next
  piece took over (same height, other distance) the bank jumped. `planBank` lowers each piece and takes the highest.
  `STEEP_BANK` 2 -> 1.5. Tests: `RiverStepsTest` (before: 5 of 51 mouths
  above the sea, 28 loose columns). riverscan --norelief vs feat/river-leftovers: steps>=2 1834 -> 1815, steps>=3 62 -> 44, above2 0,
  walls5 387 -> 376, water -0.02%, no area worse.
  (3) G1.9.27, seed 42 (2192,10416), not changed: no river shelf but a real lake, about 700 x 450 blocks, level 97.9, 1-5 deep and 1
  deep over about 250 x 150 in the middle. The ground there lay only 1-3 blocks under that level before erosion, and
  `Erosion.pass` fills hollows with sediment (40% of the depth per pass). Plan rivers through it are `Trunk.dry`, so no channel is cut.
  Deeper beds for wide lakes would change how lakes look: the user's choice.
  Left (fixed below, G1.9.31): seed 42 (-276,4437), a dry face of 8-11 blocks about 4-8 blocks from a lake: inside the lake's drawn area the bank to the lower
  river (`bandFloor`) starts low, outside it the rim (`lakeRimFloor`) still stands at the lake's level. Capping the rim by the same
  formula only moved the face further out (walls5 26 -> 62 in -400,4340..-160,4600): rim and band need one shared slope.
- 2026-12-19 (feat/lake-banks, on feat/river-steps + batch 5); test `LakeBankTest`, count and map a spot with `LakeBankDiag`:
  (1) G1.9.31: lake rim and bank are one slope. `ColumnSampler.lakeBank` gives the bank between a lake and every river 2+ blocks
  lower near it (1 per block from the river's water, steeper if the river is more than `BANK_REACH` lower; the lowest counts).
  Inside the drawn area the lake stops there (`bandFloor`), outside it `rimFloor` is capped by the same function, so nothing
  jumps at the area's edge. It asks each river piece, not the blended level and the nearest river as before: those jump
  where another river takes over. `toLowerRivers` is for plan river banks only now. Seed 42 (-400,4340)..(-160,4600): dry faces 19 -> 0;
  the lake's shore there lies a few blocks further back.
  (2) G1.5.5.19: what was left were not rivers on a wrong path. `channelLevel` read one low point of ground (up to 5 below the lake) just
  before a lake, and as levels never rise downstream the river crossed the whole lake that low, as pools beside its edge (river 215,
  lake 220, seed 8675309 (1391,7582)). `RiverNetwork.BACKWATER` 2 -> 8: the lake backs up into such a river. No G1.5.5.1 work needed for this.
  An outlet of such a lake wavered round two blocks below it right at the edge (17 two-block steps near (4294,7630)): within `OUTLET_REACH` of
  the lake a level up to `OUTLET_WAVER` too low is drawn one block below the lake. `RiverEndsTest`'s shelf count now takes river columns
  only: at (4288,7648) a shallow lake (136 columns) shows where the river used to cut through it (shallow lakes: G1.9.32).
  12 windows of 1000x1000 (seeds 42, 8675309, 1337), before -> after both: river columns within 8 blocks of lake water 2+ higher
  3948 -> 0, river water touching such lake water 157 -> 0, dry faces 2 -> 0.
  riverscan --norelief, all areas, before -> after: steps>=2 1815 -> 1790, steps>=3 44 -> 44, above2 0, walls5 223 -> 200,
  water +0.26%; only `low_1158_7558` (seed 8675309) changed. Against feat/river-steps itself walls5 376 -> 200 (the rest is batch 5).
- 2026-12-19 batch 6 check (lake banks + canyons together). A steep stream still a block or more above its lake kept that block along
  the whole edge of its channel inside the lake's area (8 steps at seed 8675309 (3390,7276), new lake there with the canyon walls):
  `ColumnSampler.MOUTH_FALL` brings it down 0.3 per block inside the area, by one block at most (8 -> 0; at 0.6 two-block steps rise).
  `DamTest.riversMeetTheirLakeLevel` counted two-block steps in its whole 200x200 window, so any steep stream near a lake failed it
  (31, all 45 blocks upstream; main has spots with 54 and 185): it now counts those within 16 blocks of the lake (`DamScan.MOUTH`).
  The narrowed `RiverEndsTest` shelf count does catch the original defect: 2150, 246 and 4351 on the code before 6f7cf19 (limit 100).
  riverscan --norelief, standard areas, main -> batch: steps>=2 1833 -> 1843, steps>=3 62 -> 14, above2 0 -> 0, walls5 226 -> 207.
  Correction to "0 river columns within 8 blocks of lake water 2+ higher": 9 at the outlet (4301,7620), which steps down one
  block at a time; none of it touches the lake.
- 2026-12-19 (G1.9.15.1, G1.9.15.7, feat/fjords): streams on steep sides. They were up to 50 wide while falling 1 block per block, so they lay
  beside their own next bend (steps of 3-4) and over lower ground (one-block rims 5-6 high). Four changes:
  (1) streams follow the plan rivers' width rule, at most `ContinentalPlan.WIDTH_DROP` 1.5 blocks of their own drop to each side;
  (2) away from a steep reach they widen by at most `RiverNetwork.WIDENING` 0.5 per block (`widenSlowly`): a flat 8-block piece between
  two steep ones was a round pool 50 wide on the hillside; (3) `ColumnSampler.STREAM_FILL`: where the ground beside a stream is below its
  water, the bank is built up and falls 1 per block (as beside plan rivers, but only from the water right beside it: from the reach further up
  it would wall in a steep stream); (4) the "2.5 blocks upstream" bank allowance fades out away from the channel: it jumped where the nearest
  piece changed, a 5-7 block face far up the side (seed 42 (26079,14648)).
  riverscan --norelief, standard areas, main -> now: steps of 2+ 1843 -> 986, of 3+ 14 -> 1, above bank 0 -> 0, walls 207 -> 217, water 1304068 -> 1255296. Only
  seed 8675309 (1414,21126) has more walls (0 -> 32), the dry sides of the new fjord there.
  Less water on purpose: steep streams are 3-10 wide now.
  Left and real: area 8675309 (2950,7046) has 279 two-block steps (69 before the canyons, 461 with them). All are where the ground itself falls
  0.8-1.6 per block: side streams of a deepened gorge are steep. `RiverScan --list` prints that fall (`hill`) for every step and wall:
  a step of 2 at hill 0.5 is a level mistake, at 1.5 a cascade. Test: `SteepStreamTest`.
- 2026-12-20 (G1.5.5.28, feat/lake-wall, user screenshot): dry wall of up to 20 blocks between a plan river and a lake 20 blocks lower,
  seed -2581685313789953974 (11526,-205). The river's built-up bank (`planBank`) was only drawn on columns that are no lake, and every
  column in the lake's drawn area with ground under its level counts as lake, dry ones too: the bank stopped at the area's edge.
  `highBank` in `ColumnSampler` now carries the same bank on into the lake, over its bed too, where the river is 2+ above it.
  Dry faces 116 -> 0 (`LakeBankTest`); riverscan --norelief, all standard areas: no change. Only new chunks change.
  Not fixed: why the river is so high. The plan holds it at 79.2 (y 141) from (11952,-1072) to (11376,-176) while the ground
  beside it falls to the lake at 58.4, then its plan part ends and a stream 2.5 wide (half) falls 16 blocks in one cell at (11376,-144).
- 2026-12-20 (G1.5.5.29, feat/river-fall; needs the batch's generator bump): why the river of G1.5.5.28 stood 20 blocks up. Its plan
  segment ended at the plan tile's edge (z 0; next -1, not at sea), and `ContinentalPlan.waterLevels` held such an end at the edge cell's
  own height (80), so the whole river back to (11904,-1152) was a pool at 79.2 while the land past the edge lay at 34. The plan's flow starts
  again in the next tile, so nothing there carries the river on. `ContinentalPlan.landBeyond` now follows the land downhill from the edge
  cell for up to 8 plan cells and ends the river there: it falls 79 -> 33 along those segments. Gotchas: a Priority-Flood of the
  uneroded ground round the edge gave 80 again (the sill the regions' erosion cuts later); and the plan river then ran 3 below a lake
  the region made in its valley (lake 120, river 117): `RiverNetwork` now holds a plan river up to a lake it passes through when it is up to
  `BACKWATER` below it (only other rivers were before). Same window (11300,-1100)..(11980,100): river columns with lake water 2+ higher within
  8 blocks 308 -> 1047, all at the lake's outlet (11420..11560,-40..10), a region river 4-5 below the lake leaving between banks that slope
  down to it (G1.9.31), not walls. riverscan --norelief, all standard areas vs main: steps>=2 993 -> 987, walls5 235 -> 219, water -0.3%,
  no area worse. The lake of `LakeBankTest.noDryWallBesideLake` (seed 42 (-400,4340), also on a tile edge) is gone with it: the test uses
  the outlet above now.
- 2026-12-21 (batch check of G1.5.5.29), the outlet left over above. It was the region river beyond a region border (z 0), three causes:
  (1) the two regions had the lake at 58.9 and 56.6, and `LakeLevels` only joined lakes whose own cells touch over the border; the lower
  region has this lake only in its margin. Lakes that both maps have at one cell within `SEEN` (4) cells of the border are one lake now.
  (2) `RiverNetwork.backwater` and `outlets` skipped plan rivers: held up only inside the lake, the plan river's lower level just before it
  still ran on through the lake and out of it (levels never rise). Both act on plan rivers too, and streams end at the held-up level.
  (3) the upper region drains the lake another way, so the outlet's first cells had no river: `ColumnSampler.addOutletBeyond` draws them
  from the other region's network. River columns beside lake water 2+ higher 1047 -> 118 (main 308), dry faces 0, steps at the water 0.
  riverscan --norelief, standard areas, main (gen 38) -> now: water 1252629 -> 1251691, steps>=2 987 -> 987, >=3 1 -> 1, above2 0, walls5 221 -> 219.
  Other plan rivers leaving their tile (6 windows of about 1200x1200, seeds 8675309, 12345, 777, 1337, the user's): the ground beside the river
  comes down with it (no gorge: the ground 100 blocks to each side is mostly 0-30 above the water), and main's drops of 80-150 blocks
  just past the edge are gone. Sum main -> now: steps>=2 695 -> 952, >=3 177 -> 329, walls5 1348 -> 917, dry faces at lakes 85 -> 0.
  All the extra steps of 3+ are in one: seed 12345 (-23050,-20), a region border where the two regions erode the ground 100 blocks apart
  and send the same river opposite ways (main: 126 steps of 3+ and 420 walls in that window, now 327 and 219). Not fixed.
  `LakeBankTest.noDryWallBesideLake` moved to seed 42 (-10774,522): a river 8 below its lake, 12 dry faces without the G1.9.31 rim rule, 0 with it.
  `LakeDepthTest.wideLakeIsDeepAndItsShoreStays` moved from seed 42 (1950,10150) to (-12742,-3238): the old lake, 2,000 blocks from the tile edge x 0, drained too.
- 2026-12-22 (G1.5.5.30, .31, .32, feat/river-tile-edge; needs the batch's generator bump): each plan tile drained out over all its own edges, so at
  seed 12345 (-23050,-20) the north tile sent a river south to the border at level 150 and the south tile sent its rivers north to the same border
  at 48-62. The regions on both sides only followed that. `ContinentalPlan.landBeyond` stays for a river that leaves where the strip has none.
  RiverScan --norelief, main -> now (steps>=2, steps>=3, walls5): 12345 (-23050,-20) 625/327/198 -> 0/0/0; 42 (-10774,522) 60/13/2 -> 1/0/2;
  42 (-10500,-100) 60/16/3 -> 0/0/0; 1337 (29800,-65400) 0/0/60 -> 0/0/3; 42 (2150,10300) 0 -> 0; 12345 (-20600,0) 2/0/17 -> 51/0/1 (a steep big river
  that now crosses there, steps of 2). The lakes of G1.5.5.31: rivers run through where they stood, with ordinary small lakes beside them.
  G1.5.5.32 had the same cause: the river 8 below its lake was one that ended at the border (z 0).
  Standard areas std, usr, sel (20): steps>=2 196 -> 196, >=3 0, walls5 137 -> 136.
  With batch 42's 3-block rapids: all seven windows still 0 steps of 3+; the user's wall of G1.5.5.28 is a level river running on. `LakeBankTest`: its three
  lakes at tile edges are gone. The dry faces beside a lower river are tested at seed 8675309 (-656,-2928) (87 without the rim rule; until G1.5.5.36 at 42 (8320,7900)). No lake was found
  that still needs `addOutletBeyond` or `highBank` (7 border lakes, about 50 regions looked at with `LakeSpots`): those rules stay; `LakeRulesTest` covers them on small made worlds (G1.5.5.35).
  Not changed: seed 777 (62972,23256), where two plan rivers cross about 80 apart, both inside one tile (solved later, G1.9.15.2.12).
