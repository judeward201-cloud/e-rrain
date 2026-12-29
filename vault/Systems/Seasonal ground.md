---
status: done
tasks: [G2.2.2, G2.2.2.8, G2.2.2.9, G2.2.2.10, G2.2.2.11, G2.2.2.13]
code: [weather.SeasonalSurface, weather.BuriedPlants, weather.ClearedSnow, weather.core.ClearedColumns, weather.core.BuriedColumns, weather.core.GroundSnow, weather.core.SkippedDays, gen.feature.ClimateFreezeFeature, weather.core.Foliage, weather.client.SeasonColours, weather.FoliageSync, weather.core.SurfaceWeather, weather.WeatherConfig]
spec: ["Seasons"]
updated: 2026-12-23
---
# Seasonal ground

## What it does
Snow layers and ice come and go with the simulated weather: the snow line comes down in winter and goes back up in spring.

## How it works
- `WeatherManager` keeps a copy of every active grid (`SurfaceWeather.Snapshots`) after each step; a column reads the grid
  that has it nearest its middle, so snow and ice follow each player's own weather (G2.1.29.3). A chunk that loads before
  its place has a grid (the terrain is still being made) is kept and filled once the grid is there.
- **No starting snowpack** (G2.2.2.4, 2026-12-12): a new world, and grid cells that scroll in, start with 0 cm. Why not
  place a starting pack with the chunk at generation instead: the snowy biomes already lay their own snow at generation,
  so a second pack from the coarse weather grid could only disagree with them (that was the speckled fan the user saw),
  and it would need a generator version bump. Now every live snow cover comes from snow that fell in the simulation.
- **Laying snow, a whole chunk at a time** (`SeasonalSurface.pass`): a chunk that loads gets its cell's snowpack at once
  (`ChunkEvent.Load` queues it, up to 8 per tick; it waits until its 8 neighbours are loaded, because it reads their
  ground); random chunks anywhere in view of each player grow one layer toward their target and lose what melted.
- **No straight edge** (`GroundSnow.visits`, G2.2.2.10): all chunks in view are visited alike, about once in 145 ticks, with
  at most 4 per player and tick (2 before, within 8 chunks). Beyond a view distance of about 11 each chunk's turn comes
  less often (every ~270 ticks at 16, ~1,060 at 32), the same near and far. Rejected: blending the edge (a wide band of
  half-done snow still shows from a hill), and a separate slower budget for far chunks (the edge would show until they
  caught up). Ice does the same, with at most 68 columns per player and tick.
- **Skipped days** (`SkippedDays`, G2.2.2.10): a jump of more than half a day (`/tc season set`, `/time add`, a long sleep) is
  played through by the simulation. Meanwhile each active cell keeps, for columns 40 °C colder to 14 °C warmer than itself
  in steps of 2 °C, the layers that melted (at the live pace) and the layers of new snow lying at the end, and its lowest
  snowpack. When the jump is done, all loaded chunks catch up, nearest first (~3 ms each, at most ~5 ms per tick): each column loses what melted, or gets what
  fell where that is deeper (`GroundSnow.afterSkip`). The marks of cleared snow follow the lowest snowpack down, so
  only snow that fell in the skipped days lies there again. The record goes on after the jump for chunks that load later. A chunk
  remembers the jump it caught up with (`snow_skip`, one number, saved), so a reload does not lay the snow twice.
- **The land** (`GroundSnow.land`, plain Java): from the bare ground (down through trunks, leaves, plants and old snow) of
  the chunk and 9 blocks around it. Per column: `warm` (sun side and slope warmer, north side cooler, broad 32-block
  noise), `hold` (drift: ground lower than the 13x13 blocks around and slightly west of it holds up to 2x, ridges down to
  0.35x, slopes over 1.4 less, over 3.6 and cliff faces none), `order` (its turn to melt). Kept 10 minutes per chunk.
- **Depth** (`GroundSnow.depth`) = min(`maxSnowLayers`, 0.8 + snowpack / 10 cm) x `hold`, thinning over the last 2 °C
  below the snow line. First snow falls in the hollows and on flat ground, ridges follow. Leaves carry one layer, the
  ground under them one layer once more than one lies outside.
- **Buried plants** (`BuriedPlants`): snow replaces short grass, ferns, small flowers and dead bushes, and the same plant
  comes back when the last layer goes, also one a player placed, and when the snow is shovelled off (within ~20 s, also in frost, if the
  spot is still empty natural ground). Crops, saplings, mushrooms and modded plants are never touched.
  Saved as one number per buried plant in the chunk, gone when the snow is. Rejected: choosing the plant again from biome
  and position (grows grass on mown lawns, loses placed flowers); a snow block that holds its plant (no extra data, but
  shader packs treat only `minecraft:snow` as snow, so it could show as spots).
- **Tall plants** (G2.2.2.9): tall grass, large ferns, sunflowers, lilacs, rose bushes and peonies stand out of one layer of snow and
  are buried whole where it is to lie 2 layers or deeper (`BuriedColumns.TALL_FROM`); both halves come back like the small plants. They stand
  again after a thaw and after digging, also under a roof two or more blocks up; only with a block right above the snow is there no
  room, and the plant drops as an item (vanilla would have broken it then; tall grass and large ferns drop nothing). Small plants always fit. Permanent snow
  at generation (`ClimateFreezeFeature`) still leaves them standing. With `maxSnowLayers = 1` only drifts of 2 layers bury them.
- **Snow under a roof** (G2.2.2.13): snow that lay in the open when a block was built over it goes on melting at the pace of the
  snow outside (`SeasonalSurface.meltRoofed`, also in skipped days), and none falls there. It is told apart by what the chunk keeps in
  `buried_plants`: every buried plant, and for bare ground a mark (`BuriedColumns.BARE`) set when the first roof goes over it
  (`BuriedPlants.roofBuilt`, from the `LevelChunk` mixin). Snow a player lays under an existing roof has no mark and stays; snow
  they laid outdoors counts as the weather's, as it always did. Digging marked snow removes the mark at once, so what is laid there next stays.
  Rejected: marking all weather snow (a number for every column of every snowy chunk, for a rare case); melting only the
  spots with plants (a thawed barn floor full of leftover snow patches).
- **Snow that was taken away stays gone** (`ClearedSnow`, G2.2.2.11): snow layers that go by anything but our own melting
  (a shovel, the block under them broken, a block in their place, a torch, an explosion) leave a mark on their column:
  the snowpack of that moment and the layers left. A mixin on `LevelChunk.setBlockState` sees them all; no event does.
  A marked column grows only by what fell since (`GroundSnow.depthAgain`): the first layer while snow falls or from
  0.5 cm of new pack, then one more per 10 cm, never deeper than the land around it. So a chunk that was unloaded during
  the snowfall still gets its snow. The mark's snowpack follows the cell's down as it melts, and the mark goes when it
  reaches 0. Saved as one number per cleared column in the chunk (`cleared_snow`); worlds without it load as before.
  Rejected: growing only while it snows (misses unloaded chunks, and jumps back to the old depth).
- **Melting** (`GroundSnow.melts`): time runs in slots of 10 s, 20 to a round. A column's turn in the round is its `order`,
  and the warmer it is (`warm` included) the more rounds count. So the melt sweeps over the land: sunny, low and thin
  first, shaded drifts last, in one piece and the same on both sides of a chunk border. Same speed as before (at most one
  layer per 4,000 ticks).
- **Permanent snow** (`ClimateFreezeFeature`, snowy biomes at generation) uses the same land and buries plants too: 2
  layers on flat ground, deeper in drifts, one layer at the biome's edge, none on cliffs. Where it lies did not change.
- **Grass lives under snow** (`SpreadingSnowyDirtBlockMixin`): see research, cause 5.
- **Ice**: random columns in the whole view of each player, ~18 per tick for each 289 chunks (vanilla's rate).
- Temperature at a column = the grid's temperature minus 0.0325 °C per block above the cell's ground (the same 32.5 °C per
  1,000 blocks as world generation).
- Snow lies at or below 0.5 °C (with `warm`) when it snows or the cell's snowpack is over 2 cm, and melts above 1 °C.
- Ice: source water at a shore freezes below -3 °C; ice lying on water, or on natural ground (a frozen one-deep pond or stream), melts above 2 °C.
- **Grass and leaf colours** (G2.2.2.2, 2026-12-12): `Foliage.Field` keeps per active-grid cell (256 blocks, keyed by
  absolute cell, one field over all players' grids) `leaf` (0 green..1 turned), `dry` (0 lush..1 straw) and `wet` (recent rain), relaxing over days
  (leaf/dry 3 days, wet 0.5 day up / 5 days down). Leaf target: in the cooling half of the year (after mid-summer)
  turns from 14 to 6 °C; in the warming half greens above 0..6 °C; warm cells never turn. Dry target: cold below 4 °C,
  or heat above 18 °C unless it rained lately. A jump (`/tc season set`, first update) snaps to the target. Every 10 s
  the server sends 9x9 cells around each player (`FoliageSync`, ~170 bytes). Client (`SeasonColours`): colour handlers
  for grass/ferns (biome grass colour to straw), oak/jungle/acacia/dark oak/mangrove/vine (biome foliage colour to
  yellow/orange/red per ~4-block tree group, browning late), birch (yellow), spruce (slightly duller only). The drawn
  values move to the server's in steps of 1/8; after each step loaded chunks are re-meshed 3 columns per tick nearest
  first (non-air sections only). `-Dearth_terrain.foliageLog=true` logs each sweep's main-thread cost.
- Config (`serverconfig/earth_terrain-server.toml`): `weather.seasonalSnow`, `weather.maxSnowLayers`.

## Research: why snow looked bad (G2.2.2.8, 2026-12-19)
**Vanilla's rules** (decompiled 1.21.1):
- `freeze_top_layer` (last generation step) puts one layer on top of MOTION_BLOCKING where the biome is cold, the block is
  air and `canSurvive`: a full top face below, or leaves; not ice. Plants don't block motion, so a column with grass has
  grass, not air, there: **vanilla also leaves grass spots**. It hardly shows there because snowy biomes have little grass.
- Snowfall: a random column per chunk per 16 ticks on average, plus one layer up to `snowAccumulationHeight` (default 1).
- Grass blocks turn `snowy` (white sides) when the block above is snow. Nothing under leaves: the top is the leaf.
- Layers melt only by block light above 11, never by warmth.
- Grass blocks survive under exactly one layer; under two or more they turn to **dirt** by random ticks.

**Real snow:** an even sheet on meadows with the grass buried; wind moves it from ridges into hollows, lee sides and
forest edges, over some 6-20 m on open mountain slopes ([Cryosphere 2023](https://tc.copernicus.org/articles/17/1225/2023/));
crowns catch part of it, so it is thinner under trees; sunny slopes melt out first, forest shade slows that, and thin snow
goes before deep ([SLF](https://www.slf.ch/en/news/how-forests-affect-snow-cover/)). No source found for trunks melting
out first; the thin snow under trees gives that look here.

| Cause in our snow | Now |
|---|---|
| 1. Columns with grass, flowers or ferns were skipped: green spots | plants are buried and come back |
| 2. Slope measured on WORLD_SURFACE: grass was a step, trees cliffs: bare rings | bare ground, smoothed |
| 3. Melting by single random columns: salt and pepper | a sweep over the land |
| 4. Edge cut by 8-block noise, depth nearly flat | depth follows drifts and slope, margin thins out |
| 5. (new) Grass under 2-3 layers turned to dirt: brown meadows after the thaw | a mixin keeps it alive under any snow |
| 6. (new) Permanent snow always 1 layer, live snow 1-3: a step where they meet | one depth rule |

## Talks to
- **Reads from** [[Weather engine]].
- Changes blocks placed by [[Chunk filling]] (the first snow of a snowy biome).

## State
- Checked 2026-12-10 (seed 42, 1920,1920 summit y470, 4 test platforms): winter freezes shore water inward, snow layers grow while it snows (capped at 1 + snowpack/10 cm), summer melts open layers and thaws ice; layers laid under a roof, snow_block and packed_ice stay. Tick cost about 1 ms.
- Not done: spring melt feeding rivers ([[Floods]]).

## Gotchas
- Season colours: other leaves (cherry, azalea, modded) keep their own colours; a mod that registers colour handlers for vanilla leaves after ours wins. Distant Horizons LODs keep the colours they were built with until rebuilt.
- Vanilla's weather cycle still runs on the server: while vanilla "rains", it lays one layer in cold biomes whatever the simulation says.
- Only `minecraft:snow` layers open to the sky, under leaves only or roofed over later, and `minecraft:ice` on top of water or natural ground (dirt, sand, stone, gravel, clay) change. Ice on planks, bricks or other ice stays. Snow layers or ice a player laid on natural ground outdoors melt too.
- The server log prints "Seasonal snow: N chunk fills, X us each, Y us per tick" every 5 minutes: the fill cost.
- Test tip: `tick sprint 6000` after `/tc season set N`; a column is visited only about once per 4000 ticks, so a few minutes of real time is not enough. Dry winter cells lay nothing: use `/tc weather storm` (snow needs precip or snowpack).
- Ice laid on shallow water used to be thawed only if water lay under it, so one-deep rivers and ponds froze for good (fixed 2026-12-10).

- Season colours checked in game 2026-12-12 (seed 42, forest at -322,345, day 36/60/72, Iris + Solas on): leaf and grass tints change, no errors. (Tuned in G2.2.2.6: a 9-12 °C forest at day 66 now shows yellow, orange and red.) The first 6 sweeps and any over 5 ms are logged without a flag. A season jump needs ~1 min for the weather catch-up, then ~10 s per 1/8 step of the drawn colour (about 80 s from green to a 0.6 turn).

- Re-mesh cost (G2.2.2.6, seed 42, render distance 12): a sweep re-marks 729 columns over ~240 ticks, 7-10 ms on the main thread in total (~0.04 ms per tick); the meshing itself runs on the section builder threads. Sweeps come every ~12 s while the drawn colour steps.
- Before G2.2.2.6 the leaf target switched to the spring rule at mid-winter (0.875), so a mild winter (~5 °C) greened leaves again in December-like days.

- Warm biomes (base temperature 0.95 and up: savanna, desert, badlands, jungle, scrub) ignore the shade and edge noise: snow lies there only when the column is at or below -1 °C (`SurfaceWeather.WARM_SNOW_MAX_C`). Seed 777 (-5840,-480), low savanna with a 14 °C climate, has winter lows near +1 °C; the up to 2.25 °C of shade and noise had laid stray patches there (G1.4.7.9). `runWeatherTool --args="--seed 777 --x -5840 --z -480 --start 0 --snowAt 87"` prints a year of column temperature and snowpack at a point.

- A mark compares snowpacks, so it can be fooled where the pack changes without snowfall: after a trip so far that the
  weather grid at home was dropped and starts again from the background grid, cleared snow may come back; snow that fell
  after a thaw while the chunk was unloaded is missed until the next snowfall.
- A mark is per column, not per height: snow taken from a tree top, a roof or a cave also holds back new snow on the ground of
  that column (what already lies there stays).
- Snow on bare ground that was roofed over before G2.2.2.13 has no mark and stays; with a plant under it, it melts now.
- Breaking the ground under buried snow, or putting another block in the snow's place, loses the plant without an item.
- Two wheat seeds near the test platform (2026-12-23): no cause found in our code. Snow replaces short grass directly, which never drops;
  tall grass loses its top without drops, and its loot needs both halves, so it cannot drop when it comes back either. Vanilla does drop
  seeds (1 in 8) when the ground under grass is replaced, as `/fill` for a platform does, or when water washes grass away.
- Only taken snow is marked. A roof or platform built over snowless ground still gets the cell's snow at once.
- The weather only runs with a player online, so checking snow in a test slot needs the viewer, not just the server.

## Test plan (in game, G2.2.2.9)
On a flat meadow place a few of each tall plant, `/weather rain 1d` in frost until 2-3 layers lie: the plants are gone whole, with no
items, no half plants and no particles; under one layer they stand. Thaw: all are back, both halves. Shovel one out: back within ~20 s.
Under a roof: see the plan below.
Seen 2026-12-23 (seed 42, platform at y151, `/tc season set 84` then `36`): all six tall kinds buried and back, also across a chunk border, after digging and with the item case above; one under leaves kept standing (thinner snow there).

## Test plan (G2.2.2.13, test server with a viewer)
Flat platform of grass blocks, seed 42, `/tc season set 84`, snow 2+ layers deep over sunflowers, poppies and bare grass. Then:
1. Stone 1, 2 and 5 blocks above the snow of a sunflower, and a 5x5 roof 3 up over plants and bare ground. In frost: nothing changes.
2. Under a second roof, built before, lay snow by hand. `/tc season set 36`: the snow under the roofs of step 1 goes, bare spots too; the hand-laid snow stays.
3. The sunflowers stand whole, except the one with stone right above the snow: that one lies there as an item.
4. In frost again, dig the snow over a sunflower with a roof 2 up: it stands within ~20 s, no item, and no snow comes back.
5. Roof snow over, save and restart the server before the thaw: it still melts.

Seen 2026-12-23 (seed 42, grass platform at y401 near spawn, after `save-all flush` and a server restart): roofed bare
spots melted under a single block and under a 5x5 roof and short grass came back; hand-laid snow under an older roof and
snow relaid after digging stayed; digging snow off a poppy under a roof in frost brought it back with no new snow. Some
roofed and some open columns still lay at the end alike (about 1 °C on the platform). Not seen: steps 1 and 3 for tall
plants (only one layer fell there, so sunflowers stood).

Gotchas for such a test: `tc season set` answers "waiting for the terrain regions" right after a restart and does
nothing then; the test server is on peaceful (`/difficulty hard` for phantoms).

## History
- 2026-12-23 snow that is roofed over still melts, buried plants come back there (feat/roofed-snow, G2.2.2.13)
- 2026-12-22 deep snow buries tall plants (feat/weather-commands, G2.2.2.9)
- 2026-12-22 skipped days lay and melt snow, snow and ice change in the whole view (feat/snow-follow-ups, G2.2.2.10)
- 2026-12-21 snow that was taken away stays gone until it snows again (feat/snow-stays-gone, G2.2.2.11)
- 2026-12-19 snow, ice and season colours per place for several players; not yet seen in game (feat/weather-players, G2.1.29.3)
- 2026-12-12 autumn reaches orange/red at 9-12 °C, leaves stay turned through winter, grass straws from 8 °C (feat/autumn-colours, G2.2.2.6)
- 2026-12-12 grass and leaf colours by season (feat/season-colours, G2.2.2.2)
- 2026-12-10 snow and ice (feat/season-snow, G2.2.2)
- 2026-12-10 checked in game; thaw of ice on one-deep water fixed (check/season-snow)
- 2026-12-10 ice thaws only on water or natural ground: after 9,000 summer ticks 56 of 64 ice blocks on stone thawed, 0 of 64 on planks
- 2026-12-10 winter storm at 1923,1917 (seed 42): 4 cm of snowpack gives 1 layer, 21 cm gives up to 3 layers. Not seen yet: a summit that keeps its snow through summer
- 2026-12-12 no starting snowpack; snow laid a whole chunk at a time with a ground-shaped edge (feat/snow-cover, G2.2.2.4)

- Checked 2026-12-12 (seed 42, 1920,1920, y459): after a storm in winter the ground is evenly snowed over a 60-block line (no specks); thaw after /tc season set 36 melts layers gradually (3 to 1 over ~12000 ticks, patchy by slope/noise). Fill cost 0.2-0.5 ms per tick while chunks load, 10-80 us per chunk. Gotcha: after /tc season set the weather catch-up takes ~1 min real time (tc weather says 'updating'), and tick sprint during it delays it; wait before sprinting to test thaw.
- 2026-12-13 no snow from shade and edge noise in warm biomes, only in a real cold snap; `--snowAt` probe in the weather tool (feat/savanna-snow, G1.4.7.9)
- 2026-12-19 snow follows the bare ground, buries small plants, melts in a sweep; research written (feat/snow, G2.2.2.8). Seen in game (seed 42, hillsides at 1900,1960 and 1552,2064): full cover with no grass spots. Test platform: 144 of 144 placed poppies buried and back after the thaw, 36 saplings untouched, 576 of 576 grass blocks still grass. Cost: 50 us per tick while melting, 140-370 us while chunks load (200-500 before). Not seen in game: a half-melted slope, a flat meadow, the border of permanent and seasonal snow, the thin snow under trees (lowered to 1.1 layers after the look).
- The record of skipped days lives in memory: after a server restart, chunks that had not loaded since the jump do not catch
  up. A second jump replaces the record of the first. Chunks that were not loaded during an ordinary thaw still melt only
  once they load, at the live pace.
- Checked 2026-12-22 (G2.2.2.10, seed 42). Headless: at 1920,1920 the snow line lies ~150-200 blocks above the sea in winter and
  ~640-890 in summer (`runWeatherTool --snowAt` prints it per day); the summit at -1408,5248 (744 above the sea) never gets
  above -4.5 °C and keeps its snow. In game around -300,6900: no live snow on the meadow in a new world; a skipped winter
  covered the sampled chunks out to 11 away within 23 s; a cleared patch stayed bare after a reload and filled up after new
  snowfall; half-melted slope at -455,6905 (snow left in hollows and on flat ground, no straight edge); a world made by the
  version before loads. Cost, view 12: 35-65 us per tick (19-32 before); catching up after a jump: 2-3 ms per tick in all.
