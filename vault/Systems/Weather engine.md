---
status: done
tasks: [G2.1.1, G2.1.2, G2.1.3, G2.2]
code: [weather.core.AtmosphereGrid, weather.core.WeatherWorld, weather.core.WeatherGrids, weather.core.Season, weather.WeatherManager, weather.core.RegionClimateSource]
spec: ["Weather simulation, seasons and natural hazards"]
updated: 2026-12-29
---
# Weather engine

## What it does
A live atmosphere: clouds, rain, snow, wind and fog move across the world, lows form and drift, and seasons change
the climate through a 96-day year. Different places have different weather at the same time.

## How it works
- **Two grids** (`WeatherWorld`): an **active** grid of 32 × 32 cells of 256 blocks around each player (see "Several players"), inside a
  **background** grid of 32 × 32 cells of 1,024 blocks (~32 km). The background owns the lows and feeds the active
  grid's edges, so storms form out of sight and drift in.
- Each cell has two layers (surface and upper air). Anchored to the region [[Climate]] through `RegionClimateSource`.
- `WeatherManager` steps it every 2 s of game time on one background thread (0.7 ms of processor time for both grids without lows, 1.1 ms with 3 lows, 1.6-1.9 ms with 10). Live, not deterministic.
- **Seasons** (`Season`): day 0 = start of spring; land is warmest in mid-summer and coldest in mid-winter (1/8 year behind
  the sun), the sea another 1/8 year later, as summer ends; swing 3 + 8 × continentality °C on land. Year length: `weather.yearDays`
  in `config/earth_terrain-server.toml` (a world's `serverconfig` folder can override it) (default 96, read when the weather starts).
- **Monsoon:** each landmass gets a broad low in summer and high in winter (`MONSOON_HPA` 4 × continentality), so coasts get
  about 1-1.5 m/s more onshore wind in summer than in winter. `runWeatherTool --seasons 8` prints the seasons side by side.
- **Saving** (`WeatherSave`): `earth_terrain/weather.dat` in the world folder (gzip: season offset, centre, both grids, lows),
  written on the weather thread with every world save and on shutdown. On load the weather continues where it was saved, as
  a player turns up there; elsewhere, or when the file is broken (a warning in the log), it starts fresh.
- **Saving takes a copy first** (`WeatherSave.submit`): the weather thread copies the grids in memory, which counts as a step (`stepping()`), so
  `/weather` can't change lows or held weather halfway; the file is then written from the copy. Not copied on the server thread: a
  step may be running there, and the server must not wait for it.
- **Season offset** (G2.2.4): also in its own `earth_terrain/season_offset.txt`, written with every save. A good `weather.dat` decides (its grids
  belong to that day); when it is broken or gone, the offset comes from the small file, so the season stays. Deleting
  `weather.dat` therefore restarts the weather but not the season; delete both to restart both. Older worlds have no small file and load as before.
- Units: °C, g/kg, hPa, wind 1 ≈ 10 m/s.

## Talks to
- **Reads from** [[Climate]] / [[Regions and borders]] (needs 16 regions at start, ~11 s on the weather thread).
- **Feeds** [[Weather on the client]] (`WeatherSync` every 2 s), [[Weather instruments]], later [[Floods]] and hazards.

## State
- Works: both grids, seasons, sync, weather maps.
- Known problems (on the board, G2.1.4-G2.1.10): weather too steady day to day; heavy rain stuck on windward edges;
  fog almost never forms; lows can stack; `/tc weather` can wait on a slow step.
- `/tc weather` prints a "here" line blended from the nearest cells, as instruments and the client read it, then the
  raw grid cell (with its centre) below it (G2.4.5, 2026-12-09).
- `/tc weather` also names the nearest rain (G2.1.25): `NearestRain.find` takes the nearest cell centre with over 0.02
  precipitation (the maps' threshold) on the active grid, else on the background grid (the line then says so). "here"
  uses the blended value at the point. `/tc map weather` prints the map's centre and scale: 16 blocks per pixel and
  8,192 wide, background 64 and 32,768. The centre is the grid's, up to a few cells from the player.
- `/tc season set` takes a day or a season name (its middle, `Season.middle`, G2.1.23).
- Not done: season phase that varies over distance. What rain and thunder do in the game: [[Weather and the game]] (G2.2.5).

### Where the rain falls over a year (G2.1.30)
Over years the rain should follow the climate map, while the weather changes from day to day. Before 2026-12-29 it fell on the same cells year after year. Measured with the tool below:

| 2 years, seeds 42 / 777 / 8675309 | Background, before | after | Active grid, before | after |
|---|---|---|---|---|
| Rain that falls in the wrong cell for the climate | 54 / 53 / 44% | 31 / 32 / 33% | 57 / 52 / 27% | 22 / 29 / 39% |
| Cells with under a third of their share | 47 / 51 / 39% | 21 / 20 / 26% | 55 / 56 / 7% | 2 / 2 / 30% |
| Share of the rain in the wettest tenth of cells (climate: 20%) | 52 / 55 / 46% | 35 / 36 / 34% | 70 / 63 / 23% | 30 / 33 / 33% |
| Longest wet spell of any cell, hours | 853 / 4608 / 4608 | 110 / 400 / 142 | 2363 / 3334 / 979 | 153 / 102 / 97 |
| Longest dry spell, half of the cells, days | 41 / 30 / 16 | 12 / 7 / 8 | 41 / 30 / 10 | 7 / 8 / 13 |
| Time with rain | 10 / 18 / 21% | 13 / 20 / 18% | 9 / 10 / 29% | 17 / 16 / 14% |
| Mean precipitation | 0.062 / 0.080 / 0.146 | 0.074 / 0.104 / 0.124 | 0.050 / 0.052 / 0.211 | 0.099 / 0.100 / 0.082 |

Averaged over all six, mean precipitation went from 0.100 to 0.097 and time with rain from 16.1 to 16.2%; by climate rain 0 / 0.2 / 0.4 / 0.6 / 0.8 and up from 12 / 10 / 19 / 34 / 50% to 11 / 12 / 20 / 28 / 38%
(the wet end lost its cells that never dried). Hail 2.2 -> 1.9% and thunder 2.6 -> 2.3% of wet time; mean temperature and wind within 0.8 °C and 0.1 m/s. The active grid of 8675309 got worse: it lay on the old track of the lows, which rained on it everywhere.
Forecast (`ForecastSkill`, made-up places): hits 0.88 / 0.84 / 0.86 -> 0.96 / 0.86 / 0.83 for one, two and three days ahead. A step with 3 lows 1.02 -> 1.03 ms, with 10 lows 1.39 -> 1.59 ms (one run each, other jobs running).
**Rain on more days:** in those same made-up places some rain fell on 43% of days before and on 73% after (inland 47 -> 91%), as showers are shorter (about 9 -> 6 h) and come everywhere. If that feels too wet in the game: larger
`TROUGH_SIZE` or higher `TROUGH_FROM` gives fewer, longer spells.
Single places now get another total than before, which is the point of the change.

- **Causes.** (1) Every new low started at the cell with the strongest contrast, nearly always the same few, and none ever came in from outside, so the upwind part of the
  32 km saw no low in five years (seed 42: the whole northern sea stayed dry). (2) The steady wind climbs the same slopes and meets in the same basins all year. That rain is in the climate
  map already (moister air there), and the simulation lifted the air for it a second time: some cells were wet for the whole two years. The pattern belongs to the land: other random lows gave the
  same one (r 0.98), so did a grid moved by 5 km (0.97).
- **Lows** now form anywhere (likelier at contrasts, under the jet, over warm sea), and two in three come in over the upwind edge at any age (`lowFromOutside`). They steer by the upper wind of the whole
  background grid and live on up to 9 cells outside it (`LOW_MARGIN`).
- **The usual wind** (`refreshUsual`): the wind each place has in the season without weather. Slopes and converging air lift only by what blows beyond it.
- **Troughs** (`refreshTroughs`): areas of a few km with unsettled air (lift and cold air aloft) that wander at ~14 km a day and bring showers between the lows. From seed, place and day alone, so nothing is
  saved and all grids and forecasts agree. Outside lows and troughs the air is settled (`SETTLED` 0.05): slopes, converging wind and hot afternoons hardly make rain there.
- **Tool:** `YearRain` (test source): `gradlew runBiomeAudit -PauditMain=com.earthterrain.weather.core.YearRain --args="2 <name> 42,0,0 777,0,0"`, ~2.5 minutes a place for two years; report, table per cell and maps
  in `build/year-rain/<name>`. Delete `build/year-rain/climate-*.bin` after a change of the terrain.
- **Still off:** hot land gets about twice its share and cold sea about half, because warm air holds more water; very dry land (climate under 0.2) about twice; high cold ranges about 1.5 times.

### Several players (G2.1.29)
**State 2026-12-19:** the game runs `WeatherGrids` (unit tests and headless only, not yet seen with two players:
G2.1.29.4). `WeatherWorld` stays as the headless tools' and tests' single pair.

- **Who shares a grid:** players within 8 cells of each other (2 km) share one active grid; they part beyond 12 cells
  (3 km), so nobody flips back and forth. Active grids are grouped into background grids by the same rule on
  1,024-block cells (8 and 12 km). Each grid follows the middle of its members and moves when one of them is 8 cells
  from its centre, so everyone stays 7 or more cells from an edge.
- **Made:** a new grid copies the cells a neighbour of its size already has; an active grid takes the rest from its
  background (also wind, snow and soil). The first grid of a place starts from the climate, as before.
- **Merged:** when two groups meet, the grid nearest the meeting point stays.
- **Dropped:** an active grid with no players left goes on for `LINGER` (300 updates, ~10 minutes; not with more than 8
  grids), so a death or a Nether trip keeps its weather and snow. Whoever turns up on it takes it over.
- **Agreement:** every low belongs to the background that has it nearest its middle and is handed over as it moves; all
  backgrounds within 18 cells act under it. New lows form only in the background that owns the place. After each step,
  overlapping grids of one size are blended per cell, weighted by the distance to each grid's edge
  (`AtmosphereGrid.blend`): shared cells then read the same in all of them. Grids are aligned to their cells, so no
  resampling.
- **Cost:** at most one active and one background grid per player: ~0.6-0.8 ms a step (every 2 s, weather thread) each;
  8 players 4.5-8.8 ms on 2026-12-19, other jobs running (measured headless, `WeatherGridsTest.costPerPlayer`). With more than 8 active grids `stepEvery()`
  tells the manager to step all of them every 2nd, 3rd... update, so the total stays level; the sim allows 30 s steps.
- **Terrain:** `update(players, day, ready)` asks `ready` for one waiting place at a time (`RegionGate` has one target);
  the others keep stepping.
- **Saved:** `weather.dat` version 2: header, then count and grids of the backgrounds and of the actives. Grids come
  back as a player turns up on them; those nobody came back to are written again for 3 days. Version 1 files are read.
- **Clients** (G2.1.29.2): the same packets as now, each filled from the grid over that player, `activeAt(x, z)`, and its
  background. Clients need not know about grids.

- **Held and frozen weather** (`WeatherGrids.Hold`, `standStill`, G2.2.5.1): see [[Weather and the game]]; saved after the grids in `weather.dat`.
- **In the game** (`WeatherManager`, G2.1.29.2): every 2 s `WeatherGrids.advance(players, day, gate::ready)` follows the
  players and steps. Readings are taken by place: `activeNear` (player sync, `/tc weather`, maps), `at` (instruments),
  `view` (clouds and radar: the finest grid per node, only among the grids in reach), `SurfaceWeather.Snapshots` (ships,
  snow). A player whose terrain is still being made gets the nearest grid's edge value, as after a teleport before.
- **One player gets exactly the old weather:** `WeatherGridsTest.theGameGivesOnePlayerTheSameAsBefore` (walk, time jumps,
  storm, teleport with a wait; grids, clouds, radar, snow and wind equal bit for bit) and `anOldSaveGoesOnTheSame`.
  `runWeatherTool --players 0,0` writes the same maps and numbers as without `--players`; more places (`"0,0 20000,0"`)
  run more grids and show the first player's.
- Season colours (G2.1.29.3): one `Foliage.Field` over the cells of all active grids instead of one per grid; shared cells
  agree anyway, and a patch crosses from one grid to the next without a hole.
- `/tc weather` ends with the number of grids and how often they step.

### Test tools: fixed wind, and no player (G2.6.5)
- **`/tc weather wind <speed m/s> <toward °>`** (0 = blows to the north, 90 = to the east): the same wind at every place on the active grids and at
  every height, for ships, instruments, clouds and `/tc weather`. `/tc weather wind off` ends it; a restart too (it is not saved).
  The simulation keeps its own wind underneath (`AtmosphereGrid.fixWind` puts it aside, every step takes it back), so the weather goes on
  as it would have. Works with `doWeatherCycle false` as well. Ships still feel gusts; set the config's ship gusts to 0 for a steady push.
- **Without a player** the weather used to stand still. Now any `/tc weather ...` or `/weather` from the console with nobody in the overworld starts it around
  the command's place (the world's spawn, or `execute positioned x y z run ...`) and keeps it going (`WatchedPlace`) until a player comes into the
  overworld or the server stops. The first answer says to ask again: a new place needs its terrain regions first. A command over 2 km away moves it there.

### Fronts
`Fronts` (plain geometry, no state) gives each mature mid-latitude low a cold front trailing behind it on the equator side (direction -0.4h + r, 2.5 radii) and a warm front ahead (0.8h + 0.6r, 1.6 radii); h = the low's heading, r = h turned by the spin. They grow over the low's first ~0.5 day and shorten after day 2 (occlusion). Each sub-step `computeFronts()` fills `fLift` (cold: narrow 0.12-radius band, 9 °C lift; warm: broad 0.35-radius band, 5 °C), `fTemp` (warm sector +3, behind the cold front -4), `fInstab` (+5 on the cold front, so thunder and hail come in lines) and `fSquall` (gusts up to +50%, still under MAX_WIND). Lift at a low's core dropped to 0.4 x depth: rain falls on the fronts. What is the same for every cell of a low is worked out once (`Fronts.Shape`). Maps draw fronts on `pressure` and `overview` (blue triangles cold, red dots warm).

## Gotchas
- Checked 2026-12-19 (G2.1.29.4): one player teleported 20 km and back in game: grid follows once the ~25 regions under it are made (15-20 s each, 2 at a time, so a few minutes on a far fresh spot while `/tc weather` says "waiting n s for terrain regions"); different weather at the two places; save and restart load fine. The two-player case rests on the unit tests (no second viewer fitted in memory). Step time with one player is the same as main (2.0 vs 2.1 ms average, 3 runs each, `runWeatherTool --seed 42 --days 2`; run-to-run noise is 1.7-2.4 ms).
- Until 2026-12-10 the land followed the sun without a lag, so spring was exactly as warm as summer and autumn as cold as winter (G2.2.1). The [[Jet stream]] uses the same season factor: strongest in mid-winter.
- Edge cells use centred slopes and valley depth, reading the ground just outside the grid (`heightAt`). A one-sided slope saw only the uphill side of a ridge or valley: seed 42's west-edge cells by the warm coast (-4096, 1536) got orographic lift ~4.5 (cap 5) instead of ~0 and rained in 14-16% of 3-hour samples vs 2% when inside the grid; now 2-8% (G2.1.17).
- Test tools (G2.1.19): `/tc weather` lists the nearest front (`Fronts.nearest`: cold/warm, distance, bearing, its low's depth and motion, and the front effects in this cell). `/tc weather forward <hours>` (0-240) moves only the weather ahead (adds to `dayOffset`, like `/tc season set`); world time stays. The next `/tc weather` may say "updating" while the jump is stepped.
- Moving to new ground never blocks (G2.1.13): `RegionGate` asks the region generator for the regions under the grids' new area nearest first, at most 2 at a time, and the grids move only once all are ready; meanwhile the weather keeps stepping where it was and `/tc weather` says it is waiting. Asking for all ~25 background regions at once (32 km grid, 8 km regions) queued them ahead of the player's chunks: a 15,000-block teleport stalled the server ~57 s. Now (seed 42, 2026-12-09) one 4 s "Can't keep up" from chunk loading, and the weather had followed the player within ~30 s.
- The grid is only read on the server thread while no step runs (no data races). Keep it that way.
- Headless: `runWeatherTool` ([[Debug commands and tools]]). It prints per day: rain share and how much of it also rained the day before (stuck rain), strongest wind, dawn RH, centre cell vs its climate; `--jump <days>` tests a time jump.
- Temperature is advected as the **weather anomaly** (t minus climate minus the cell's own day/night swing). Advecting absolute t counted the climate's mean transport twice (a 31 °C tropical coast fell to 16 °C) and smeared midday land heat over the sea. The background coupling uses the same anomaly.
- Lows have a life cycle (deepen ~1 day, then fill), move at 12-25 blocks/s, and lift air only near their core (0.6 x radius); wide tails of several lows once lifted whole regions for days.
- **Lows steer by the upper wind, with momentum** (averaged over the whole background grid since G2.1.30, over their radius before; heading turns toward it over ~6 h). Steering by the wind of the low's own cell made it follow its own inflow: it rocked on a 1,024-block cell corner for days (seed 8675309: a low at 8180,-7160 for over a day) and the active grid stayed dry while the background rained in fixed cells. Lows within 0.4 radius of each other merge (they used to travel stacked). Checker diagnostic: print each low's position every 3 in-game hours; a low that keeps the same x,z to within ~50 blocks is trapped.
- **Moisture travels as its ratio to the climate's** (like temperature's anomaly), since 2026-12-11 (G2.1.24). As plain g/kg, cold highland air dried the land below it to ~0.3-0.8 x its normal humidity: in four places of seeds 42 and 12345 most seasons rained 0-1% of the time and some had no clouds at all, in normal play just as after `/tc weather forward`. Föhn also dried without a floor (now `FOEHN_DRY` 0.85 x normal), cold clouds never reached the rain threshold (now lower in cold air), and slope and convergence lift worked at 40% far from lows (`SETTLED`; 5% since G2.1.30, with troughs), so wet slopes don't rain without end. Now 0-17% (one stormy warm coast 27%) of cells rain at a moment, more where the climate is wetter.
- `runWeatherTool --jumps <days> [--at "x,z;x,z"] [--only 30] [--runs n]` prints that: rain, cloud, humidity compared to the climate, rain per climate band and the share of stuck cells, for 2 s steps, 30 s steps and 6 h / 24 h jumps. Run it after touching moisture, lift or rain.
- A time jump is stepped in 1-minute pieces, background and active grid in turn. Before, the active grid spent the whole jump under the lows of its last moment.
- **High cold ranges** (G2.1.28, 2026-12-12): frozen ground gave no evaporation and the climate humidity there (set at the mean temperature) was ~25% of what the air holds, so seed 12345 near -14000,5000 snowed under 1% of the time. Above `HIGH_FROM` (150 blocks, full from 300) frozen air is kept near `HIGH_COLD_RH` (0.8; 0.74 since G2.1.30, as more lows pass) and its clouds snow out more readily. Now 7-17% there (headless, two seasons); lowland snow unchanged. Very sensitive: 0.85 gave 58%.
- **Tropical lows have towers** (G2.1.27): no fronts, so near the core (0.7 radius) they add up to 7 instability (`TROPICAL_INSTAB`), which is left out of the hail test.
- **`/tc weather storm`** (G2.1.26): placed straight upwind, the low's inflow (its wind is the pressure slope turned 45°) blew against the wind it travels with: calm as it came, ~12 m/s only after it had passed, minutes late. It now starts 0.7 radius back and passes 0.45 radius beside the player on the side where its wind adds to its motion (`STORM_PASS`, `STORM_BEHIND`), and surface wind follows the pressure in 40 s (`WIND_LAG`, was 120 s). Headless (seed 12345, three places): 15-19 m/s from 1.5-4 min for 2-5 min, towers ~2.7 km. `runWeatherTool --storm <minutes> --x --z` traces it; add `--calm 1` to trace a place without a storm.
- Orographic and convergence lift are capped (5 and 4 °C); convection follows daytime heating over land and stays weak over water. Without this, windward slopes and warm lakes rained without end.
- Surface wind is capped at 24 m/s (`MAX_WIND`).
- The rain balance is sensitive: small lift changes swing the rain share between 1% and 50%. Re-run `runWeatherTool` at two seasons after touching lift terms.

- Checking fronts in game (2026-12-08): `time add` makes the weather sim catch up slowly (server "can't keep up"), and `tc weather` after a far `tp` reads stale/absent data for a few seconds; scan fronts with the headless `runWeatherTool` maps (overview draws them) rather than by teleporting. Active-grid rain at a moment is ~2-3x the background (6-29% vs 5-13%); mid-lat storm weeks read wet but plausible.
- Checked in game 2026-12-10 (seed 42): save-all writes weather.dat (~110 kB); a restart with -Keep logs "weather restored" with the same season day, front and pressure; junk in the file gives one warning and a fresh start; stop takes ~3 s. A test-slot server restart makes the `testgame` srv bridge reject its token: read the weather through the viewer with `send_chat` "/tc weather" and `get_recent_chat`.

## History
- 2026-12-29 rain moves about over the years: lows from outside, usual wind, troughs, tool `YearRain` (claude/moving-rain, G2.1.30)
- 2026-12-29 fronts cost a fifth (G2.1.18): a step's processor time, both grids (test class `StepCost`), was 1.6-2.1 ms with 3 lows, 2.2-2.8 with 6 and 2.8-3.9 with 10, over half of it
  in `computeFronts`; now 1.1, 1.3-1.5 and 1.6-1.9. So the checker's 2.5-3.5 ms and the builder's 1.41 ms were both right: it depends on how many lows are about. Same fronts to within 1e-9 (`FrontsTest`)
- 2026-12-23 season offset in its own file, fixed wind, weather without a player (feat/weather-leftovers, G2.2.4, G2.6.5)
- 2026-12-19 snow and season colours per place (feat/weather-players, G2.1.29.3); next: two players on a server (G2.1.29.4)
- 2026-12-19 the game runs `WeatherGrids`, every reading by place (feat/weather-players, G2.1.29.2)
- 2026-12-18 `WeatherGrids`: grids for several players, core only (feat/weather-players, G2.1.29.1)
- 2026-12-15 nearest rain in /tc weather, map centre and scale, season names (feat/season-names, G2.1.23, G2.1.25)
- 2026-12-09 /tc weather shows blended values and labels the raw cell (G2.4.5)
- 2026-12-08 fronts and storms (G2.1.3)
- 2026-12-08 checker: lows steer by the surrounding wind with momentum, merge when they meet
- 2026-12-08 tuning: anomaly advection, low life cycle, capped lift and wind, fog, parent anomalies once per step (G2.1.4/5/7/8/12)
- 2026-12-07 background grid (b618782)
- 2026-12-07 first slice: atmosphere grid, seasons, client sync (5472288)
- 2026-12-09 non-blocking recentre through RegionGate (feat/tp-stall, G2.1.13)
- 2026-12-09 /tc weather front line and /tc weather forward (feat/wx-tools, G2.1.19)
- 2026-12-09 centred edge slopes, edge rain fixed (feat/edge-rain, G2.1.17)
- 2026-12-10 `/tc weather storm` (feat/storm-tool, G2.1.22) puts a small, very deep low beside you: heavy rain, ~2 minutes of gale (15-17 m/s plus gusts) and the siren, for testing storm-only things.
- 2026-12-12 storm command passes beside you with gale and towers, tropical towers, snow on high cold ranges (feat/wx-storm, G2.1.26-28)
- 2026-12-11 air no longer dries out, jumps stepped in pieces, `--jumps` report (feat/dry-sky, G2.1.24)
