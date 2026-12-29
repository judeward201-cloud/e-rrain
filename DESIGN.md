# E-rrain design notes

Decisions that differ from `terrain-climate-mod-spec.md`, and why.

## Status

As of 2026-12-07 (generator version 5):

- **In:** milestones 1–4 (skeleton, terrain + climate, erosion + hydrology, biomes + chunk fill: a playable world);
  most of milestone 5 (continental drainage plan, solved river levels, irregular blended region borders, ocean
  geography); the first two slices of milestone 8 (active and background weather grids, seasons, client sync).
- **Being checked:** weather instruments (G2.4.1), biome matching (G1.4.3).
- **Known problems** (on the board, rivers first): big plan rivers follow the plan's 256-block grid and show as long
  straight lines down mountainsides; region rivers stop at the region's outer margin; lakes and region rivers use
  square cell ownership, not the warped border; river and lake drawing in `ColumnSampler` has grown by layered fixes;
  GameTests the spec asks for are missing.
- **Started:** underground (milestone 6): ores, caves, entrances, cave features, cave rivers and groundwater are built.
- **Not started:** floodplain and coastal features (7), weather
  systems, hazards and the Aeronautics bridge (rest of 8), floods (9), geological hazards (10), world-creation screen (11).

## Deviations

- **Mod id** is `earth_terrain` (the project's existing id), not the spec's placeholder `terraclimate`. The world preset is
  "E-rrain" (`earth_terrain:earth`) in the World Type list. Debug commands are `/tc ...` as in the spec.
- **Region files** (agreed with the user): `<world>/earth_terrain/regions/r.<rx>.<rz>.bin`. Header (uncompressed):
  magic `ETRG`, format version 2, generator version, seed hash, settings hash, cell size, inner cells, margin cells, map-name list. Body
  (Deflate, fast level): stats, then every map including the overlap margin and pre-erosion height. ~4 MB per region
  at 32 blocks/cell; loads in ~75 ms. A region is written only once finished (temp file + atomic move), so a file is
  either complete or absent. `RegionStore.GENERATOR_VERSION` must be bumped whenever generation output changes. A file with another seed, settings hash, generator version, layout or format version is refused: the error
  is logged and players get a chat message; the file is kept but not used, and a fresh copy is generated in memory
  (not saved). Throwing into worldgen instead hung the server (stronghold placement shares the failure). Up to 36
  regions are also held in memory.
- **Touching lakes share a level.** After lakes are found, 8-adjacent lake cells are levelled to the lowest surface
  (cells left above it stop being lake), so two basins never meet with a water wall. River water within one cell of a lake steps down from the lake level
  (1 block per 6 blocks) so outlets don't meet the lake at a wall.
- **Lake rims hold.** Lakes are drawn on blocks whose 4 surrounding cells include a lake cell; just outside that area
  the ground can dip below the lake (edge cells under 1.5 blocks deep are not lake cells; fine detail on steep rims).
  There the ground rises to a rim flush with the water, falling 1 block per block outside it
  (`ColumnSampler.lakeRimFloor`); river valleys shaped afterwards still cut through it. A river flowing into a lake
  cell is capped at the lake level at that node, and a river channel whose water is higher than a small lake it
  crosses covers it (a pool in the river) instead of the lake being a hole in the river.
- **No preview chunks.** A chunk whose region isn't ready waits for it instead of the 2 s timeout + preview path.
  A region now takes ~2.5–3 s headless (about half of it carving the plan rivers), so this wait can be noticeable
  when exploring fast; measure in game before deciding (G5.2.3).
- **Continental drainage plan** (milestone 5, `ContinentalPlan`): base height at 256 blocks/cell over 65,536-block
  tiles, Priority-Flood, and every river with ≥ 30 plan cells upstream (~1,500 segments per tile, ~60 ms per tile).
  Regions carve the plan rivers' valleys into their heightmap before erosion (flat floor, 1:4 sides), and chunk filling
  draws the plan rivers directly from the global segments (water level = terrain along the segment, never rising
  downstream within a segment). Because both are global, big rivers cross region borders at the same place.
  Deviation: the spec has regions hand rivers off to the plan at their edge; drawing the plan rivers in chunk filling
  was simpler and seamless by construction. Plan tiles drain off their own 65,536-block edges (no tile margin yet).
  Region-only rivers (from sources) still stop at the region's outer margin.
- **Region borders** (milestone 5): regions are built with an overlap margin and the chunk sampler cross-fades
  height/slope/temperature/rain across a border (sizes and the border warp: see "Irregular, seamless region borders").
  Big rivers cross borders through the continental plan. Region-only rivers still end at the region's outer margin,
  border cells of the margin drain off the edge, and climate/erosion can differ between neighbours inside the blend.
- **Ocean geography and big seas** (user request). The continent value is now
  0.55·continents + landAmount − 0.15 + 1.3·basins(u·0.12) (basins ≈ 70,000-block features), so the world has real
  oceans, continents and massive seas (~42% sea at defaults over 200,000 blocks) instead of scattered bays. The sea floor
  is a shelf (to about −40 m), continental slope (to −150), abyssal plain (to about −190), with mid-ocean ridges,
  underwater volcanoes and islands (see Volcanoes) and rare trenches (to about −290). This is shallower than the spec's −420 on purpose:
  the user finds the world tall enough. Deep ocean biome starts at −110 (spec: −200). Tune with
  `runGenTool --world 200000 [--basin --basinFreq --contDetail --seaBias]`.
- **Irregular, seamless region borders** (user request). Ownership and blend weights use a noise-warped position
  (up to 160 blocks, scale 1,400), so regions are irregular shapes fixed by the seed (generation order never
  matters). Blending widened to 320 blocks each side; margin 768 blocks. Biomes near a border are taken from either
  region in noise patches whose share follows the blend weight, so biomes interleave instead of meeting at a line.
  Not yet: lakes and region rivers still use square cell ownership.
- **Banks meet the water** (G1.5.5.10, user screenshots). River banks start flush with the water surface instead of
  two blocks above it, raised by the river's drop over ~2.5 blocks, and a dry column beside river or lake water is
  never below that water. Fine detail fades out where the ground nears a lake's level, easing out over 32 blocks from
  the lake's drawn area. Thin strips of flush land (up to 5 blocks) between a lake and same-level water are filled.
  Seed 8675309 lowlands: river edges 2+ blocks above the water 95.6% -> 2.6%; water above a bank: 0.
- **River paths follow the ground** (G1.5.5). Region river paths used to be the meander warp applied to straight
  cell-to-cell lines (up to ~58 blocks sideways, more than a 32-block cell), which pushed rivers up valley sides; water
  can't rise, so they cut slots far below the slope (15-18% of river columns more than 20 blocks below the smooth
  ground on seed 8675309). Now (`Rivers.valleyPath`): the warp is kept on flat ground and scaled to
  `STEEP_MEANDER` (0.45) on steep ground, node ends move to the lowest ground within `NODE_SNAP` (12) and the points
  between follow them, then move sideways together as one smooth bulge (up to `SIDE_SNAP`, 6) toward the lowest
  ground (moving each point on its own zigzagged the river). Rivers (region and plan) are
  no wider than their valley floor (`Rivers.valleyFloorHalfWidth`: where the ground rises 5 blocks above the floor).
  A river's level below sea level counts as 0 when it caps another river, and river pieces out in the sea neither
  draw nor shape the coast. Seed 8675309 mountains: deep river columns 17.5% -> ~6%, water 2+ blocks above its bank
  172 -> 2, max water step 10 -> 5. Not yet: plan rivers still follow the 256-block plan grid; D8 receivers still make
  long straight reaches on even slopes; separate streams near each other still share one bank profile, which lowers
  the ground between them on steep slopes.
- **Biomes match** (user request: no snow in dark forest; snow comes with spruce). Snow blocks appear only in snowy
  biomes (snowy plains/taiga, grove, snowy slopes, frozen/jagged peaks). Temperate forests and plains within two cells
  of a snowy biome become taiga (a spruce treeline belt). Hot biomes step down through a belt too: taiga within one
  cell of snow, forest within three, sparse jungle within five for jungle (hot > forest > taiga > snow, G1.4.4.3). Near region borders, if the blended regions' biomes are more
  than one temperature step apart (or extreme rain jumps like desert/jungle) anywhere in the 3x3 cells around a block,
  the block takes a biome in between (`Biomes.between`) that clashes with none of the biomes around it (a snowy one counts double, so snow meets spruce). The in-between band has no edge along the blend limit: blocks
  from the minority region always change, blocks of the majority region keep their own biome where a noise (coarse 230
  + fine 24 blocks) is above 3x the other regions' weight, so the band frays into patches at a wandering distance
  (kept blocks of opposite sides stay over 100 blocks apart). Frozen and jagged peaks count as snowy (class {0,3}) in
  the clash test. `BiomeMatchTest` checks no incompatible neighbours inside regions or across borders;
  `BiomeEdgeStraightTest` checks no straight biome edge of 40+ blocks near borders.
- **Custom biomes** (user request: vanilla blocks only, no new blocks). Ten `earth_terrain:` biomes generated by
  `tools/biomes/make_biomes.py` from a vanilla parent (same features, carvers and spawns, so feature order never clashes;
  same tags as the parent, plus/minus a few): alpine tundra (treeline, t < 0.33), temperate rainforest (temperate or
  cold, very wet, within 3,000 blocks of the sea), cold steppe (cold, arid/dry), boreal bog (cold, wet, flat, low),
  floodplain forest (temperate+, moist, flat, HAND < 4, near rivers), mediterranean scrub (warm, dry), cloud forest
  (warm/hot, very wet, high, steep), salt marsh (flat low warm shores, no swamp huts), kelp shelf (cool, 8-45 deep),
  coral shelf (hot, 2-20 deep). They differ by colours, temperature and E-rrain's own surface blocks (coarse dirt,
  podzol, moss, mud, packed mud, clay, gravel, sand). Enum ordinals are append-only (stored in region files).
- **Windward rain sign.** The spec writes windward slope = −(∇h · wind). With wind stored as the direction air moves
  *to*, air rises where ∇h · wind > 0, so the code uses +(∇h · wind). The gradient is also scaled by
  `ClimateModel.WINDWARD_SCALE` (0.4): unscaled, land rain q90 was ~0.96 against the 0.62 target.
- **Fixed normalisers** (needed for consistency across regions): `Terrain.MOUNTAIN_NORM = 0.62` (measured raw mountain
  maximum over a wide area is 0.65–0.70), `ClimateModel.WIND_GRADIENT_FULL = 0.2` (pressure gradient per 1,000 blocks
  that maps to wind speed 1; gives median speed ~0.3).
- **Warmer sun map.** The spec's sun base of 0.6 left ~70% of land below 0 °C on five test seeds (median land −5 °C),
  because the inland exaggeration and mountain height both pull cold. The base is now 0.86 (≈ +13 °C): frozen land
  7–39% by seed, median land 2–11 °C, range about −16 to +30 °C. `globalWarmth` still shifts it either way.
- **"Detail" in stage 1** is read as the same lowland fbm(u·9, v·9): ×9 on land, ×10 under the sea.
- **U-valley widening** treats a neighbour as "un-glaciated" if it is not cold *and* high-flow itself.
- **Surface band:** no 3D overhang noise and no powder snow yet; boulders and outcrops are a worldgen feature, not noise
  (G1.9.7). Snow blocks cover land with t < 0.2 above
  120 blocks where the slope is under a noisy 0.75–1.35 limit; vanilla's freeze feature adds snow layers and ice.
- **Ores** come from the biomes' feature lists at chunk generation, not lazily, so modded ores work. Their vanilla heights
  (-64 to 320) are stretched over -512 to 2,031 with the same amount per block of rock (`gen.underground`, see
  `vault/Systems/Underground.md`). 
- **Caves** are made when the chunk is generated, not lazily near players (user, 2026-12-10; the spec's section was
  rewritten to match). `TerrainChunkGenerator.applyCarvers` digs them from a noise field in world coordinates, so
  modded cave features and ores find the walls and C2ME needs no extra care.
- **Rock types** (G1.9.9): six rocks as one function of position that erosion,
  blocks and ores read, not a separate 2D map. Erosion's few passes are too weak to show hardness, so a wear step before
  them settles slopes at a steepness the rock can hold. Design: `vault/Systems/Rock types.md`.
- **Spawn point** uses vanilla's fallback search, so it can land on water.
- **Tectonic plates** (stage 0, G1.9.10, user request, not in the spec; design approved by the user 2026-12-17,
  plates of about 22 km). One seeded plate per cell of a coarse grid, with a drift and a slow spin. A border's type follows from how
  its two plates move against each other at that point: colliding, pulling apart or sliding. Nothing is simulated over
  time, and a point reads only the plates around it. `RangeField.at` takes its `Belt` from colliding borders, so
  mountains, foothills, strata and climate keep their code. Rifts, faults and crust hardness are computed but change
  nothing yet: G1.9.9 (rock types), G1.7.3 (coasts) and G4 (volcanoes, earthquakes) will read them. Land and sea stay
  on their own noise. Details and measurements: `vault/Systems/Tectonic plates.md`.
- **Volcanoes** (G4.1.1.1, shapes only) stand where the plates melt rock (behind a border where one plate dives, and along
  rifts), not where the spec's "seeded hotspot noise" would put them. No volcano
  list is stored per region: `Volcanoes.in` works it out from the seed. Details: `vault/Systems/Volcanoes.md`.
- **Volcanoes in the sea** (G4.1.1.2, user request). The spec only has volcanoes on land. They also grow on the deep sea floor, by
  the same process, at arcs, rifts and hotspots (a line of older and older ones along the plate's drift); the tallest are islands.
  They replace the noise seamounts. Hotspots only work under the sea.
- **Oxbow lakes come from the river's bends, not from noise** (G1.7.1): the spec picks spots with noise. By the user's rule landmarks come out of the simulation, so each big river wanders from its course of today until loops are cut off; those loops are the lakes (vault "Floodplains"). The flood-zone id map is not saved yet: nothing uses it before runtime floods (G3).
- **Flood water is a block of its own** (G3.1.3). The spec records the positions a flood writes in a bitmask per section; here the
  block itself (`earth_terrain:flood_water`) says so, so nothing extra is saved and nothing can get out of step. Slabs and fences are not waterlogged yet.
- **Floods** (G3.1.2, simulation core only): the full shallow-water equations instead of the spec's "virtual pipes", because those leave out the momentum of the water and so get dam breaks and speeds in gaps wrong. Details: `vault/Systems/Floods.md`.

- **Earthquakes** (G4.2.1, core only) start on the borders of the plates, not on "seeded fault lines", and the faults are worked out from the seed when asked for instead
  of being stored as polylines. Shaking is measured from the stretch of fault that breaks, not from the epicentre: a strong quake breaks kilometres. Details: `vault/Systems/Earthquakes.md`.
- **Instability map** (G4.3.1) is worked out from the finished region maps when needed, not saved with the region: it takes about a second, and region files stay as they are.
  It is a real factor of safety (friction, roots, water, push) instead of the spec's separate terms. Details: `vault/Systems/Landslides.md`.

## Calibration (seeds 42, 8675309, 12345, 7 x regions 0,0 and 2,-1, defaults, generator version 11, checked 2026-12-10)

| | q10 | q50 | q90 | q98 |
| --- | --- | --- | --- | --- |
| Land rain, target | 0.15 | 0.37 | 0.62 | 0.86 |
| Land rain, raw (main at version 10), per seed | 0.19-0.22 | 0.35-0.39 | 0.70-0.89 | 1.16-1.20 (the clamp) |
| Land rain, now, per seed | 0.14-0.17 | 0.33-0.38 | 0.58-0.68 | 0.78-0.92 |

`ClimateModel.calibrate` maps the raw rain to these: 1.25x drier below 0.4, a soft limit above it. The order of places
never changes. Sources fall 4-16% and mouths move by a few; lake cells +1-4%. Desert grows from about 1% to 2-5% of land
(seed 12345: 0.5% -> 3.5%), savanna goes 12.8 -> 10.2% (seed 42), temperate rainforest roughly halves (4-6% -> 1.5-3.5%),
jungle and dark forest lose about half, no biome vanishes except tiny ones (mangrove swamp, boreal bog, under 0.1%).
River scans (13 areas of 500x500, 3 seeds): water, steps >= 2 and >= 3 unchanged within noise, walls >= 5 fewer,
no water above a bank. `ClimateCalibrationTest` guards the quantiles.
Temperature is stored 0..1 and shown as C = t * 50 - 15 (so the test's -0.02 / 0.42 / 0.87 are -16 / 6 / 28 C). Land q01 is
-14 to -21 C, median 4-9 C, q99 30-32 C (extremes: -43 C on a peak, +35 C): "about -20 to +30" holds for q01..q99. Temperature
did not change with the calibration (only through small terrain shifts). Region time (~2.5-3 s, half of it plan carving) is inside the spec's 5 s.

## Tools

- `gradlew runGenTool --args="--seed 42 --out maps/ [--rx 0 --rz 0 --landAmount 0.3 ...]"` writes every layer as PNG
  and prints timings and calibration stats.
- In game: `/tc info`, `/tc map <layer>` (PNG under `<world>/earth_terrain/maps/`), `/tc region status`.

## Weather (milestone 8, first slice)

- `weather.core` (pure Java): `AtmosphereGrid` — one active grid of 32 × 32 cells of 256 blocks, two layers, centred on
  the players' mean position (scrolls when they move a quarter of the grid). Drivers 1-9 of the spec in simplified form;
  lows spawn on temperature contrast or warm sea (tropical above 26 °C) and drift with the upper wind. Units: °C, g/kg,
  hPa, wind 1 ≈ 10 m/s. Steps every 2 s of game time on one background thread (~0.4 ms). Live, not deterministic.
- Seasons: 96-day year, day 0 = start of spring, oceans lag 1/8 year; swing 3 + 8 × continentality °C on land.
- Client: the player's cell is synced every 2 s (`WeatherSync`); the client overrides vanilla's rain and thunder levels
  every tick (rain/snow particles, sound, sky darkening) and adds fog (valley/sea fog, blizzards).
- Background grid (`WeatherWorld`): 32 × 32 cells of 1,024 blocks (~32 km) around the active grid, same physics.
  It owns the lows (the active grid only reads them) and feeds the active grid: temperature and humidity as
  anomalies from each grid's own climate, plus cloud and upper air, relaxed in ~5-15 min over the 3 edge cells and
  ~1 day inside. Needs 16 regions at start (~11 s headless, on the weather thread); step ~0.75 ms for both grids.
- Not done yet: per-player grids (players far apart share one grid); saving weather
  state (it restarts from the climate); custom cloud layer, slanted rain, hail/freezing-rain visuals;
  explicit front tracking and highs; valley channelling; instruments, forecast, hazards, time-lapse, Aeronautics.
- Headless: `gradlew runWeatherTool --args="--seed 42 --days 6 --out maps/weather/"`. In game: `/tc weather`,
  `/tc map weather <layer>`, `/tc season set <day>`.
