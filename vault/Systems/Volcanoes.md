---
status: built, not merged
tasks: [G4.1.1.1, G4.1.1.2]
code: [gen.core.Volcanoes, gen.core.Plates, gen.core.Terrain, gen.core.RockField, gen.core.Erosion]
spec: ["Volcanoes", "Generation pipeline"]
updated: 2026-12-22
---
# Volcanoes

## What it does
Volcanoes grow where the plates melt rock, before erosion, and wear with the rest of the land. Shapes only: no eruptions.

## How it works
1. **Melt** (`Plates.melt`). Where two plates collide, the one with the younger, softer crust dives; the melt rises under the
   other plate, in a line a fixed distance behind the border (Andes, Japan). Two old, hard crusts only fold (Himalaya): no
   volcanoes. Where plates part, melt rises along the rift and its shoulders (Iceland, East Africa). Sliding borders: none.
2. **Vents** (`Volcanoes`). A jittered grid of possible vents; the more melt under one, the likelier it opens. Each has a
   kind (steep stratovolcano, mostly on arcs; broad shield, mostly on rifts), size and age.
3. **Growth** (`Terrain.heightAt`). The volcano piles up from the average ground around its vent, over whatever land is
   there: hills lower than the pile are buried, higher ones stick out, and on a slope the foot runs further downhill.
4. **Rock** (`RockField`): volcanic rock covers beds and basement as far as the pile reaches.
5. **Wear** (`Erosion`): the same rivers, ice and slopes. An old volcano has been worn for longer, so its streams cut faster
   and its crater fills with sediment; on a young one rain sinks into fresh lava, so it stays smooth.

| | Radius | Height | Crater |
|---|---|---|---|
| Steep | 900-1700 | 230-580 | 220-380 wide, 45-115 deep |
| Shield | 2000-3200 | 120-320 | 320-900 wide, 25-50 deep |

- **Peaks stay as they were:** vents open only where the ground around them is 6 to 450 above the sea, so never on a high range.
- **Not round:** the distance from the vent is bent by noise (`WOBBLE`), as if lava ran further on some sides.
- **The foot:** past its radius the pile falls off as loose rubble (`RUBBLE`) until it meets the ground.
- **Age** sets how fast streams cut (`carving`: a quarter to 40 times as fast) and how much of the crater fills (`infill`).

### In the sea (G4.1.1.2)
- Same vents and growth, from the sea floor, only where all ground at 0.8 radii is under -45: coasts stay put.
- **Hotspots** (`Volcanoes.line`): fixed points under the plates. The plate drifting over one carries its volcanoes along, so each
  leaves a line of up to 7, older further along the drift; the line ends at the plate's border. Sea only.
- **Age:** the crust sinks as it cools (`SINK`). Of old ones (`PLANED`) that stood above the sea, waves cut the top flat first (`cut`).
- **Wear** (`Volcanoes.wear`, `RegionPipeline`): an island starts as high as it once stood and sinks from erosion pass to pass, so
  the sea drowns the mouths of its valleys: young islands are smooth, old ones ragged. Lava stands, ash (`strength`) wears into bays.
- They replace the noise seamounts of `Terrain.oceanFloor`.

## Talks to
- **Reads from** [[Tectonic plates]] (`Plates.melt`) and the ground in `Terrain.ground`.
- **Feeds** [[World generation pipeline]], [[Continental plan]] (rivers run round volcanoes), [[Rock types]]. Later:
  eruptions, ash and lahars ([[Geological hazards]]) can ask `Volcanoes.in` for vents, kinds and ages.

## State
Volcanoes in 100 x 100 km around 0,0:

| Seed | Volcanoes | Arcs / rifts | Land per one | Go and look (x, z) |
|---|---|---|---|---|
| 42 | 9 | 4 / 5 | 500 km2 | -1628, 18273 shield with a lake; 11236, -27070 fresh shield; -12786, 30561 steep |
| 777 | 15 | 7 / 8 | 310 km2 | -12707, 17942 young, steep, crater lake; -26427, -11240 and 35841, -6896 old, gullied |
| 8675309 | 12 | 1 / 11 | 390 km2 | -11619, 18252 steep; -21229, -11333 shield; 29336, -19777 steep |

All stand within 5.5 km of a plate border of the right type (`VolcanoesTest`).
- Ground before erosion is identical in neighbouring regions; after it, a shield over two region borders passes
  `VolcanoSeamTest` (99% of cells within 20 blocks, as elsewhere). The shield of seed 42 at -1628, 18273 lies over a plan tile border (x = 0).
- Region time (CPU, seed 777, volcanoes off -> on): 2297 -> 2250 ms with a volcano, 1563 -> 1656 without: within the noise.
- Rivers and lakes, 8 windows of about 700 blocks on five volcanoes of three seeds (craters, feet, a cut-off sea arm, the plan tile
  border): no water steps of 3+, no water above its bank, walls of 5+ beside water 5. In the four also scanned without volcanoes: steps of
  2+ 311 -> 25, walls of 5+ 61 -> 5. Dams in two windows: 2 -> 0.
  With the river code of batch 42 merged in, three of them again: no steps of 3+, no water above its bank, walls of 5+ 1.
- Together with the rest of terrain batch 43: no visible seam in the shield on the plan tile border (seed 42, -1628, 18273), and the belts climb the
  cones (seed 8675309, -11619, 18252). Four coastal volcanoes have 34 sea caves on and round them; each keeps its roof and its water shut in.
- Bare steps on old cones (G4.1.1.3), seed 777, -25650, -11250, 700 x 700 blocks, `BareStepScan`: 209 steps of 5+ blocks, of which 137 are
  rock lips ([[Chunk filling]], meant) and 41 ledges in a desert corner (meant). The 31 in the ground itself were gully edges: the gully shape
  dropped straight down from its edge (`Gullies.layer`), 3-4 blocks at once on a steep cone. With a rounded edge (`Gullies.RIM`) 8 are left.
  The map cells were not the cause; the cone is as steep as before. The 40 on the steep island (seed 42, -6029, -26406) are coves in
  its sea cliffs ([[Coasts]]), now 28.
- Not looked at in game.

In the sea, same squares (before erosion; an island has land the plates' noise did not make):

| Seed | Sea volcanoes | Arc / rift / hotspot | Islands | Flat tops | Crater under water | Go and look (x, z) |
|---|---|---|---|---|---|---|
| 42 | 23 | 8 / 11 / 4 | 4 | 6 | 13 | -6029, -26406 steep island, crater lake; 39004, 9348 **underwater crater**: rim at Y 36, floor at Y -33 |
| 777 | 23 | 7 / 11 / 5 | 6 | 2 | 15 | hotspot line, young to old: 13713, 7776; 10195, 11108; 6863, 13970; 3380, 16651 |
| 8675309 | 20 | 3 / 17 / 0 | 2 | 2 | 16 | 30850, -38377 steep island |

- Region border through the island at 6863, 13970: `VolcanoSeamTest` (same before erosion, 99% within 10 blocks after). Plan tile borders:
  only by construction (a point reads the seed alone), and the island at 224, 43303 beside x = 0 looks whole on the map.
- Rivers and lakes, five windows on three islands: no water steps, none above its bank. The islands are too small for rivers. Walls of 5+
  blocks: 36 on the oldest island, 98 on the steep one (gully sides and sea cliffs).
- Region time (CPU, seed 777, `main` -> now, other work running): with islands 1422 -> 1313 and 1328 -> 1500 ms, without 2000 -> 2391. The
  last one also took 2469 with volcanoes off, so the PC's load moves these more than the volcanoes do; on against off is +5 to +13% with islands.
- Not looked at in game.

Tools: `VolcanoScan` lists them and times regions (`runBiomeAudit -PauditMain=com.earthterrain.gen.core.VolcanoScan --args="50000 7 42"`);
`"sea 50000 42"` lists those in the sea, `"across 42 39004,9348"` prints a worn cross-section;
`GenTool --volcanoes 0`, `RiverScan --novolcanoes` and `DamScan --novolcanoes` switch them off.

## Gotchas
- Sinking (`SINK`) is already in `Volcano.height`: the pipeline adds it back before the first pass and takes it off again by the last.
- `Terrain.ground` is the land without volcanoes; use it for anything a vent needs to know, or it asks itself forever.
- A volcano may fill a sea inlet or a lake, or turn a river (seed 777, -12707, 17942): meant, that is what they do.
- A volcano cannot fade out by distance alone: over falling ground that left a steep artificial face. Hence the rubble.
- Crater lakes come from the normal lake rules. Without `infill` the erosion passes fill every crater with sediment.

## Ideas
- Hotspots under land (Yellowstone).

## History
- 2026-12-22 gully edges rounded, no rows of bare steps (G4.1.1.3, feat/volcano-snow-cleanup)
- 2026-12-22 in the sea too: arcs, ridges, hotspot lines, islands (G4.1.1.2, feat/sea-volcanoes)
- 2026-12-22 built (feat/volcano-cones), tested with terrain batch 43
