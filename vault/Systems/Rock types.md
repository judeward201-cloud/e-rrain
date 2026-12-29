---
status: built, not merged
tasks: [G1.9.9, G1.7.3]
code: [gen.core.RockField, gen.core.Lattice, Erosion, Strata, chunk.Surface, chunk.ColumnSampler, underground.OreKind, underground.RockOres]
spec: ["Generation pipeline"]
updated: 2026-12-17
---
# Rock types

The user approved the design on 2026-12-17, with chalk as a sixth rock. `GenTool`, `RiverScan` and `DamScan` can switch
it off to compare (`--rocks 0`, `--norocks`).

## What it does
The ground is made of different rocks, some hard and some soft. Hard rock stands up as cliffs, ridges and headlands;
soft rock wears down to plains, benches and bays. The blocks you see in a cliff are the rock that made it a cliff.

## How it works
One function, `RockField`: which rock lies at (x, y, z), and how hard it is. Everything else reads it.

| Rock | Hardness | Where | Blocks | More of these ores |
|---|---|---|---|---|
| Basement | 1.35 | cores of ranges, old crust | stone, granite, diorite | gold, emerald, redstone |
| Sandstone | 1.6 | beds | stone, with bands of sandstone in dry places | lapis |
| Limestone | 1.1 | beds | stone, a little calcite | iron |
| Chalk (user, 2026-12-17) | 0.85 | beds | mostly calcite (white), gravel pockets for flint | none; flint from the gravel |
| Shale | 0.5 | beds | stone and tuff | coal |
| Volcanic | 1.5 | beside ranges, later at rifts | basalt, andesite, tuff | copper, diamond |

1. **Input:** four smooth values per place (`RockField.Setting`): range core, foothills, age of the crust, volcanism.
   Today core and foothills come from `RangeField`, the other two from slow noises. The plate map (G1.9.10) already
   plans the same four (`Plates.Sample`), so it replaces `RockField.setting` and nothing else.
2. **Beds** 60-95 blocks thick lie on the folded level of `Strata` (G1.9.2): nearly flat in the lowlands, tilted along
   ranges. A slow tilt over ~11 km brings different beds to the surface in different places. `Strata`'s thin layers stay
   as the fine pattern inside a bed.
3. **Wear**, before erosion (`RockField.worn`): a slope settles as steep as its rock can hold, so hard beds become
   cliffs and soft ones benches. Worked out from the beds themselves, so the cliff is exactly where the hard rock is.
   Volcanic ground and basement stand up to ~16 blocks higher, soft cover ~5 lower. Fades out toward the coast.
4. **Erosion:** rivers cut soft rock faster (hardness^-1.5), soft slopes smooth out faster, hard ones hold steeper. Plan river valleys get
   canyon walls where the rock over the water is hard (`RockField.stands`, [[Landmarks]]).
5. **In the chunk fill** (`ColumnSampler`): the bed shapes are added once more at block scale (`RockField.cliff`, 70%) on
   map slopes above 0.2-0.6, because map cells are 32 blocks wide. None beside rivers (full from 200 blocks away) or
   at a lake's shore and level. `Column.faceSlope` is the slope that results; `Surface` shows bare rock by it, while
   biomes keep using the map's slope.
6. **Blocks** (`Surface`): the rock picks the block set and `Strata`'s thin layers the pattern in it. Contacts of
   basement and volcanic rock are ragged and lean outward with depth. Only the top 48-80 blocks have them: below that the
   ground is plain stone, which keeps deep sections cheap.
   **Ores** (`OreKind`, `RockOres`): up to twice as much in the home rock, less elsewhere, averaging 1 over the world.
   Ores are known by the tags `c:ores/<name>`, so other mods' versions follow along. The big ore veins don't.
7. **Coast shape** itself stays with G1.7.3, which reads `RockField` (headlands on hard rock, bays on soft, white
   cliffs where chalk meets the sea).
8. **Chalk** wears faster than limestone, into rounded hills, but holds a steep face where a cliff cuts it. Steps 5 and 7
   have to make that face: the hardness alone does not.

## Talks to
- **Reads from** [[World generation pipeline]]: `RangeField`, `Strata`; later the plate map.
- **Feeds** the erosion loop, [[Chunk filling]], [[Underground]] (ores), later [[Oceans]] (coast types).

## State
- Highest peak, without -> with rock types (seed, region): 8675309 (0,0) 1197 -> 1246, (-1,-1) 809 -> 852; 42 (0,0)
  1063 -> 1092; 12345 (1,0) 888 -> 908; 7 (0,1) 1297 -> 1312. The user: peak height is a loose guide, a bit over or under
  is fine (2026-12-17). Land area is the same; the median land height moves by 14 blocks at most.
- Cliffs: steps of 5-8 blocks, nearly all in sandstone, and none within 12 blocks of river or lake water (9 windows).
- Riverscan (42 areas, --norelief), without -> with: water 1309006 -> 1363934, steps3 87 -> 23, above2 0 -> 0. walls5
  39 -> 1684: the new cliffs. Dams about the same; "lake mouth steps" 84 -> 161, not looked into.
- Height differences along some region borders grew on the maps (42: largest 18 -> 42, 7: 42 -> 58 blocks between the two
  maps, which are cross-faded). Four windows at block scale show no seam.
- Not looked at in game: the blocks, the gravel pockets and the ores. Ores are only tested as numbers (`OreKindTest`).
- Seeds 12345 and 7 were only checked on maps. `testAll` has not run.

## Gotchas
- `OreKind.SHARE` is measured: after changing beds, basement or volcanism, run `OreKindTest` and copy its shares.
- `OreRichness.MAX` 2 doubles the placement tries of every ore.
- The wear table needs `LIFT`: without it the land sinks by 19 blocks on average.
- Hardness in the erosion loop alone changes almost nothing (4 passes, K 0.04): the wear step makes the shapes.
- Without the slow tilt every lowland in the world lies in the same bed.
- Beds thinner than ~60 blocks turn to speckle on the 32-block map cells.

## History
- 2026-12-22 [[Volcanoes]] bring their own volcanic rock, over beds and basement (G4.1.1.1); the older patches beside ranges are unchanged.
- 2026-12-17 built: cliffs, blocks and ores
- 2026-12-17 chalk added at the user's request
- 2026-12-17 design and prototype (G1.9.9, feat/rock-types)
- 2026-12-18: region rock columns share the warped belt coordinates, axis noise and plate lookup over the cell grid (each was worked out up to five times a cell); same maps, terrain stage ~526 -> ~390 ms (G5.2.5).
