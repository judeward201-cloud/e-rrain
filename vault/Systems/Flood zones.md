---
status: built, not merged
tasks: [G1.7.1.2]
code: [gen.core.FloodZones, "test: gen.core.FloodZonesTest, tool gen.chunk.FloodZoneScan"]
spec: ["Floodplain and coastal features"]
updated: 2026-12-29
---
# Flood zones

## What it does
Tells for every cell (32 blocks) of a region whether a big flood can come there, from what, and roughly how high it stands: from the river, from
water that backs up behind a narrow place in the valley (a choke point), or from a storm surge at the coast. Nothing in the world changes, and
nothing in the game uses it yet.

## How it works
`FloodZones.of(region, neighbours)`, or `FloodZones.window(...)` for any square of cells. Per cell: `from` (all kinds that reach it, added up), `zone` (the kind that
stands highest), `level` (blocks over the sea) and `depth` (over the ground, or over the ordinary water of a river or lake). Plus the list `chokes`.

- **River:** a big flood rises 1.2 x flow^0.3 blocks over the river, at most 8. From each river cell the water spreads to its neighbours as long as it is higher than their height above
  their own river (`hand`), a little lower with every step (0.1 a cell), and never upward. So it ends within 3200 blocks.
- **Choke point:** the valley floor (less than 6 blocks over the river) is measured across the river. Where it is at most half as wide as in the reach 128 to 640 blocks further up, and that
  reach is flat (fall up to 0.012) and at least 256 wide, the valley is a choke point; within 384 blocks along the river only the narrowest place counts.
- **Backwater:** the narrows must let through what the basin above brings (width x depth^(5/3) over the real cross-sections, Manning), so the water stands higher there: at most
  2.5 x the plain rise. Under 1 block more it is no choke point. Narrows with gentle sides hold back little, because a higher flood gets wide there. This level reaches up along
  everything that drains through the narrows, until the ground is higher; from 2400 blocks on it sinks, and it ends at 4000.
- **Storm surge:** 2.5 blocks on any open coast, up to 2 more with open sea to windward (2048 blocks, by the region's wind), up to 1.5 more where the land closes round a bay. It
  runs into inlets and river mouths and over low land, losing 0.05 a cell on water and 0.1 on land. Hollows under sea level without a way to the sea stay dry.

**Borders:** each cell's ground, water and flow come from the one region that owns it, and no step reaches further than 6400 blocks (`HALO`). So two regions, or any two windows,
give exactly the same answer for a cell. The price is that the eight neighbour regions are needed.

**Not saved, on purpose:** it is quick to work out (see State), a saved map would need all eight neighbours before a region could be written, and the file format can stay as it is. The game should
ask in the background and keep the answer with the region.

## Talks to
- **Reads from** [[Rivers and lakes]] (`flow`, `receiver`, `hand`, rivers, lakes), [[Regions and borders]], [[Climate]] (wind).
- **Feeds** nothing yet; later [[Floods]]: warnings, where to watch rivers, how far a surge can come.

## State
- Works, by unit tests and maps of three seeds. Not looked at in the game, and not used there.
- Time: 30-40 ms for a region once it and its neighbours are loaded, on a busy PC.
- Tool: `gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.FloodZoneScan --args="42 out.png 8192,8192,16384"` (middle and size of a square in blocks) draws the
  zones over the ground and lists the choke points.

**Counts** (2 x 2 regions each, 2026-12-29; share of the land each kind reaches, kinds overlap):

| Seed | Regions | River | Backwater | Surge | Choke points |
|---|---|---|---|---|---|
| 42 | 0,0 to 1,1 | 13.6% | 3.9% | 0.4% | 16 |
| 777 | -2,-2 to -1,-1 | 21.0% | 3.0% | 0.02% | 20 |
| 8675309 | 0,0 to 1,1 | 10.4% | 0.5% | 1.0% | 2 |

River water stands 3.7-5.9 deep (median), backed-up water about 11, surge 1-2. Surge zones are small because little land lies under 6 blocks at the coast.

**Largest choke points:** seed 42 (1232,11664): a floor 910 wide narrows to 224, the river rises 10.2 instead of 8. Seed 777 (-11632,-16208): 1042 to 149 wide, 17.5 instead of 8. Seed 8675309 (2736,4912): 304 to 149, 11.1.

## Gotchas
- **A guide, not the flood itself.** Cells are 32 blocks and know no channels, levees or backswamps ([[Floodplains]] are made at block scale). The simulation must take its ground from `ColumnSampler`.
- The heights are for one "big flood". The rule for the rise is a guess to be tuned when floods can be seen in the game.
- Backed-up water covers only what drains through the narrows. Low ground right beside it that drains elsewhere stays dry on the map, sometimes with a straight edge (seed 42 (1250,11900)); a real flood would spill there.
- Tried and dropped: the rise from the widths alone (width above / width in the narrows)^0.6. It gave 18.6 blocks at seed 42 (1232,11664), where the gentle sides let a higher flood spread.
- Two regions can draw a river differently at their border (receivers may even point at each other), so a valley can lose its stem there and a choke point right at such a place can be missed. The answer is still the same from both sides.

## History
- 2026-12-29 first version (G1.7.1.2, claude/flood-zones); no change to worlds
