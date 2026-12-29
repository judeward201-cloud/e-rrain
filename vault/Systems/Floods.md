---
status: runs in the game, started only by a test command; which rivers flood is worked out (flood watch) but not connected
tasks: [G3.1.1, G3.1.2, G3.1.2.1, G3.1.2.2, G3.1.2.3, G3.1.2.4, G3.1.3]
code: [flood.core.FloodSim, flood.core.FloodStep, flood.core.FloodTile, flood.core.FloodGround, flood.core.Flood, flood.core.FloodSource, flood.core.FloodShot, flood.run.FloodRunner, flood.run.FloodLand, flood.run.Floods, debug.FloodCommands, flood.write.FloodWriter, flood.write.FloodWaterBlock, flood.write.FloodWriting, client.FloodWaterLook, flood.watch.FloodWatch, flood.watch.Gauges, flood.watch.Catchment, flood.watch.FloodRate, "test: flood.watch.FloodWatchTest, tool flood.watch.FloodYears", "test: flood.core.FloodSimTest, flood.core.FloodSaveTest, flood.run.FloodRunnerTest", "tools flood.FloodMap, flood.run.FloodCost, flood.core.FloodDrain, flood.core.FloodSpeed, flood.core.FloodUnder"]
spec: ["Flood system"]
updated: 2026-12-29
---
# Floods

## What it does
Water that rises, flows over the land and damages what it hits, driven by heavy rain, snowmelt and storm surge. The river itself stays
ordinary Minecraft water; the flood is extra water on top of it that comes and goes.

**Built so far:** the simulation (G3.1.2), the block writer (G3.1.3) and what runs them in the game (G3.1.2.1). Nothing starts a flood by itself:
only `/tc flood` does. The parts headed "Plan" are not built.

## How the simulation works (built)
`FloodSim` holds the water on square cells (2 blocks) in tiles of 64 x 64 cells. A tile is made when water reaches its edge, asks
`FloodGround` for its ground then, sleeps when nothing moves and goes away when it is dry.

- **Ground:** standing water of the world counts as ground. The flood lies on top of rivers and lakes, and what is poured in is only what the river
  carries *more* than usual.
- **Equations:** the full shallow-water equations on staggered faces (Stelling and Duinmeijer 2003), with Manning friction. The spec's "virtual
  pipes" leave out the momentum water carries along; a dam break is then wrong, and the damage model (G3.2.1) needs right speeds where water shoots through a gap.
- **On a river** (`FloodGround.river` gives its depth): the flood is no thin sheet rubbing over the ground. Friction is that of river and flood together, and the
  river below speeds up too: what it carries more than usual is `v (D + h) - v0 D` (D river, h flood, v and v0 by Manning), which comes to `v (h + 2/3 h D / (D + h))`.
  Without this 60% of a flood stayed on the river as a layer 1-4 blocks deep that crept along.
- **Lower end** (`setRiversLeave`, on when no source is left): flood water on a river cell at the edge of the tiles goes on down the river out of sight (counted in `removed`)
  instead of making new tiles. Water on land still makes tiles. While a source runs the river leads the flood on into new tiles as before.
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
- **Limits:** at most 200 tiles move (3 km²), at most 1,000 exist. At a limit the flow makes and wakes no tile: water that reaches land without a tile runs off and is
  gone (counted in `removed`), so it does not pile up at an unseen wall; a sleeping tile stays a wall until there is room; the sources wait. `full` says so.
- **Sleep:** 20 quiet steps in a row; a tile wakes when water beside it stands 0.01 higher or lower.
- **Same on every run:** no tile waits for another (each works out a rim of its neighbours again), so order and number of threads don't matter. Roots come from a
  table made with `StrictMath`, because `Math.cbrt` may differ between machines.

**Tool:** `runBiomeAudit -PauditMain=com.earthterrain.flood.FloodMap` draws a flood over the mod's own ground (arguments in the class).

## How it runs in the game (built, G3.1.2.1)
`Floods` (game side, server thread) has one `FloodRunner` per dimension with a flood. Everything below it is plain Java.
1. **Thread:** every 5 ticks the runner hands one step of 0.25 s to its own thread ("E-rrain flood"). At most 2 wait, so a flood too large for the
   PC runs slower than the game instead of queueing up. Paused or frozen (`/tick freeze`) game: no steps. Only this thread touches the `Flood`.
2. **Hand-over:** after each step it leaves a `FloodShot`, a copy that never changes (tiles without a change are shared with the shot before). The server thread
   only reads the newest one, once per tick (`FloodWater.refresh`), and writes blocks within the writer's budget. It never waits, except when the world closes.
3. **Ground:** `FloodLand` works out tiles (128 x 128 columns of `ColumnSampler`) on a second thread at lowest priority, after asking for the region maps, so
   nothing blocks. Until a tile is there its edge is a wall. One that fails stays a wall and is logged once ("No ground for the blocks from ..."). Sea cells are held at sea level: the sea takes what arrives.
4. **River source** (`FloodSource`): the nearest river cell within about 700 blocks, moved to the middle of the channel; water comes in over all river cells within 24 blocks. Strength is times
   what fits in the channel (width x depth x Manning's speed at a slope of 1 in 1000), at most 8,000 blocks³ a second. It swells over a minute and ends by itself after 20 minutes.
5. **Drying:** all water loses 0.25 blocks per in-game day while a source runs (it rains, the ground is full) and 1.5 after that, in small bits every 10 s. The same depth
   everywhere: a loss that grows with the depth would tilt the surface of pools that sleep. When no source is left and all water is gone, the flood is over: thread and file go.
6. **Saving:** `earth_terrain/floods/<dimension>.dat`, with every world save and at closing: sources, ground, depths and speeds of every tile, zipped with a checksum and a version number, written beside and
   swapped in. Read back, it goes on bit for bit the same (`FloodSaveTest`). While it is being read the writer waits. Unreadable or of another version: the flood ends, its water is
   taken away and the file is kept as `.dat.broken`. File gone: the same, without a flood.
7. **Closing:** at `LevelEvent.Unload`, before the world's lock is given back: last save, both threads end, at most 10 s; after that the save is given up and the older file stays.

**Commands** (`/tc flood ...`): `start river <strength>`, `stop` (no more water comes in, the rest runs off), `end` (all of it goes away now), `info` (tiles, volume, cost of both threads), `<depth>` (the pool without a simulation; not
while a flood runs).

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
6. **Unload and restart.** Flood water stays in the saved chunk. Every chunk that loads is searched for it (only sections whose palette has the block), and it is raised, lowered or removed to fit the depth of that moment.
7. **No flood, no flood water.** When a flood is over, or a chunk with flood water loads and none runs, the water is taken away under the same budget. Then the writer does nothing until the next flood.

**Saved data:** only the block in the chunk. Worlds from before have none, which reads as "no flood". Without the mod, the game loads it as air.

**For others:** `FloodWriting.show(level, water)` shows a `FloodWater` until it says `over`; `reaches` should say no for dry chunks. All calls come on the server thread.

## How the flood watch works (built, G3.1.1.1; nothing in the game uses it yet)
`flood.watch` works out from the weather which rivers flood and how much water comes. Plain Java; one `FloodWatch.advance` an hour of the game (50 s).

1. **Gauges** (`Gauges.find`, for a square round a player): one where a river comes into the square, and one on every stream that begins inside it, before it
   meets another. No gauge lies upstream of another, so no water counts twice. Streams under flow 4 are left out, at most 40 gauges.
   The water of a flood comes in at the gauge (rivers from outside) or higher up, where the stream has half its water.
2. **Catchment:** the cells that drain to the gauge, followed upstream over region borders (each cell asked of the region that owns it). 32 points spread evenly
   over it stand for all. A region that isn't made yet is left out.
3. **Water in,** at each point, from the background grid (`Sky`): rain x a runoff share (0.1 on dry soil to 0.9 on soaked) + melted snow. Precipitation 1 is 2 mm
   an hour, 1 cm of snow is 1 mm of water, as the weather engine has it.
4. **Store:** `out = store / K`. K goes by the length and slope of the catchment (Kirpich's rule, stretched): 1 hour for a small steep one to 48 for the largest flat ones.
5. **Normal flow** of a river: 0.9 mm an hour x the climate's rain over the catchment. The terrain draws the channel from the same rain, so the normal flow is what the
   channel holds: its width x depth x a speed of 0.5-1.5 blocks a second.
6. **Start** over 3 x normal, **end** under 2.5 x, so it can't flicker. `extra()` is the water to pour in, in blocks³ a second: (times normal - 3) x what the channel
   holds, at most 6 x that and at most 4,000. A river that has run high for days gets used to it: normal is at least its own mean of the last 4 days
   (`USED_TO`). Without that, a rainy summer was one flood of 25 days.
7. **Saving:** `write`/`read` keep every river's water, snow and flood. Rivers left behind are remembered for 2 days of the game, so a short trip doesn't forget a flood.
8. **Time jumps:** the weather of the moment stands for at most 3 hours, the rest of the jump is dry.

### How often: the setting `FloodRate`
It changes how much water a river is used to. Average along one river, from 5 years of the mod's weather over 1,138 rivers (seeds 42, 777 and
8675309, 20 x 20 km round 0,0). A big flood is one of 6 x the normal flow or more; floods less than a day apart count as one.

| Setting | Small floods a year | Big floods | Rivers with none in 5 years | Usual length |
|---|---|---|---|---|
| `NEVER` | 0 | none | all | |
| `RARE` | 0.3 (one in 4 years) | hardly ever | 80% | 5 hours |
| **`NORMAL`** (default) | **1.9** | **one in 4 years** | 40% | 8 hours |
| `OFTEN` | 2.6 | 1.2 a year | 30% | 13 hours |
| `VERY_OFTEN` | 2.1 | 2.5 a year | 24% | 21 hours |

By kind of river, at `NORMAL`:

| Kind | Rivers | Small a year | Big a year | None in 5 years | Usual length | Mostly from snow |
|---|---|---|---|---|---|---|
| small, steep (K to 4 h) | 1,004 | 1.88 | 0.27 | 40% | 7 h | 43% |
| medium (4 to 12 h) | 99 | 2.17 | 0.23 | 36% | 10 h | 28% |
| large, flat (over 12 h) | 35 | 1.45 | 0.13 | 43% | 8 h | 8% |
| dry (climate rain under 0.25) | 179 | 2.21 | 0.52 | 35% | 8 h | 35% |
| wet (over 0.6) | 200 | 1.57 | 0.25 | 45% | 7 h | 42% |
| snowy (a third of the water is melt) | 779 | 1.86 | 0.22 | 30% | 7 h | 60% |

Most come in summer (42%) and spring (28%), fewest in winter (10%). One in ten lasts over 3 days, the longest 13.

**The average hides large differences:** 40% of rivers never flood in 5 years and the others about 3.6 times a year, because the weather rains again and again over the same
cells (`runWeatherTool --jumps` calls them stuck). One in 777's area floods half as often as one in 8675309's. More even floods need more even rain, not another setting.
The mean flow comes out at 0.2 x "normal", so "normal" is really a river well filled, not its average day.

**Tool:** `FloodYears` (class comment says how) runs years of the mod's weather over its own rivers and lists the floods. It keeps the weather in `build/flood-weather`, so
another setting takes a few minutes.

## Plan: from the watch to a flood in the game (G3.1.1.2)
- Run the watch on the weather thread for the square of 2,000 blocks round each player, `watch()` again when they have moved about 500. Read the background grid only
  between steps.
- A river in flood gets a source at its gauge's `pour` point. `extra()` changes each hour, so the source needs a rate that can be changed (`FloodSource` of G3.1.2.1 has one
  fixed peak and ends after a day).
- `Gauges.Channels.BY_FLOW` works the channel's size out from flow and slope. The network the chunks are drawn from (`RegionMaps.rivers`) knows it exactly; pass that where it is there.
- Save the watch in the flood's file. Commands `/tc flood start river|surge <strength>`, `/tc flood stop`.
- **Storm surge:** a cyclone's low pressure and its wind toward the land give a sea level in blocks at the coast, at most 6; sea cells are held at it. Needs the cyclone from the weather engine; until then only the test command.
- **Choke points** need nothing of their own: the narrow valley holds the water back in the simulation. The saved flood-zone map (G1.7.1.2) is then only useful for warnings.

## Plan: what the block writer still lacks
- **Ground from the world:** in loaded chunks a cell takes the highest solid block a player put there, so a wall one block thick holds. Read on chunk load and
  on block changes, through `setGround`.
- **Hollows keep puddles;** `soak` takes 0.25 block per in-game day.
- **Waterlogging** of slabs, stairs and fences; the spec's bitmask is only needed for that.

## Plan: larger floods and changes to the ground
- Block changes go to the simulation through the runner's queue (`setGround`).
- More than 200 moving tiles needs `setParallel` or fewer steps a second. The spec's 4 x 4 cells for very large events cost an eighth.
- The stores of the gauges (G3.1.1) go into the flood's file, with a new version number.
- **Memory:** about 190 KB per moving tile, 32 KB per sleeping one, 16 KB more in the shot.

## Sub-tasks proposed for the board
| Task | What | Needs |
|---|---|---|
| G3.1.1.1 | Gauges and catchment store as plain Java, tests with made-up weather, a tool that lists floods over a year of simulated weather | G3.1.2 |
| G3.1.1.2 | Flood watch in the game, warnings | G3.1.1.1, G3.1.2.1 |
| G3.1.1.3 | Storm surge | cyclones |
| G3.1.3.1 | Ground from player builds, puddles | G3.1.2.1 |
| G3.1.3.2 | Waterlogging | G3.1.2.1 |


## Open questions for the user
1. **How often should a river flood?** Recommended: a small one along a given river about once or twice a year of the game, a big one every few years. That is now the
   default (`FloodRate.NORMAL`); the table under "How often" shows what the other settings do.
2. **What happens to plants under water?** Recommended: crops are lost (as in the spec); grass and flowers come back when the water is gone.
3. **Slabs, stairs and fences under water:** filling them with real water would let that water spread. Recommended: they stay dry at first, waterlogging later as its own step.
4. **Do floods go on where no player is?** Recommended: a flood that has started runs to its end, but new ones start only within about 2,000 blocks of a player.
5. **Should there be a warning?** Recommended: yes, a short message and a louder river about one in-game hour ahead, with a setting to turn it off.

## What the weather lacks for the flood watch (nothing changed there)
- Rain keeps to the same cells, see above.
- Snow and soil of a new grid start from nothing and from the climate, so a place just reached has no spring flood in its first winter.
- `AtmosphereGrid` gives the rain of the moment only; a shower shorter than an hour can be missed or counted for a whole one. A sum per hour would be better.
- Lakes don't hold floods back yet; that would be the watch's own work.

## Talks to
- **Reads from** [[Rivers and lakes]] (levels, flow, receivers), [[Chunk filling]] (`ColumnSampler`, the ground), [[Weather engine]] (rain, soil, snow: only `Sky.of`).
- **Feeds** nothing yet; later [[Geological hazards]] (mudflows and tsunamis use the same grid) and the damage model.

## State
- Works, by unit tests: simulation, block writer, runner, saving, limits. The block writer was tried in the game (2026-12-29) with the test pool. The river flood was tried in the game too (2026-12-29, seed 42, strength 5).
- **In the game** (dedicated server, forced 256 chunks and a viewer, PC busy): 29 moving tiles after 4 min, 26 ms a step; 60-80 tiles, 50-140 ms a step, so the flood runs a little slower than the game (some steps skipped). Block writer 1-3 ms a tick, which `/tick query` (1-2 ms) does not seem to count. After a restart the first steps take longer (185 ms).
- **It goes down** (G3.1.2.2, measured without the game, seed 42 at 2634 10314, strength 5 for 6 minutes; not looked at in the game yet):

| After the source ends | Water left before | now | Land under water before | now |
|---|---|---|---|---|
| 0 min | 1,042,000 blocks³ | 1,036,000 | 234,000 blocks² | 269,000 |
| 5 min | 1,004,000 | 546,000 | 344,000 | 257,000 |
| 10 min | 955,000 | 139,000 | 334,000 | 134,000 |
| 20 min | 758,000 | 37,000 | 303,000 | 43,000 |

![[flood-goes-down.png]]
  While it rises it loses 2.2% of its water (before 1.6%).
- Missing: triggers, waterlogging of slabs and fences, config, push of the current. Plants, snow layers and other
  non-full blocks keep a dry gap in the lowest layer (washing them away is G3.2.2). Rooms are only entered where the simulation has water in their column. Player builds don't hold the water back.
- The land floods will spread over is there: [[Floodplains]]. The flood-zone map of the spec is not saved yet.
- Works, headless only: the flood watch (`FloodWatchTest`, `FloodYears`). Finding the gauges of a square takes 10-50 ms. Nothing in the game calls it.
- **Cost, measured** (one thread, on a PC busy with other tests): about 0.2-0.35 ms per moving tile and step. River floods over 1 km² (24-35 moving tiles, 3-4 steps
  per quarter second) take 15-45 ms per 0.25 s of flood, so 6-18% of one processor core. A sleeping tile costs nothing.
- **Cheaper steps** (G3.1.2.3, one thread, same PC and rivers, `FloodSpeed`, strength 12; most of it the loop over the faces). These replace the flood thread's numbers below:

| Moving tiles | A quarter second before | now |
|---|---|---|
| 40-48 | 20 ms | 11 ms |
| 91 | 59 ms | 30 ms |
| 146-153 | 111 ms | 58 ms |
| 200 (the limit) | 165 ms (worst 192) | 79 ms (worst 129) |

  First step after reading 200 tiles from a file: 244 ms (before 290), the second 76. The 1.9 s seen once in the game after a restart did not come up here; not looked into there.
- **Cost in the game, measured** without the game (`FloodCost`, seed 42, river at 2634 10314: 31 blocks wide, 6 deep, carries about 510 blocks³/s; strength 5; PC busy with other tests).
  Its stand-in world is an array, so the game's own chunks will be slower: `/tc flood info` shows the real numbers.

| After | Moving tiles | Flood thread per 0.25 s | Copy for the server | Server thread per tick | Saving |
|---|---|---|---|---|---|
| 2 min | 15 | 3 ms (worst 8) | 0.03 ms | 0.25 ms | 15 ms, 0.4 MB |
| 6 min | 42 | 30 ms (worst 50) | 0.15 ms | 0.29 ms | 40 ms, 1.4 MB |
| 12 min | 84 | 84 ms (worst 99) | 0.4 ms | 0.34 ms | 78 ms, 2.9 MB |

  The largest source there is (strength 16, 8,000 blocks³/s) had 93 moving tiles after 8 min: 64 ms (worst 132) on the flood thread, 0.35 ms a tick on the server thread, 130-1,060 blocks a tick.
  So about 1 ms per moving tile and quarter second: at the limit of 200 tiles most of one core. Copy and saving are on the flood thread too. Ground of a tile: about 0.5 s on its own thread;
  finding the river took 11 s with the maps read from disk or made.
- **Pictures** (before, end of the peak, highest water, after 20 minutes; colours are depth in blocks):

![[flood-big-river.png]]
Seed 42, blocks (2048,9728) to (3071,10751), 4,000 blocks³ a second more than usual. The river tops its levees and fills the backswamp and the oxbow lakes behind them.

![[flood-river-bends.png]]
Seed 777, blocks (-7680,-14592) to (-6657,-13569), 1,500 blocks³ a second.

## Test in the game
One slot, creative, seed 42. A viewer only for "does it look like water?".
1. `/tp 2560 120 10240`, `/tc flood start river 5`. The answer may take 10-20 s, longer when region maps have to be made ("Looking for...", then where the river is, how wide, how much water). Go there.
2. `/tc flood info` every minute: tiles and water grow, "waiting for ground" falls back to 0, "skipped" stays near 0. Compare both costs with "State" above, and `/tick query`.
3. After 2-5 minutes the river stands over its banks and the water spreads on the low land. Look for: no gaps or steps along lines every 128 blocks, no water hanging in the air, none in closed caves, the river under it unchanged.
4. Leave with the flood running, join again: it stands and goes on (`info`: about the same volume). The log has no error, and `earth_terrain/floods/` one file. Then the same with the server stopped by `/stop`: it ends promptly.
5. `/tc flood stop`: the water sinks and runs off, hollows keep puddles. `/tc flood end`: all goes in seconds; `info` says "No flood here" and no flood water in the loaded chunks; the file is gone.
6. Leftovers: start again, wait for water, stop the server, delete the file, start: the water goes away by itself.
7. Pool: `/tc flood 3`, swim, dive, boat, bucket, closed hut and its door, `/tc flood end`. Everything but the flood water is still there. (A pool does not outlive a restart: its water is then a leftover.)

## Gotchas
- Flood water under solid blocks near a river is right: it stands under overhanging banks and in cave mouths below the flood's level, 1-7 blocks from the open sky
  (`FloodUnder`, seed 42 near 2634 10314, 256 columns, Y 140-149; G3.1.2.4). The writer only gets there through openings.
- `FloodStep.strip` works in short loops over arrays that start at the same face, so that the compiler makes vector instructions of them; nine tenths of the time went into the one large loop
  there was. No branches in them, no NaN turned into a whole number (`(int) NaN` takes a slow path and doubled the time).
- `FloodLand.River.carries` counts at most about 36 blocks of width (it looks within 24 blocks of the middle), so on a river 150 blocks wide strength 5 is little more than once what fits in it.
- Fewer parts per quarter second (at least 0.125 s) save a third of the time but put 15% more land under water: not done.
- Flood water must use vanilla's water **fluid type** (`NeoForgeMod.WATER_TYPE`): with its own, `Entity.isInWater()` and the eye checks answer no.
- Vanilla water does not hide flood water's faces by itself (different fluid), so `BlockFluidFaceMixin` does, or a river under a flood has a second surface.
- `FloodWriting` keeps its own list of loaded chunks (load and unload events), so it also works with no player online.
- The tiles of `FloodSim` are kept in order of their place: with a hash map, who gets the last tile at the limit depended on the past, and a loaded flood went on differently.
- `FloodTile.ground` is shared with shots: change it only by putting a new array there.
- The sea has to be held (`FloodGround.held`), else a flood spreads over it for ever. Such tiles may go away again (`heldByGround`); ones set by `hold` stay.
- `ServerStoppedEvent` comes after the world's lock is given back; `LevelEvent.Unload` before. Whatever writes to the world folder has to end in the second.
- `CompletableFuture.join` can't be interrupted: ask for region maps first (`requestArea`), or the ground thread would outlive the world.
- Grass under standing flood water turns to dirt, as under any water.
- Flood water has the water tag, so mobs, boats and sponges treat it as water, but it is not `Blocks.WATER`: code that asks for that block misses it.
- `skyFrom` uses the heightmap, which counts flood water; the column below it still gets water because the block above has some.
- A checkerboard of high and low cells in fast, deep water means the step limit is too loose. It showed only in two dimensions and with a current (first picture of a real river), not in the dam break along one line; `fastDiagonalFlowStaysSmooth` guards it.
- Carried momentum must use the *old* speed for what leaves (`FloodStep.faces`, `exact`). Taken at the new speed it looked fine, but a dam break's front came 10% late.
- `FloodSim` is for one thread at a time; only `step` spreads over threads by itself.
- A tile that is not awake is a wall for the step; `openEdges` wakes it first when water should cross.
- Region maps have one point per 32 blocks and no channels: never use them as ground for the simulation.
- One roughness (Manning) for all ground so far. Woods and river channels could get their own later.

- Leaves are not air, so tree crowns are dry holes in the flood; a search for steps in the water surface has to leave them out.
- After `end`, `info` can go on saying "flood water in the loaded chunks" for chunks at the edge of what is loaded (not writable); it is taken away when they load fully again.
- A closed room with its door open fills only up to the top of the door; the air above stays.
- Snow also vanishes when a weather grid is made anew. The watch counts at most what the air can melt in an hour, and nothing under 0 °C.
- Two regions may disagree where a cell at their border drains; following the water up must never go twice through one cell.

## History
- 2026-12-29 floods run off through the river and soak in after the source ends; steps at half the time or less, same water; failed ground is logged (claude/flood-drain, G3.1.2.2, G3.1.2.3, G3.1.2.4)
- 2026-12-29 river flood checked in game: spreading, restart, rejoin, stop, end, hut, swim, boat, bucket; no fault found
- 2026-12-29 runs in the game: thread, ground, saving, limits, commands, leftovers (claude/flood-runtime, G3.1.2.1)
- 2026-12-29 simulation core, tests, picture tool, design of triggers and block writer (claude/flood-core-657d21, G3.1.2)
- 2026-12-29 block writer built (G3.1.3)
- 2026-12-29 flood watch: gauges, catchments, setting for how often, tool that lists the floods of years of weather (claude/flood-gauges, G3.1.1.1)
- 2026-12-29 checked in game: water fluid type and face culling fixed
