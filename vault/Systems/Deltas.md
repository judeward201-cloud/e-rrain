---
status: built, not merged
tasks: [G1.9.15.3, G1.9.15.3.1, G1.9.15.3.2]
code: [gen.core.Deltas, "test: gen.core.DeltasTest", "test: gen.core.DeltaScan", "test: gen.chunk.DeltaMap"]
spec: ["Principles 15 (landmarks come from the simulation)"]
updated: 2026-12-22
---
# Deltas

## What it does
Where a big river carrying enough sediment meets a shallow, sheltered sea, it builds low wet land out from the coast and
splits into branches that each reach the sea (user, 2026-12-22).

## How it works
**No change to the river network.** At sea level all water stands at one level, so a branch needs no solved level: it is
ground cut below the sea, and the sea fills it. The network keeps ending where it meets the sea, now at the head of the delta.

1. **Once per mouth, on the plan** (new class `Deltas`, kept in `WorldNoise` like `Volcanoes`; owner = the plan tile of the
   segment that ends in the sea). It uses only the plan and the ground before erosion, so every region gets the same delta.
2. **Sediment** from the plan rivers above the mouth: flow, relief, softness of the rock. **Waves** take a share away:
   `Coast.exposure` on 256-block cells round the mouth.
3. **Growth** on a local grid (64-block cells, about 2.8 km each way) in many small floods. Each flood takes the cheapest way from
   the head to open sea (old channels are cheap, raised land is dear) and drops its share of the sediment there as a lobe with a
   slope under water (`FRONT` 0.07), and a little beside the channel. Raised lobes make the way longer, so the river moves to another
   side. Deep sea swallows the sediment before any land shows, so deep and steep coasts get none without a rule for it.
4. **Branches:** the ways to the last few lobes far enough apart, found again on the finished land and followed into open water,
   so each one reaches the sea. Shared stretches are wider. The widest is deep enough for boats.
   If that gives a single mouth, it tries again with the mouths closer together (`MOUTH_GAP` 6 cells, down to `LEAST_GAP` 3).
   They bend like the other rivers, but not in the last 200 blocks: bent there, a mouth ran up on land.
5. Too little land (`LEAST_LAND` 0.3 km2), fewer than two branches, or a "sea" under 1 km2 (a hollow in the land): no delta.
6. The new land goes five cells onto the old coast, at 1 block high: waves wear that coast back in the regions, which left a moat.
   Ponds under 25 cells (`POND`, 0.1 km2) beside the new land silt up with it.
7. Smaller plan rivers whose mouths lie in the new land get a channel of their own through it.

**In a region:** one call in `RegionPipeline` after `trunk.hold`, before `Drainage`: raises cells where sediment lies and sets
branch cells below the sea. Small streams that ended at the old coast then find their way over the new land by the normal
drainage, so none is dammed. Small hollows the new land shuts in (up to 64 cells, 6 deep, no plan river: `Deltas.silt`, right after the drainage) silt up
to their rim; bigger or deeper ones stay lakes. **In a chunk:** `ColumnSampler.sampleHeight` cuts the branches at block scale. The cut
fades out on ground 2 to 12 blocks high, so a hill beside a branch slopes to the water.
**Biomes:** a mask on `RegionMaps` (not saved): mangrove where hot, swamp where wet, else salt marsh; beach on the rim where the sea is open; below 0 C the ordinary cold biomes.

## State
Built; not seen in game. Deltas at big mouths, in 131 x 131 km per seed (land, mouths), counted in terrain batch 44 (gen 44, new river courses and sea floor):

| Seed | Deltas | Where |
|---|---|---|
| 42 | 7 of 128 | (48000, 41344) 0.4 (new, G1.9.15.3.1); (9600, -44416) 1.5 km2, 4; (1664, -32128) 1.0; (43136, -27520) 0.8; (31616, -38016) 0.7; (58496, 56960) 0.7; (64640, -47232) 0.5 |
| 777 | 7 of 129 | (-16000, -48256) 2.2, (-13696, 54144) 0.4 (both new, G1.9.15.3.1); (57728, 44672) 3.7 km2, 6; (34688, 9600) 1.7; (-3200, 4736) 1.6, 5; (-28544, 12416) 1.0; (6272, -20352) 0.9 |
| 8675309 | 4 of 147 | (-10368, -5504) 2.3 km2, 5; (48768, -55936) 1.7; (51840, -25216) 0.9; (31872, -31104) 0.5 |

- **River scan** at 5 mouths: no water steps of 2 or more, no water above its banks. Walls of 5 or more at seed 42 (9800, -44400): 183, max 7 (370, max 16 without deltas).
- **Boat** from the sea into the river: yes at all 4 deltas tried (seed 42 (9600, -44416) could not be entered without its delta).
- **Small ponds** without / with: seed 42 11 / 12; seed 777 (57728, 44672) 67 / 13, (-3200, 4736) 35 / 39.
- Closer mouths only added deltas: seeds 1 to 20 73 -> 82, none lost or changed in size. Finding them takes about as long as before.
- The lake behind the delta at seed 777 (59000, 44400) is gone: it was a valley at sea level behind the old coast, raised to land and so filled to its rim.
- **Region time:** 2 to 7% more in the three regions with deltas nearby (one noisy measurement on an earlier version). Batch 44 against gen 43: no clear difference in 8 regions once the deltas are made; finding them took 0.7 to 1.7 s, once per plan tile, in the first region that needs it.
- **Finding them** (G5.2.7, CPU, 6 plan tiles): each mouth is now worked out when a region first comes near it. A whole tile takes 0.09-0.45 s (0.7-1.4 before); one region in the middle of the tile 0-0.05 s (0.7-1.3 before).

Tools: `CellPeek` (gen.core, a main) prints region cells and the delta's own grid round a spot; `runBiomeAudit -PauditMain=com.earthterrain.gen.core.DeltaScan --args="- 42"` lists them, `...gen.chunk.DeltaMap` draws real columns
without and with, counts ponds and follows a boat in from the sea. Switch off: `GenTool --deltas 0`, `RiverScan --nodeltas` (with its own `--out`).

## Gotchas
- `near` works out only the mouths that can touch the rectangle, and first the bigger rivers close to those (a bigger delta rules out a smaller one). A new rule between mouths must keep that order, or the deltas depend on which region came first (`DeltasTest.sameInAnyOrder`).
- Branch cells must join the sea by 8 neighbours: `Drainage.throughPockets` takes a wet patch under 256 cells for a pocket.
- Many plan rivers "end in the sea" in a small hollow inland (exposure about 0.01): `ownSea` leaves those out.
- The new land stays under 1.8 blocks: higher levees held back small lakes in the low ground behind them.
- Cutting everything beside a branch to the sea made walls of up to 30 blocks where a hill stood: both cuts go through `cut`.
- Ground within a block of the sea snaps to land or shallow water, or the shoals fill with small ponds.
- The sediment fades out toward the edge of the growth grid, or the fan ends in a straight step on the sea floor.
- Two deltas keep apart, also across a plan tile border (`BIGGEST`, `tilesNear`): the bigger river's comes first, one order for all tiles. The next tile's plan is only asked for by
  a river that does build a delta: asking for all of them took 2.4 times as long. No pair of deltas across a border was found on seeds 1 to 40, so only the rules are tested.
- New land never rises over `HIGHEST` 1.8. Between a new cell and the hill behind it the mean of both was used, up to 10 or more high: it dammed the hill's own valleys (a lake at y 75, seed 777 (-15210, -46880)).
- A pit at or under sea level left open in the new land is taken for the sea by the drainage: streams run there and end.
- It uses the ground before erosion: a change to `Terrain` near the coast (sea floor, plan rivers) moves the deltas.

## Talks to
- **Reads from** [[Continental plan]], [[Coasts]], [[Rock types]]. **Feeds** [[World generation pipeline]], [[Rivers and lakes]], [[Biomes]].

## History
- 2026-12-22 no delta lost by chance, hollows behind them silt up, deltas see each other across tile borders (G1.9.15.3.1, G1.9.15.3.2, feat/rapids-deltas; needs the batch's generator bump). Not seen in game
- 2026-12-22 found per mouth when needed, same deltas to the bit (G5.2.7, feat/faster-load)
- 2026-12-22 built (G1.9.15.3, feat/deltas; needs the batch's generator bump)
