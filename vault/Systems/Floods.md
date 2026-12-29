---
status: simulation core and block writer built, not connected yet
tasks: [G3.1.1, G3.1.2, G3.1.3]
code: [flood.core.FloodSim, flood.core.FloodStep, flood.core.FloodTile, flood.core.FloodGround, flood.write.FloodWriter, flood.write.FloodWaterBlock, flood.write.FloodWriting, client.FloodWaterLook, "test: flood.core.FloodSimTest, tool flood.FloodMap"]
spec: ["Flood system"]
updated: 2026-12-29
---
# Floods

## What it does
Water that rises, flows over the land and damages what it hits, driven by heavy rain, snowmelt and storm surge. The river itself stays
ordinary Minecraft water; the flood is extra water on top of it that comes and goes.

**Built so far:** the simulation (G3.1.2, plain Java) and the block writer (G3.1.3). They are not connected yet (G3.1.2.1): in the game only the test command `/tc flood` puts water down. The parts headed "Plan" are not built.

## How the simulation works (built)
`FloodSim` holds the water on square cells (2 blocks) in tiles of 64 x 64 cells. A tile is made when water reaches its edge, asks
`FloodGround` for its ground then, sleeps when nothing moves and goes away when it is dry.

- **Ground:** standing water of the world counts as ground. The flood lies on top of rivers and lakes, and what is poured in is only what the river
  carries *more* than usual.
- **Equations:** the full shallow-water equations on staggered faces (Stelling and Duinmeijer 2003), with Manning friction. The spec's "virtual
  pipes" leave out the momentum water carries along; a dam break is then wrong, and the damage model (G3.2.1) needs right speeds where water shoots through a gap.
- **Large steps:** where a wave would run more than 0.63 cells in one step, the water there gets extra inertia (`2.5 g h dt²/dx²`). So any step is
  stable; such waves are only slowed to 0.63 cells a step (at 0.25 s and 2 blocks: still water deeper than 2.6 blocks), all others run at their true speed.
  In running water the limit is lower, by the share of a cell the water itself moves. Friction is taken at the new speed.
  Water never runs further than one cell in a step (8 blocks a second), so far too large a step stays calm but
  holds deep rivers back, makes them pulse and lets fast water climb far too high up a slope (the extra inertia weakens gravity too). So `advance` takes steps that fit the water there is (`safeStep`): planned 0.25 s, down to 0.0625 s for deep fast water.
- **No water made or lost:** depths are whole numbers of 1/524288 block, and what leaves one cell is exactly what enters the next.
  A cell never gives more than it has. `added() - removed()` is always the volume, to the last unit.
- **Dry cells and walls:** a face is closed until the water stands over the higher ground beside it. Over a wall or a fall the water drops freely. Water
  thinner than 0.004 blocks stays put until `soak` dries it.
- **Sea and surge:** `hold` keeps a cell at a level: the sea takes what arrives; raised, it pushes a surge inland.
- **Sleep:** 20 quiet steps in a row; a tile wakes when water beside it stands 0.01 higher or lower.
- **Same on every run:** no tile waits for another (each works out a rim of its neighbours again), so order and number of threads don't matter. Roots come from a
  table made with `StrictMath`, because `Math.cbrt` may differ between machines.

**Tool:** `runBiomeAudit -PauditMain=com.earthterrain.flood.FloodMap` draws a flood over the mod's own ground (arguments in the class).

## How the block writer works (built, G3.1.3)
`FloodWriter` (plain Java) gets the depth and ground height of every column (`FloodWater`) and turns them into blocks.
1. **Flood water is a block of its own** (`earth_terrain:flood_water`). It looks, swims and drowns like water, but never flows, spreads
   or dries by itself, and no other fluid pushes it away. A bucket takes ordinary water out of it.
2. **Whose water is it?** The block says so. The writer only fills air and only changes or removes flood water, so ponds, rivers, builds
   and water a player pours in the meantime stay. Nothing extra is saved.
3. **Height.** Full blocks, then a top layer in eighths. Under 0.03 blocks deep it is dry. A top layer only changes when the
   water is 3/4 of an eighth off, so ripples cost nothing.
4. **Indoors.** Water comes in where the column is open to the sky and creeps on through openings, one block per look. A closed room stays
   dry. In holes and cellars it goes at most 6 blocks below the ground of its column, so floods don't pour into the deep caves.
5. **Budget.** At most 1,500 changes and 4,096 columns looked at per tick, chunk after chunk. It rises from the bottom and sinks from
   the top, so no water hangs in the air when the budget runs out.
6. **Unload and restart.** Flood water stays in the saved chunk. When the chunk loads while a writer runs, its flood water is found again (only
   sections whose palette has the block are searched) and raised, lowered or removed to fit the depth of that moment.

**Saved data:** only the block in the chunk. Worlds from before have none, which reads as "no flood". Without the mod, the game loads it as air.

**For the simulation (G3.1.1, G3.1.2):** give `FloodWriting.start(level, water)` a `FloodWater`; `reaches` should say no for dry chunks. All calls come
on the server thread. If a flood can last over a restart, start a writer again when the server starts, or its water stays.

## Plan: how a flood starts (G3.1.1)
A **flood watch** runs once per in-game hour (50 s) for rivers near players, on the weather thread.

1. **Gauges:** river cells near players (about 2,000 blocks) where a stream enters that area or joins another. The upstream cells come from the region's `receiver`
   map; about 32 of them, spread over the catchment, stand for all.
2. **Water per hour at each sample**, from the background weather grid: rain x a runoff share (0.1 on dry soil to 0.9 on
   soaked soil, from `soil`) + snowmelt (what the snowpack lost that hour, 1 cm of snow = 1 mm of water).
3. **Store:** the catchment holds this water and lets out a share each hour: `store += in; out = store / K`, with K from about 1 hour (small and steep) to 2 days
   (large and flat). This gives the spec's flashy streams and slow lowland rivers with no drawn curve.
4. **Start:** when `out` is over 3 x the river's normal flow. The simulation gets `(out / normal - 3)` x what fits in the channel, up to a limit. It ends under 2.5 x, so it can't flicker.
5. **Storm surge:** a cyclone's low pressure and its wind toward the land give a sea level in blocks at the coast, at most 6; sea cells are held at it. Needs the cyclone from the weather engine; until then only the test command.
6. **Choke points** need nothing of their own: the narrow valley holds the water back in the simulation. The saved flood-zone map (G1.7.1.2) is then only useful for warnings.

Commands for testing: `/tc flood start river|surge <strength>`, `/tc flood stop`.

## Plan: what the block writer still lacks
- **Ground from the world:** in loaded chunks a cell takes the highest solid block a player put there, so a wall one block thick holds. Read on chunk load and
  on block changes, through `setGround`.
- **Hollows keep puddles;** `soak` takes 0.25 block per in-game day.
- **Leftovers:** a chunk that loads with `flood_water` while no writer runs keeps it; it should lose it, under the same budget.
- **Waterlogging** of slabs, stairs and fences; the spec's bitmask is only needed for that.

## Plan: threads, cost, saving
- The simulation gets its own background thread, `advance` four times a second. It hands the server a finished copy of the depths; the server thread only writes blocks. Block changes go the other way through a queue.
- **Ground of a new tile** comes from `ColumnSampler` (16,384 columns), also in the background; until it is there the edge is a wall (`fill` returns false).
- **Measured cost:** see State. **Memory:** about 190 KB per moving tile, 32 KB per sleeping one.
- **Limit:** about 200 moving tiles (3 km²) on one thread; more needs `setParallel` or fewer steps a second. The spec's 4 x 4 cells for very large events cost an eighth.
- **Saving:** per dimension one file: tiles (ground changes, depth, speeds; packed) and the stores of the gauges, with the world save. Lost or
  unreadable: the flood ends and the leftovers rule cleans up.

## Sub-tasks proposed for the board
| Task | What | Needs |
|---|---|---|
| G3.1.1.1 | Gauges and catchment store as plain Java, tests with made-up weather, a tool that lists floods over a year of simulated weather | G3.1.2 |
| G3.1.1.2 | Flood watch in the game, `/tc flood start`, `stop`, `info` | G3.1.1.1, G3.1.2.1 |
| G3.1.1.3 | Storm surge | cyclones |
| G3.1.2.1 | Background thread, ground from `ColumnSampler`, limits, saving | G3.1.2 |
| G3.1.3.1 | Ground from player builds, puddles, leftovers when no writer runs | G3.1.2.1 |
| G3.1.3.2 | Waterlogging | G3.1.2.1 |

First flood to see in the game: G3.1.2.1 and the command of G3.1.1.2.

## Open questions for the user
1. **How often should a river flood?** Recommended: a small one along a given river about once or twice a year of the game, a big one every few years.
2. **What happens to plants under water?** Recommended: crops are lost (as in the spec); grass and flowers come back when the water is gone.
3. **Slabs, stairs and fences under water:** filling them with real water would let that water spread. Recommended: they stay dry at first, waterlogging later as its own step.
4. **Do floods go on where no player is?** Recommended: a flood that has started runs to its end, but new ones start only within about 2,000 blocks of a player.
5. **Should there be a warning?** Recommended: yes, a short message and a louder river about one in-game hour ahead, with a setting to turn it off.

## Talks to
- **Reads from** [[Rivers and lakes]] (levels, flow, receivers), [[Chunk filling]] (`ColumnSampler`, the ground), later [[Weather engine]] (rain, soil, snow).
- **Feeds** nothing yet; later [[Geological hazards]] (mudflows and tsunamis use the same grid) and the damage model.

## State
- Works: the block writer, against a fake flood (`FloodWriterTest`). Tried in the game (2026-12-29); nothing starts it but `/tc flood`.
- Missing: the simulation in the writer, waterlogging of slabs and fences, puddles, config, push of the current. Plants, snow layers and other
  non-full blocks keep a dry gap in the lowest layer (washing them away is G3.2.2). Rooms are only entered where the simulation has water in their column.
- The land floods will spread over is there: [[Floodplains]]. The flood-zone map of the spec is not saved yet.
- Works: the simulation, by unit tests and in pictures of a real valley.
- The simulation is not in the game: no ticks, no saving, not connected to the writer.
- **Cost, measured** (one thread, on a PC busy with other tests): about 0.2-0.35 ms per moving tile and step. River floods over 1 km² (24-35 moving tiles, 3-4 steps
  per quarter second) take 15-45 ms per 0.25 s of flood, so 6-18% of one processor core. A sleeping tile costs nothing.
- **Pictures** (before, end of the peak, highest water, after 20 minutes; colours are depth in blocks):

![[flood-big-river.png]]
Seed 42, blocks (2048,9728) to (3071,10751), 4,000 blocks³ a second more than usual. The river tops its levees and fills the backswamp and the oxbow lakes behind them.

![[flood-river-bends.png]]
Seed 777, blocks (-7680,-14592) to (-6657,-13569), 1,500 blocks³ a second.

## Test in the game later
One slot, creative; a viewer is needed for steps 1 and 5 (does it look like water?).
1. Stand on a river bank, `/tc flood 3`: a pool 48 blocks wide rises over 15 s. Smooth, coloured like the river, no flicker, no flowing at its edge.
2. Swim, dive (bubbles, fog), float a boat, fill a bucket (gives a water bucket). Pour the bucket out in the flood, and place a few blocks.
3. A closed hut in the pool stays dry; open the door and the water comes in.
4. `/tc flood end`: all sinks. The river, the poured water and the placed blocks are still there.
5. Again `/tc flood 3`, then leave with the water standing, restart: it still stands. `/tc flood end` takes it away. Look at the tick time (`/tick query`).

## Gotchas
- Flood water must use vanilla's water **fluid type** (`NeoForgeMod.WATER_TYPE`): with its own, `Entity.isInWater()` and the eye checks answer no.
- Vanilla water does not hide flood water's faces by itself (different fluid), so `BlockFluidFaceMixin` does, or a river under a flood has a second surface.
- `/tc flood` takes over the chunks around players and ones that load later. With no player online, chunks already loaded are not written.
- Grass under standing flood water turns to dirt, as under any water.
- Flood water has the water tag, so mobs, boats and sponges treat it as water, but it is not `Blocks.WATER`: code that asks for that block misses it.
- `skyFrom` uses the heightmap, which counts flood water; the column below it still gets water because the block above has some.
- A checkerboard of high and low cells in fast, deep water means the step limit is too loose. It showed only in two dimensions and with a current (first picture of a real river), not in the dam break along one line; `fastDiagonalFlowStaysSmooth` guards it.
- Carried momentum must use the *old* speed for what leaves (`FloodStep.faces`, `exact`). Taken at the new speed it looked fine, but a dam break's front came 10% late.
- `FloodSim` is for one thread at a time; only `step` spreads over threads by itself.
- A tile that is not awake is a wall for the step; `openEdges` wakes it first when water should cross.
- Region maps have one point per 32 blocks and no channels: never use them as ground for the simulation.
- One roughness (Manning) for all ground so far. Woods and river channels could get their own later.

## History
- 2026-12-29 simulation core, tests, picture tool, design of triggers and block writer (claude/flood-core-657d21, G3.1.2)
- 2026-12-29 block writer built (G3.1.3)
- 2026-12-29 checked in game: water fluid type and face culling fixed
