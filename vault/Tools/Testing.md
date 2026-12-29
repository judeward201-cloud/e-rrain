---
tags: [tools]
updated: 2026-12-28
---
# Testing

## Unit tests
JUnit 5 in `src/test/java`; they cover `gen.core`, `gen.chunk` (headless column sampling) and `weather.core`, all without Minecraft.

Run them through the shared queue: `python tools\testq.py test <task>` ([[Test scheduler]]). Plain `gradlew <task>` still works, but doesn't share the PC with other sessions.

| Task | Runs | Time |
|---|---|---|
| `test` (also part of `gradlew build`) | everything except tests tagged `slow` | |
| `testCore` / `testChunk` / `testWeather` | one package (`testChunk` includes the slow ones) | |
| `testAll` (or `test --slow`) | everything; before a merge only when `testscope.ps1` says so, and once on `main` before an upload (`CLAUDE.md`, "Tests before a merge") | 12 min or more |

Slow (`@Tag("slow")`, 10-120 s each), for example `BorderSeamTest`, `BiomeMatchCheckerTest`, `BiomeEdgeStraightTest`, `RiverWallsTest`. Tag any new test over ~5 s.

| Test | Covers |
|---|---|
| `RegionPipelineTest` | same seed → same maps; finite heights ([[World generation pipeline]]) |
| `RiversTest`, `RiverWallsTest` | levels never rise, no water walls ([[Rivers and lakes]]) |
| `DrainageTest` | every land cell drains to the sea or the region edge, no cycles ([[World generation pipeline]]) |
| `LakeBalanceTest` | a basin is a lake only when inflow covers evaporation ([[Rivers and lakes]]) |
| `ParallelDeterminismTest` (slow) | regions built on 4 threads in another order are byte-identical |
| `OceanGeographyTest` | sea share and floor depths ([[Oceans]]) |
| `BorderSeamTest` | region borders match ([[Regions and borders]]) |
| `AtmosphereGridTest`, `AtmosphereGridCheckTest` | bounded cloud water, grid edges, time jumps, recentring ([[Weather engine]]) |
| `WeatherWorldTest`, `WeatherWorldCheckTest` | background grid feeding the active one |

Missing tests the spec asks for (climate calibration) are on the board (G5.5).

## Keeping slow tests fast (G5.4.21)
- **Building regions was most of the time** (50-90% of most chunk tests): every `new RiverScan.Source(seed, null)` starts with none. Take `RiverScan.Source.shared(seed)`: one source per seed for the whole test process, with its regions, plan tiles, coves and sea caves. It lets go of regions when memory runs short.
- **Make your own source** (`new RiverScan.Source(seed, null)`) when the test switches something (`Overhangs.ENABLED`, `Falls.STAIRS`, ...), builds regions in another order to compare them, or changes a map. `shared` goes by the value of every switch in `gen` when it is asked for, so a switch left on by another test gives another source; a switch changed afterwards does not.
- **Regions are not kept on disk for tests:** not tried, since building one costs only about a second since G5.2.6 and each process now builds it once.
- **Scan wide areas square by square, not row by row.** The samplers remember the coast, sea caves and overhangs of the last few hundred blocks; a row of 48,000 blocks forgets them before the next one. Call `prepareRivers` for a square, not for each column.
- **Classes are what workers share.** Keep one under 2 minutes; split it where the parts need different regions or seeds (`OverhangsAwayTest`).
- **A class that only draws or prints is a tool, not a test** (G5.4.24): `python tools\testq.py tool runBorderOverview` draws the region borders (`build/maps/border`); the checks are in `BorderSeamTest`.
- **`OverhangCaveTest` names cells where the `KEEP_LIPS` rule matters.** When the terrain there changes, it says so: take new cells from `python tools\testq.py tool runOverhangCaveScan --args="42 -8192 -8192 8191 8191"`.
- **Shrink a sample only with proof** (G5.4.26): switch the rule off in `src/main`, see the smaller test fail, put the code back. Then also run it with the rule on: `ForecastTest` with 2 seeds instead of 6 failed either way.
- **A big sample can check nothing.** `SlopeCoverTest` walked 1.2 million points, and rock from the old rule still passed its totals; it now also asks that no single column is bare without a crag where the far forest has leaves. Four of the five places of `OverhangsAwayTest` had no walls with or without the rule.
- **Fast and slow halves:** the fast suite keeps a quick check of each rule, the full one is `slow` (`FloodplainsTest`, `RiverIncisionTest`, `BanksCheckTest`, `ForecastTest`).
- **Known gap:** no test in `BanksTest` notices when fine detail stays on at lake shores (`lakeDetailFade` always 1), with 8 or the former 16 windows. A lake rim 2 blocks too high is noticed.
- To see where a test spends its time: Java's flight recorder (`-XX:StartFlightRecording=settings=profile`).

## How far a test run is
`powershell -ExecutionPolicy Bypass -File tools\progress.ps1 -Watch` shows the queue ([[Test scheduler]]) and then runs started with Gradle itself, in all worktrees (without `-Watch`: once). The points below are about the Gradle ones.
- Each test process writes `build\test-progress\<task>-<pid>.txt` through `TestProgress`, a JUnit listener. It only watches; if the file can't be written, the tests go on.
- Classes count by their usual time (`tools\test-times.tsv`); the time left is a guess. `-SaveTimes` refreshes that file from finished runs.
- A branch without `TestProgress` only shows as running, with no bar.
- **Workers of a Gradle run:** the number of test processes is worked out from free memory on every run. Before 2026-12-21 the configuration cache kept the number of an earlier run.

## Scoped checks
- `tools\testscope.ps1 [-Base main]`: which scopes a branch touches (core, chunk, weather, weather-game, client, data, build), from its changed files, and what each needs. The table is in `CLAUDE.md` ("Test scopes").
- `tools\check.ps1 -Scope auto|core|chunk|weather|all [-Seed n] [-Areas 'x0,z0,x1,z1,name',...] [-Layers height,flow] [-Crop x0,z0,x1,z1]`: runs the scope's unit tests and headless tools in one call, prints a short summary, full logs in `build\check\`. Maps go to `build\check\maps` (only the asked layers, cropped, at most 512 px).
- RiverScan in `check.ps1`: runs for `-Areas` with the `chunk` scope and also with `core` (region changes move rivers); with neither it says it did not run. No small relief unless `-Relief`. Regions are reused between runs until region code changes.
- GenTool flags for small maps: `--layers`, `--crop` (world blocks), `--maxPx`.

## In game
Test slots (`tools\testenv\testenv.ps1`, `testgame` MCP), see [[Test slots]]. Only when the scope needs it. Judge terrain from the ground too, not just from above.

- **Logs:** `testenv.ps1 log [-Client] [-Errors] [-Pattern regex] [-Lines n]` prints the end of this slot's server (or viewer) log and names the newest crash report. Use it instead of the MCP's `read_log` / `read_crash_report`: those need MCPFabric's dev tools, which are off in the test games.
- **`installToPrism`** leaves `earth_terrain-installed.txt` next to the mods folder (worktree and time). It refuses to replace a jar another worktree installed in the last 30 minutes (`-PforceInstall` overrides; `testenv.ps1 client` passes it, the slot already guards its instance), and fails if a running game still holds the old jar.

## Who tests what
The builder writes tests with each feature and names the scope in the hand-off; the `mod-checker` (Sonnet) runs that scope's checks plus its own and makes up to two fixes; the `mod-fixer` (Opus) takes over if that fails, and tests terrain batches directly. See `CLAUDE.md`.

## Gotchas
- **Don't pin a test to one spot** if it needs a lake or river: terrain changes move them. `SpotFinder` (gen/chunk, test code) scans for spots: water kinds by column (`atLeast(seed, RIVER_SHORE, n, min)`), lowland squares with a river (`lowRiverSquares`) and wide lakes (`wideLake`) from the region maps. It fails when it finds too few. Still fixed on purpose: `LakeBankTest`, whose rare shapes (river 8 below a lake, outlet over a region border) are found with `LakeSpots`.
- Usage measured 2026-12-08 from 14 checker/fixer runs: 120-480 tool calls and 15-83 M cached tokens each. Cost is calls × context size; context starts at ~50k tokens and reaches 170-345k. The big drivers were step-by-step game driving, 10-40 screenshots and full-size map PNGs per run, dozens of single river scans, and a fresh fixer re-reading everything.
- Gradle prints NeoForge setup noise on every run (even with `-q`): send it to a file, as `check.ps1` does, instead of into an agent's context.
- `check.ps1 -Layers`/`-Crop` take comma lists; PowerShell splits them into arrays, the script joins them back.

## History
- 2026-12-28: smaller samples (G5.4.26): one `SlopeCoverTest` instead of five classes, shorter weather runs, less region building in `RiverKinkTest` and `FloodplainsTest`, more tests tagged `slow`.
- 2026-12-23: `BanksCheckTest` (lowland), `StructureWaterTest` and `LakeDepthTest` (wide lake) find their spots by scanning (G1.9.12). New tools: `AreaPick` (ground of the riverscan areas, better lowland ones), `SeamCause` (why regions differ, [[Regions and borders]]).
- 2026-12-23: `BorderOverviewTest` became the tool `runBorderOverview` (about 110 s less in `testAll`), `OverhangCaveTest` notices a missing `KEEP_LIPS` rule (G5.4.24); `logs/` is no longer in git (G5.4.23).
- 2026-12-22: faster slow tests with the same checks (G5.4.21): the classes changed took 2207 s together before and 1299 s after sharing regions (1495 s in the full `testAll` with batch 46, on a much busier PC); the longest class went from 622 s to about 2 minutes (99-193 s for the `SlopeCover` parts while the PC was busy; the longest of them was split once more after that). `testAll`: 589 tests, 0 failed
- 2026-12-22: one queue for all worktrees, `tools\testq.py` ([[Test scheduler]]); `check.ps1` uses it.
- 2026-12-21: faster river tools (G5.4.6, with G5.4.15): RiverScan scans areas in parallel, regions kept between runs per compiled region code and settings (`RegionCache`), `--norelief` the default for riverscan.py, damscan.py and `check.ps1`, which also scans `-Areas` for a core scope. Results identical to `main`. Measured on a busy PC, so compare CPU time: riverscan.py (49 areas) 1313 s CPU on `main` -> 848 s with new regions -> 582 s with kept ones (wall 102 s and 70 s; on a quiet PC on 2026-12-18: 100 s -> 77 s -> 56 s). DamScan (3 areas, one JVM) 53 s CPU -> 52 s -> 21 s (wall 45 s -> 44 s -> 15 s): it gains only from kept regions; the full damscan.py was not timed.
- 2026-12-10: third test slot; slot 3 needs 7 GB free for a server and 10 GB for a viewer. Measured: an idle server takes ~3 GB, server + viewer ~11 GB of commit.
- 2026-12-10: `testenv.ps1 log` (G5.4.5); owner marker and in-use check in `installToPrism` (G5.4.1).
- 2026-12-08: slow tag, scoped test tasks, `testscope.ps1`, `check.ps1`, GenTool `--layers/--crop/--maxPx`; checker on Sonnet with two fix attempts (G5.4.4).
- 2026-12-10: `DrainageTest`, `LakeBalanceTest`, `ParallelDeterminismTest` (G5.5.1, .2, .4).
