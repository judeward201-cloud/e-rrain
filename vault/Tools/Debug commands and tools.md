---
tags: [tools]
updated: 2026-12-23
---
# Debug commands and tools

## In game (op level 2)
| Command | What it does |
|---|---|
| `/tc info` | Region and climate info at your position |
| `/tc map <layer>` | Writes a region layer as PNG to `<world>/earth_terrain/maps/` |
| `/tc region status` | Which regions are built, building or cached |
| `/tc structures <radius>` | Counts structure starts and how they sit in the ground, without making chunks; `/tc structures built <chunks>` makes them and measures the ground and caves round each ([[Structures]]) |
| `/tc weather` | The live weather at your position, with the nearest front and the nearest rain (kind, strength, distance, bearing: 0° = north, 90° = east) |
| `/tc weather wind <speed> <toward>` / `wind off` | Fixes the wind everywhere (m/s; degrees it blows toward, 90 = east), for ship and instrument tests |
| `/tc map weather <layer>` | Writes a weather layer as PNG (background grid files are `weather_bg_<layer>_*.png`). The message gives the map's centre (block x, z), blocks per pixel and width; north is up |
| `/tc season set <day>` | Jumps the season (day 0 = start of spring, 96-day year). Also takes `spring`, `summer`, `autumn` or `winter`: the middle of that season (days 12, 36, 60, 84) |

## Headless (no Minecraft)
- **GenTool**: `.\gradlew.bat runGenTool --args="--seed 42 --out maps/"` writes every region layer (height,
  before-erosion, carved, temperature, sun, wind, rain, flow, biomes, hand) and prints timings and calibration.
  `--world 200000` renders a big overview for [[Oceans]].
- **WeatherTool**: `.\gradlew.bat runWeatherTool --args="--seed 42 --days 6 --out maps/weather/"` runs the
  [[Weather engine]] and writes its layers once per day.
- **RiverScan**: `.\gradlew.bat runRiverScan --args="--seed 8675309 x0,z0,x1,z1,name"` counts water walls the way
  chunk filling would place them ([[Rivers and lakes]]). `--plandiag` shows plan river carve levels.
  `--norelief` leaves out the ledges of G1.9.7 (their risers count as ground walls): use it for river work, as `check.ps1`
  and `tools\riverscan.py` do. `--threads N` scans areas in parallel (output stays in order); `--regions DIR` keeps region files, in a folder
  named after the generator version, the compiled `gen.core`/`gen.region` classes and every changeable static setting of
  `gen.core` (`RegionCache`), so other code or flags never read stale ones. A new tuning static is picked up by itself. The 4
  newest folders per seed are kept.
  Standard areas: `gradlew riverScanClasspath` after each code change, then `python tools\riverscan.py <worktree> <name>
  <outdir> [--only low,sel]` (one JVM per seed; regions kept in `%LOCALAPPDATA%\earth-terrain-test\region-cache`,
  `SCAN_REGIONS=fresh` for fresh ones); `tools\damscan.py` takes the same arguments and shares the cache. Both run fewer
  JVMs when memory or processors are short (4 GB stays free, at least one runs), and default to `--norelief`; `--relief` for relief.
  Corners may be negative and in any order; a bad or missing area stops with one "RiverScan error" line. With `powershell -File tools\check.ps1` put `;` before an area that starts with a minus and between areas.
- **CaveOpenings**, **ChunkOrderScan** (test sources): cave openings, the water rule and chunk order in real blocks without the game ([[Underground]]).
- **OverhangPlaces** (test sources): is a kind of place left out of the overhangs ([[Chunk filling]]).
- **BorderScan** (test sources): checks seams at region borders ([[Regions and borders]]).

See also [[Testing]].
