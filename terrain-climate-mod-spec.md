# Terrain, Climate and Flood Mod — Claude Code Spec

Dec 6, 2026

## How to use this spec

Build a NeoForge 1.21.1 mod that generates huge, realistic terrain (mountains up to ~1,900 blocks, connected river systems, glaciers, lakes, believable climate and biomes) and runs a live weather and flood system on top of it, designed to be played alongside Create Aeronautics. This document is the full brief: read all of it before writing code.

The generation algorithm has already been prototyped as an interactive JavaScript sim ("Seed Climate and River Sim"). The formulas and constants below come from that prototype and have been tuned against real outputs. Treat them as the starting point, not as fixed truth: port them faithfully first, then tune in-game.

### How Claude Code should work on this

1. **Work in milestones** (listed at the end). Finish, test and commit each one before starting the next. Each milestone must leave the mod buildable and loadable.
2. **Keep the generation pipeline pure Java with no Minecraft imports.** Put it in its own package (e.g. `gen.core`) that works on plain arrays. This lets it be unit-tested, run headless, profiled, and exported to PNG without launching the game.
3. **Determinism is a hard rule.** Every result must depend only on the world seed and coordinates, never on generation order, thread timing, or which chunk loaded first. Use seeded hash functions and position-based noise, never shared `Random` instances across threads.
4. **Measure before optimising.** Add timing to every pipeline stage from day one. Don't move anything to native code or GPU unless profiling shows a real need.
5. **Ask before big irreversible choices**: save-file formats, the world height range, public API shapes, anything that would break existing worlds.
6. **Write a short `DESIGN.md`** in the repo as you go, recording decisions that differ from this spec and why.
7. **Don't invent features** beyond this spec. If something is ambiguous, pick the simplest reading, note it in `DESIGN.md`, and move on.

### Glossary

- **Block**: one Minecraft block (1 m).
- **Cell**: one pixel of a generation map. Cell size is configurable (default 32 blocks; 16 or 8 for finer maps).
- **Region**: a square area of the world whose maps are generated and saved together (default 8,192 blocks).
- **Sea level**: Minecraft Y 63. In this spec, "height" means blocks above sea level (Y = height + 63) unless stated otherwise.
- **t (temperature)**: internal 0–1-ish scale. °C ≈ t × 50 − 15 (so t 0.2 ≈ −5 °C, t 0.6 ≈ 15 °C, t 0.9 ≈ 30 °C).
- **Rain**: internal 0–1.2 scale, not millimetres.

## Goal, platform and dependencies

The mod replaces Overworld generation with a physically motivated pipeline (terrain → oceans → climate → erosion → rivers and lakes → biomes) and adds runtime weather, floods, volcanoes and earthquakes that use the same maps.

### Platform

| Item | Version / choice |
| --- | --- |
| Minecraft | 1.21.1 (required: Create Aeronautics only exists for 1.21.1) |
| Loader | NeoForge 21.1.x |
| Java | 21 |
| Build | Gradle with NeoForge ModDevGradle (or NeoGradle), Parchment mappings |
| Mod id | `terraclimate` (placeholder, ask before release) |

### Must work alongside

- **Create** and **Create Aeronautics** (physics via **Create: Sable**). Airships are a core use case: they fly over huge terrain and should be pushed by wind and storms.
- **Distant Horizons** (or Voxy) for seeing far-off mountains.
- **C2ME** (NeoForge 1.21.1 build is alpha) for parallel chunk generation. Our generator must be thread-safe so C2ME can run it in parallel.
- **Distant Horizons surface** (user, 2026-12-09): DH must get the real surface height and top block from the region maps (not a guess from vanilla noise), so far-off terrain matches what is generated up close.
- **Biome slots for other mods** (user, 2026-12-09): mods that add their own biomes (for example Create: Deep seas / abyss biomes) need places to appear. Reserve climate/depth niches (for example deep ocean trenches, cave biomes) that another mod's biome can fill through a tag or config, without breaking the neighbour rule.

No hard dependencies except NeoForge. Aeronautics/Sable integration is a soft dependency loaded only when present.

### World height

Vanilla allows a dimension height of up to 4,064 blocks, with min\_y + height − 1 ≤ 2031. Use a custom dimension type with **min\_y −512, height 2,544 (top Y 2,031)** as the default, giving ~1,968 blocks above sea level for peaks and 575 blocks below sea level for ocean floors and underground. Make min\_y/height configurable at world creation only, and ask before changing the default. Ocean floors bottom out around −420 below sea level.

### Explicitly out of scope

- Cubic chunks. Single-block deep sections and caves in separate levels (below) make them unnecessary. Keep the code structured so a cubic-chunks backend (e.g. Better Cubic Chunks or Chunks3) could be added later, but don't build it.
- Native (Rust/C++) or GPU code. Pure Java first; revisit only if profiling demands it.
- Live erosion during normal play. All large-scale shaping happens once, at generation. Only flood, landslide, earthquake and volcano events change terrain or player builds during play, and only locally.

## Architecture and region system

Generation happens in two layers: **region maps** (2D, coarse, computed once per region in the background and saved) and **chunk filling** (3D blocks, computed per chunk from the region maps).

### Code layout

- `gen.core`: pure Java, no Minecraft imports. Noise, the region pipeline (terrain, climate, erosion, hydrology, biomes, floodplain features), plain `float[]`/`int[]` maps. Fully unit-testable.
- `gen.region`: region scheduling, background workers, disk cache, the continental drainage plan.
- `gen.chunk`: the custom `ChunkGenerator` and `BiomeSource`, the surface band, deep stone. `gen.underground`: caves and ores.
- `weather`: the runtime climate state, storms, wind, Aeronautics bridge.
- `flood`: the 2D shallow-water flood sim and block writer.
- `events`: volcanoes, earthquakes.
- `debug`: commands, map export, overlays.

### Data flow

1. **Continental plan** (very coarse, e.g. 256 blocks/cell over 64k × 64k blocks): base elevation and the major drainage network. This fixes where big rivers cross region borders.
2. **Region pipeline** (per 8,192-block region at 32 blocks/cell by default, configurable 16 or 8): terrain → oceans → climate → erosion loop → rivers/lakes → floodplain features → biomes → flood-risk maps. Runs once, on a background thread, and the result is saved.
3. **Chunk generation** reads the saved region maps (bilinear sampling plus fine noise) to place blocks.
4. **Runtime systems** (weather, floods, events) read the same maps.

### Region scheduling

- Generate a region's maps **before** any chunk in it is needed. Keep a priority queue of regions: the player's current region, its 8 neighbours, then regions ahead of fast-moving players and airships (use velocity × lookahead time, e.g. 60 s).
- Use a fixed-size worker pool (default: cores − 2, min 1). Never block the server thread on region work except as a last resort.
- **If a chunk is requested before its region is ready:** wait for it with a timeout (default 2 s). After that, generate the chunk from a deterministic **preview** (the continental plan plus base noise, no erosion) and log a warning. Preview chunks must be marked so they can be avoided. Never mix eroded and preview terrain in one region on disk: a region is either finished or not started.
- Neighbouring regions are generated with an **overlap margin** (default 512 blocks) so erosion and rivers near the border behave correctly. Inside the margin, results are blended toward the already-saved neighbour so borders are seamless. Big rivers must cross borders at the points fixed by the continental plan.

### Saving

- Save each finished region under `<world>/terraclimate/regions/r.<rx>.<rz>.bin`, compressed (e.g. Zstd or Deflate), with a header: format version, seed hash, generator settings hash, cell size, map list.
- Maps to save: final height, pre-erosion height (debug only, optional), water depth/lake mask, river mask, flow accumulation, flow receiver, sea-level temperature, rain, wind (u, v), pressure, sun, biome ids, slope, height-above-nearest-drainage (HAND), floodplain-feature masks, flood-zone ids.
- If the settings hash doesn't match, refuse to load and tell the player rather than silently regenerating (this would create seams).

## Generation pipeline: terrain, oceans and climate

All noise is seeded 2D simplex noise built from the world seed (one independent noise per purpose: continents, mountain mask, ridges/detail, domain warp, rock variation, sun map, pressure noise). Coordinates below use u, v = world X, Z ÷ 8,192 (so 1.0 = 8,192 blocks). fbm = fractal sum with lacunarity ~2.03 and gain 0.5; ridged = ridged multifractal (1 − |n|)² with weight feedback w = clamp(n × 1.6), lacunarity 2.05.

### Stage 1: base terrain (the heightmap)

**Stage 0: simple tectonic plate map** (user, 2026-12-09; confirmed 2026-12-17: keep it simple and build it early; short design agreed with the user first). Before Stage 1, a seeded plate layout: plate centres on a coarse grid, each plate with a motion direction, and each border labelled colliding, pulling apart or sliding. This is **not** a time-stepped simulation: it must stay deterministic and local so any region can be built alone, in any order. From it, make smooth fields for **uplift** (ranges and plateaus along colliding borders, rifts and basins where plates pull apart), **rock type** (step 8) and **fold direction** (strata, see Surface materials). (Super regions, G1.8, were dropped by the user on 2026-12-17.) Stage 1 then uses these fields instead of pure noise for where ranges go.

It's fine for this to be "a bit funky": later stages fix it.

1. **Domain warp:** wx = u + 0.22·fbm(u·2, v·2, 3 oct), same for wy with an offset.
2. **Continents:** c = fbm(wx·1.4, wy·1.4, 5 oct) + landAmount (default 0.2). c < 0 is ocean.
3. **Mountain mask:** mm = smoothstep(0, 0.4, fbm(wx·1.1, wy·1.1, 4) + 0.12) × smoothstep(−0.02, 0.18, c), so mountains only rise on land.
4. **Base height:** c < 0 → c × 420 (ocean floor); otherwise c × 150. Add lowland detail fbm(u·9, v·9) × 9 (× 10 under the sea), plus mm × detail × 45, plus mm × ridged(u·26, v·26, 3) × 70 for rocky texture.
5. **Ranges:** broad = smoothstep(−0.35, 0.55, fbm(wx·2.2, wy·2.2, 4)); rg = ridged(wx·2.6, wy·2.6, 6)^peakSharpness (default 1.9). mountain = mm × (0.18·broad + 0.82·rg·(0.55 + 0.45·broad)).
6. Normalise the mountain term so the region's maximum equals **maxMountainHeight** (default 1,500, range 300–1,900) and add it. For the infinite world, normalise against a fixed expected maximum instead of the per-region max, so heights are consistent across regions.
7. Add one extra octave of detail per halving of cell size below 32 blocks.
8. **Rock strength map:** tv = 0.7 + 0.6 × (0.5 + 0.5·noise(u·40, v·40)). This varies the stable slope angle so cliffs aren't uniform.

Additions (user, 2026-12-09):

9. **Longer, wider ranges:** mountain ranges should read as long chains (hundreds of km is fine at large scale) with foothills that rise gradually over tens of km, not short blobs. Stretch the range noise along a direction (later from Stage 0), and widen the broad uplift around the ridges.
10. **Hills:** a separate hill term (rolling relief 20–120 blocks) for land between plains and mountains, not only hill biomes.
11. **Ground levels:** plateaus and broad steps (escarpments) so lowlands sit at several distinct levels, not one smooth slope from coast to peak.
12. ~~**Land below sea level:** inland basins below height 0, not connected to the sea.~~ Dropped (user, 2026-12-13): no land below sea level; every place below height 0 is sea, as before.
13. **Less visible undulation on mountains:** the slope-scaled detail noise makes regular waves on big slopes. Keep detail, but break up its regularity (warp, mix scales) so it doesn't read as ripples.
14. **Rock types:** extend step 8 to a rock-type map (for example hard igneous / metamorphic, medium limestone, soft sandstone/shale, volcanic). Hardness drives erosion rate, cliff steepness and coast shape; type also changes ore amounts. Blocks stay vanilla stones.
15. **Landmarks come from the simulation** (user, 2026-12-17): canyons, mesas, fjords, volcano cones, waterfalls, sea cliffs and deltas must be possible results of uplift, rock hardness, erosion, ice and sediment, and are never placed as ready-made features.

### Stage 2: oceans

Oceans are where height ≤ 0. (The 2026-12-09 idea of closed basins below 0 being land or lakes was dropped by the user on 2026-12-13.) A water mask is computed at coarse climate resolution: a coarse cell is water if more than half its fine cells are ocean, or (from the second erosion pass on) a large lake. Oceans and lakes drive temperature moderation, moisture and storms.

### Stage 3: climate

Climate is large-scale, so compute it on a **coarse grid** (at most 128 × 128 per region, about 64 blocks/cell), then upsample bilinearly to the region grid. There is **no latitude**: every seed gets its own climate layout.

1. **Sun map:** sun = clamp(0.6 + globalWarmth + 1.15·fbm(x/sunZoneSize, z/sunZoneSize, 3), −0.15, 1.0), with x, z in blocks. sunZoneSize defaults to 12,000 (range 3,000–40,000); globalWarmth defaults to 0 (range ±0.4). This stands in for how much sunlight a place gets.
2. **Distance from water:** a chamfer distance transform (two passes, costs 1 and √2) from the water mask, converted to blocks. continentality = smoothstep(0, 2,500 blocks, distance).
3. **Sea-level temperature:** tsl = sun + (sun − 0.55) · oceanModeration · (continentality − 0.35) · 0.9. Coasts follow the sun map; interiors exaggerate it (hotter under strong sun, colder under weak). oceanModeration defaults to 0.6.
4. **Pressure → wind → heat transport, 3 rounds:**
   1. Raw pressure = −(tsl − 0.55) × (0.7 over water, 1.3 over land) + 0.12 × a slow pressure noise (scale sunZoneSize × 0.6). Land reacts more strongly than sea, which gives monsoon-like systems. Box-blur it with a radius of ~1,500 blocks, 2 passes.
   2. Wind = the pressure gradient (high → low), rotated by the **Coriolis angle** (default 45°, range 0–85°) over water and 0.6 × that angle over land (friction). The seed picks the rotation direction ("deflect right" or "deflect left"), with a config override. Store a unit direction and a speed normalised to 0–1.
   3. **Heat transport:** tsl = (1 − a)·tsl + a · tsl sampled upwind at a distance of 1,500 × (0.4 + speed) blocks. a = windCarriesHeat, default 0.4.
5. **Rain (moisture transport):** semi-Lagrangian iteration with step 1.5 coarse cells, repeated about 1.15 × grid size ÷ step + 6 times. Each cell samples moisture m from upwind (0.75 outside the grid):
   - Over water: m moves 25% toward a target of 0.5 + 0.5·clamp(tsl), so warm seas give wetter air. Rain over water = m × 0.012.
   - Over land: uplift = max(0, h − h\_upwind) ÷ step length in blocks. Rain fraction r = min(0.6, 0.014·(step/64) + uplift·0.9). Rain = m × r; m loses that, then recovers by (1 − m) × 0.004·(step/64) (plant recycling).
   - Blur the rain field lightly, then scale: rainBase = 0.03 + 1.9·√(raw × 3 × oceanHumidity) (humidity default 1, range 0.1–2).
   - At full resolution, multiply land rain by (1 + 0.9 × windward slope), where windward slope = −(∇h · wind), clamped to \[−1, 1\], and clamp the result to \[0.02, 1.2\]. This puts rain shadows on the correct side of each local ridge.
6. **Temperature with height:** t = tsl − max(h, 0)/1,000 × lapseRate (default 0.65, range 0.3–1.2), which is about 32 °C cooler per 1,000 blocks.
7. **Large lakes** found in an erosion pass count as water in the next pass's climate (moderation and moisture).

Calibrated output (8,192-block region, defaults): land rain quantiles q10 ≈ 0.15, median ≈ 0.37, q90 ≈ 0.62, q98 ≈ 0.86. Land temperature typically spans −30 °C (peaks) to +30 °C. Use these as regression-test targets.

## Erosion loop, rivers, lakes and floodplains

Erosion runs **once per region at generation**, as a loop of 3–5 passes (default 4) inside one background job. Each pass changes the terrain, which changes drainage and climate, so the next pass sees the result. One pass gives faint scratches; four give connected valley systems.

### One pass, in order

1. **Rockfall (thermal erosion), 10 sub-iterations.** For each land cell, find the steepest of its 8 neighbours (diagonal distances × √2). If the drop per unit distance exceeds talus = 1.15 × rockStrength × cellSize × tv, move (excess × distance × 0.4) of height from the cell to that neighbour. rockStrength defaults to 0.9 (range 0.6–1.6; lower = softer, grassier slopes). This turns spikes into pyramid peaks.
2. **Climate:** stage 3 on the current terrain.
3. **Drainage (Priority-Flood):** seed a min-heap with all ocean cells and all region-border cells. Pop the lowest; for each unvisited 8-neighbour, filled = max(h, filled\_current + 0.01 × distance) and push it. The pop order is a topological order from downstream to upstream. Then give each land cell a **receiver**: the neighbour with the steepest drop in *filled* height. Depressions are routed through their spill points automatically.
4. **Flow accumulation:** flow = rain × (cellSize/32)² for land cells, summed downstream in reverse pop order.
5. **Sediment infill:** for land cells where filled > h (depressions), raise h by 40% of the gap (8% where t < 0.3, so cold basins survive as tarns).
6. **River incision (implicit stream power):** process cells in pop order (downstream first). F = K × √flow ÷ (distance-in-cells × cellSize/32); h = max(0.5, (h + F·h\_receiver) ÷ (1 + F)). Skip cells not higher than their receiver. K = riverCarving, default 0.04 (range 0–0.12). The implicit form is unconditionally stable.
7. **Glacial erosion** (where t < 0.32): cold = min(1, (0.32 − t)/0.25). Erosion e = glacier × cold × 10 × flow^0.3 × min(1, slope + 0.12), capped at 60 blocks per pass and capped so the cell goes no lower than h\_receiver − 14 × glacier × cold. That cap allows **over-deepening**: hollows below the outlet that become tarns and glacial lakes. Then **widen to a U-shape**: for glaciated cells with flow ≥ 3·(cell/32)², pull higher un-glaciated 4-neighbours down by 25% × glacier of the difference. glacier defaults to 0.6 (range 0–1). (user, 2026-12-09): in game, glacial carving can look like a sphere brush scooped out the hillside. Carving should follow ice flow: long troughs with smooth walls, cirques at valley heads with arêtes between them, not round scoops.
8. **Hillslope diffusion:** h += D × (mean of 4 neighbours − h) on land, with D = min(0.25, 0.12 × (32/cellSize)²).
9. Record lake cells (filled − h > 3 blocks) for the next pass's climate.

After the last pass, run 4 more rockfall iterations (24 if passes = 0), then recompute climate, drainage and flow on the final terrain.

### Sources and rivers

- Split the region into squares of **sourceSpacing** blocks (default 288, range 128–768). In each square, pick the land cell (h > 80, not in a lake) with the best score = √rain × (1.4 if t < 0.25, for snowmelt) × smoothstep(80, 700, h). Place a source if score ≥ **sourceThreshold** (default 0.4).
- From each source, follow receivers downhill, marking river cells, until reaching the ocean, the region edge (hand off to the continental plan) or an existing river (merge).
- River width in blocks = min(120, 4 + 3√flow). A river also gets the River biome where flow ≥ 7.
- Stats from the prototype at defaults: ~120–200 sources and 20–45 river mouths per 8,192-block region.

### Lakes

Depression cells with filled − h > 1.5 blocks are lake candidates. Group them into basins (4-connected). A basin holds a lake only if its peak inflow ≥ cells × (cell/32)² × lakeEvaporation × coldFactor, where coldFactor = clamp(t + 0.3, 0.15, 1) (cold lakes evaporate less) and lakeEvaporation defaults to 0.4. Lake surface = the basin's spill height. Rivers leave over the lowest rim.

### Height above nearest drainage (HAND)

For every land cell, follow receivers to the first river cell; HAND = h − that river's water surface. Save it. It is the basis of all flood zones: a river rise of N blocks can reach connected cells with HAND < N.

### Floodplain and coastal features (generated, not simulated)

All deterministic from the maps; place them as surface blocks during chunk filling.

- **Natural levees:** a low silt ridge (1–3 blocks; mud, packed mud, dirt, sand) along both banks of lowland rivers (slope < 0.05, flow above a threshold), 1–3 river-widths wide.
- **Backswamps:** low, wet ground just behind levees (HAND 0–2, beyond the levee). They favour the Swamp biome and hold standing water.
- **Oxbow lakes:** in wide, flat floodplains, place crescent-shaped lakes beside meandering reaches (use noise to pick spots; keep them off the active channel).
- **Gravel bars:** sand and gravel islands in wide rivers where the slope drops.
- **Crevasse splays:** occasional fan-shaped sand deposits through a gap in a levee.
- **Choke points:** find places where valley width (the count of cells with HAND < 6 across the flow direction) drops by more than half within a short distance downstream of a wide, flat basin. Mark the upstream basin as a **backwater flood zone**.
- **Storm surge zones:** coastal land with height < 6 blocks, weighted higher in bays that face the dominant storm direction (concave coastlines funnel surge).
- **Salt marshes and mudflats:** sheltered estuaries and bays with low slope and height < 3.
- **Storm berms and washover fans:** sand ridges on exposed beaches, and sand fans behind low barrier beaches.
- **Coast types** (user, 2026-12-09): chosen from rock type, slope and wave exposure: cliffs and rocky headlands on hard rock, bays and beaches on soft rock, fjords where glaciers reached the sea, marshes and mudflats in sheltered low ground.
- **Some beach on most coasts** (user, 2026-12-09): almost every low coast gets at least a thin beach (1–4 blocks) at the waterline, even next to stony shore; only steep cliffs go without.

Save a **flood-zone id map** (river floodplain / choke-point basin / storm-surge coast / none) plus HAND. Runtime floods use these.

## Biomes

Use **vanilla Minecraft biomes** only (so other mods' biome tags and spawns work), assigned from the final maps in the order below. The first rule that matches wins.

### Climate grid (lowlands and hills below the treeline)

Bin temperature and rain (both lightly blurred, radius 1 cell). Temperature bins: < 0.2 frozen, < 0.38 cold, < 0.58 temperate, < 0.72 warm, else hot. Rain bins: < 0.18 arid, < 0.33 dry, < 0.5 moderate, < 0.7 wet, else very wet.

| Temperature \\ Rain | Arid | Dry | Moderate | Wet | Very wet |
| --- | --- | --- | --- | --- | --- |
| Frozen | Snowy plains | Snowy plains | Snowy taiga | Snowy taiga | Snowy taiga |
| Cold | Plains | Plains | Taiga | Taiga | Taiga |
| Temperate | Plains | Plains | Forest | Birch forest | Dark forest |
| Warm | Desert | Savanna | Forest | Forest | Sparse jungle |
| Hot | Desert | Savanna | Savanna | Sparse jungle | Jungle |

Adjustments to the grid result:

- Desert with height > 150 → **Badlands**.
- Hills (height > 200 or slope > 0.5) that would be Plains or Savanna: rain ≥ 0.33 → **Windswept forest**; otherwise, if height > 300 and slope > 0.5 → **Windswept hills**.

### Neighbour rule (no desert next to jungle)

Because temperature and rain are smooth fields, grid neighbours are usually map neighbours. As a safety net, run up to 5 passes: if two adjacent climate-grid cells are more than 2 steps apart on the grid (Chebyshev distance on the bin indices) **and** less than 250 blocks of height separate them, move both to the midpoint bin. Large height differences count as "explained by terrain" and are allowed. Exclude water and treeline-and-above cells. Log how many edges were smoothed.

### Full rule order

1. **Height ≤ 0:** Frozen ocean if t < 0.22; Deep ocean if height < −200; Warm ocean if t > 0.8; otherwise Ocean.
2. **Lake** cells → River biome for lakes (or a lake biome if you add one; ask first).
3. **River** cells with flow ≥ 7 → River.
4. **Within ~48 blocks of the ocean and height < 25:** Stony shore if slope > 0.5, else Beach.
5. **Cliffs:** slope > 1.25 → Jagged peaks if t < 0.15, else Stony peaks. Trees can't grow here.
6. **Above the treeline** (t < 0.3 and height > 200): t < 0.15 → Frozen peaks if slope > 0.7, else Snowy slopes; 0.15 ≤ t < 0.3 → Grove if rain > 0.35, else Snowy slopes.
7. **Treeline transition** (t < 0.38, height > 300, slope < 0.95): Meadow if rain > 0.22, else Windswept hills.
8. **Swamps:** height < 40, slope < 0.08, rain > 0.45, within ~64 blocks of a river or lake, temperature bin ≥ temperate → Swamp (Mangrove swamp if hot). Backswamps from the floodplain features count.
9. Otherwise the **climate grid** with the adjustments above.

Key design point: **height alone never makes a mountain biome.** Below the treeline (about 0 °C), hills and mountains keep their climate biome, so mild, rainy uplands are forested to the top (think Wales). Above it come meadows, groves, snowy slopes and peaks. Bare rock appears only on cliffs.

### Surface materials

- Blend grass/soil to stone by slope: smoothstep(1.0, 1.7, slope), slightly weaker on mountain biomes.
- Snow cover where t < 0.2, fading out on slopes above ~0.75–1.35 (steep faces show rock, like real alpine peaks). Use powder snow sparingly in hollows.
- Strata: 3–6 rock layers by height, using vanilla stones (stone, andesite, tuff, calcite, deepslate below Y 0), offset by noise so cliffs show bands.
- **Folded strata** (user, 2026-12-09): flat horizontal bands read as stripes on mountains. Tilt and fold the layers (dip direction from Stage 0 / ranges, folds of tens to hundreds of blocks) so they look like real rock folding.

Prototype results at defaults: 21–29 distinct biomes per 8,192-block region.

## Chunk generation, underground and performance

The custom `ChunkGenerator` never evaluates 3D noise over the whole column. Every column already knows its surface height from the region maps, so most of the column is either free (air) or nearly free (plain stone).

### Per-chunk fill

1. **Sample the maps** for each of the 16×16 columns: bilinear height, plus fine detail noise whose amplitude grows with slope (up to ~0.7 × cell size, capped at 22 blocks) so close-up terrain isn't faceted. Biome, water level, river and floodplain masks come from the nearest cells, with noise-dithered borders.
2. **Above the surface:** air. Leave empty sections empty (no allocation).
3. **Surface band** (from the surface down ~48 blocks, more on cliffs): full detail. Top soil by biome, rock strata, cliff overhangs and boulders from small 3D noise **inside this band only**, plus river beds (channel depth from flow), lake beds, levees and other floodplain features.
4. **Deep sections below the band:** fill with a single block (stone, or deepslate below Y 0). Single-value sections are tiny in memory and on disk.
5. Water: ocean below sea level, lakes up to their spill height, rivers at their surface level, using vanilla water.
6. Trees and vegetation through normal biome features, using vanilla placed features.
7. **More small-scale detail** (user, 2026-12-09): small features at the 1–20 block scale (rock outcrops, boulders, small ledges, uneven ground) so close-up terrain isn't smooth.
8. **Overhangs** (item 3 above, not built yet) (user, 2026-12-09): real overhangs on cliffs and river cut-banks.
9. **No random snow or stray tiny biomes** (user, 2026-12-09): snow only where the climate is cold (no vanilla freeze snow in warm biomes), and no tiny biome patches that don't fit their surroundings.

### Underground: caves and ores made with the chunk

(user, 2026-12-10: caves are made when the land is generated, not lazily when a player comes near. This replaces the earlier lazy design.) Caves, ores, aquifers and underground lakes are made while the chunk generates, also **deep cave rivers** (user, 2026-12-09), uncommon: long underground streams deep below the surface, fed from sinkholes or lakes. Cave features from vanilla and other mods then find cave walls in the normal feature step, and other mods (ore scanners, Create drills, maps) always see the real blocks.

Rules:

- **Deterministic:** everything depends only on seed + world coordinates, never on the order chunks are made in, so a cave lines up across chunk and region borders, also when several threads generate.
- **Water:** no cave opens under or into a river, lake or the sea.
- **Amount:** caves come in areas and around separate levels, so a 2,544-block column isn't hollow and most deep sections stay one block type (small on disk).
- **Structures:** underground structure pieces are placed at chunk generation as usual.

### Performance targets (measure with Spark)

- A region job (8,192 blocks at 32 blocks/cell, 4 passes) on a typical 8-core PC: < 5 s. At 16 blocks/cell: < 20 s.
- Chunk fill with ready maps: comparable to vanilla Overworld chunk generation or faster, despite the 2,544-block-tall world.
- Fresh-world disk size per explored area: well below a vanilla world of the same height.
- Thread-safe and allocation-light so C2ME can parallelise it.

Prototype reference: the JavaScript sim generates a 256² region (32 blocks/cell) in 0.7–1.3 s on a phone, and 512² in ~1.6 s on a laptop. Java should do at least as well.

## Weather simulation, seasons and natural hazards

Weather is a **live, coarse atmosphere simulation** seeded from the saved climate maps (sun, temperature, wind, pressure, rain, water mask) and the terrain (height, slope, valleys, forests, snow). Seasons and the day/night cycle push it around, and hazards **emerge where the simulated conditions allow them**, not from random dice rolls. It replaces vanilla's single global rain toggle: different places have different weather at the same time.

### Atmosphere grid

- **Two grids:** an active grid around players (256-block cells, configurable 128–512, covering ~8,192 blocks around each player) and a background grid (1,024-block cells over a much larger area) so weather systems can form out of sight and drift in.
- **Two layers per cell** (near-surface and upper air) so the sim has wind shear and instability.
- **State per cell:** air temperature, humidity (and dew point), pressure, wind (u, v) in both layers, cloud water, cloud cover, cloud base and top, precipitation rate and type, instability (a CAPE-like index), wind shear, snow depth, soil moisture, and sea-surface temperature for water cells.
- Updated every 1–5 seconds of game time on a background thread. State is saved with the world; weather is not deterministic (it's live), but it always stays anchored to the deterministic climate.

### What drives it (each update)

1. **Sunlight:** climate sun value × season factor × time of day, reduced by cloud cover and reflected by snow (albedo). Land heats and cools fast, water slowly (about 4× the heat capacity), so coasts stay mild and deserts swing hard between day and night.
2. **Pull toward the climate:** each cell's temperature and humidity relax toward the saved climate mean for the current season over ~2–5 in-game days. This keeps the weather believable and stops it drifting off.
3. **Pressure and wind:** pressure from temperature (warm → low, cold → high, land stronger than sea, as in generation) plus moving weather systems. Wind = the pressure gradient rotated by the Coriolis angle and spin, plus terrain effects: friction over forests and rough ground, **channelling along valleys** and speed-up through gaps and passes, and calm air in the lee of ranges. The upper layer also carries the **jet stream** (below).
4. **Advection:** wind carries temperature, humidity and clouds (semi-Lagrangian, as in generation).
5. **Evaporation:** from warm sea (by sea-surface temperature and wind speed), lakes, rivers, wet soil and forests (transpiration). Almost none from deserts or frozen ground.
6. **Lift, clouds and precipitation:** air rises through orographic lift (wind · slope), convergence, convection (instability from a warm, wet surface under cold upper air) and fronts. Rising air cools at the lapse rate; when it reaches its dew point it forms cloud water, which falls when it passes a threshold. The precipitation type comes from the temperature profile: rain, snow, sleet, **freezing rain** (a warm layer aloft over sub-zero ground), or **hail** (strong convection).
7. **Mountain winds:** air descending the lee side of a range warms and dries (**föhn** / chinook). At night, cold air drains down valleys and off ice caps (**katabatic** winds) and pools in valley floors, causing **inversions** and valley fog.
8. **Ground state:** soil moisture (rain in, evaporation out) and snowpack (snowfall in, melt by temperature and sun out). Melt and runoff feed the river flow used by floods, saturation feeds landslide stability, and dryness feeds wildfire risk.
9. **Sea-surface temperature:** lags the air by weeks, follows the seasons, and is what powers tropical cyclones.

### Weather systems

- **Fronts:** where warm and cold air masses meet (a strong temperature gradient), track the boundary as a moving line. Cold fronts bring short, heavy rain or storms and a sharp temperature drop; warm fronts bring long, steady rain and low cloud.
- **Lows and highs:** spawn lows along strong temperature contrasts and over warm water, and let them drift with the upper wind (and so along the jet stream), deepen or fill. Highs bring settled weather, and in winter, frost and fog.
- All systems are drawn from the grid state, so their tracks bend around mountains and follow the seed's own wind patterns.

### Jet stream

A fast band of upper-air wind that organises where storms go. There is no latitude, so the jet follows the seed's own **polar front**: the line where large-scale warm air meets cold air. It is **deterministic** (seed, position and day of the year only), so it is the same in every save of a seed and can be mapped before playing.

- **Where it runs:** take a large-scale temperature from global, region-free fields: the seed's sun map (unclamped) minus a lapse term for the base terrain height, both heavily smoothed (~6 km). The jet's core is the contour where this temperature equals a seasonal threshold; the wind blows along the contour with the cold side on the Coriolis spin side (thermal wind). Strength falls off across the core (a few km wide); core speed ~40 m/s in winter.
- **Terrain:** high ground counts as cold air, so the jet bends around big ranges and plateaus and runs along their edges. The height term is sampled a few km upstream, which leaves a **trough downstream** of a range (more storms in its lee). The jet does not split around plateaus.
- **Seasons:** in winter the cold side expands, so the jet moves toward warmer ground and is strongest; in summer it retreats toward the cold side and weakens (about 0.6× winter). It follows the shared season phase.
- **Meanders:** slow waves (wavelength ~20 km, amplitude ~3 km) drift along the jet over several days, from seeded noise and the day count, so the storm track varies week to week but stays deterministic.
- **Effects on the weather:**
  - **Storm track:** the jet adds to the upper-layer wind, so lows drift along it, and lows spawn more often under it. Land under the jet gets more frontal rain and gales; it moves with the seasons.
  - **Shear:** a strong upper wind over a slower surface raises wind shear, so hail, supercells and tornadoes favour the jet's edge (spring storms on plains beside ranges).
  - **High altitude:** wind blends from the surface wind toward the jet between about Y 900 and Y 1,500, so the highest summits (and airships) reach the jet's winds when it is overhead; with snow this gives summit blizzards. Instruments and the client use the wind at their own height.
- **Debug:** a jet layer in the weather maps (speed and direction), a jet line in `/tc weather`, and a headless map of the jet at the four seasons for a seed.

### Seasons

- Year length configurable (default 96 in-game days). Insolation follows a sine wave over the year.
- The size of the seasonal swing scales with **continentality**: interiors get hot summers and harsh winters, coasts stay mild, and oceans lag by about an eighth of a year.
- The whole world shares one season phase by default (there's no latitude or hemisphere). An optional setting offsets the phase across very large distances.
- **Emergent seasonal patterns:** summer heats land into low pressure and pulls wet sea air inland (**monsoon wet season**); winter reverses it (dry season). Snow lines advance and retreat. Spring melt raises rivers (**spring floods**). Late summer, when the sea is warmest, is the **cyclone season**. The **storm track** follows the jet stream: it moves toward warmer ground and strengthens in winter, and retreats in summer.
- Visuals: grass and foliage tint by season, snow cover grows and shrinks on the map, deciduous leaves change. Optional compatibility with crop-season mods.

### On the client

- Sync the player's cell and its neighbours: cloud cover and height, precipitation type and intensity, wind, fog density, temperature.
- **Precipitation** only falls under cloudy cells, slanted by the wind, so you can see rain curtains and storm edges in the distance.
- **Clouds:** a dynamic layer that replaces vanilla clouds, with flat stratus, puffy cumulus, towering storm clouds with anvils visible from afar, and fog banks. The sky darkens under heavy cloud; lightning is local.
- **Sound:** wind by speed, rain and hail by intensity, thunder delayed by distance.
- Keep it compatible with shader packs (with a fallback), and set vanilla's raining and thundering flags at each player's position so mods that rely on vanilla weather still work. Snow layers and ice use vanilla blocks.

### Forecasting and instruments

- New blocks: **barometer** (pressure and trend), **wind vane / anemometer**, **thermometer**, **rain gauge**, **weather station** (a 1–3 day forecast computed by running the sim forward a little, with uncertainty growing with time) and **storm siren**.
- Each gives a redstone output and exposes data to Create and CC: Tweaked as peripherals, so players can automate shutters, flood gates and hangar doors.

### Natural hazards

Every hazard **spawns from the sim's conditions** (temperature, humidity, instability, shear, sea temperature, snowpack, soil moisture, terrain), scales its intensity with them, and gives warnings first. Block damage from all hazards uses the shared load-and-strength model from the flood system, so the same defences logic applies everywhere.

| Hazard | Forms when and where | What it does | Player counters |
| --- | --- | --- | --- |
| Thunderstorm | High instability: warm, wet surface under cold upper air; summer afternoons, mountain slopes, cold fronts | Heavy rain, gusts, lightning that starts fires and strikes tall blocks | Lightning rods, shelter, fire-resistant roofs |
| Supercell and hail | Thunderstorm plus strong wind shear (often under the jet's edge) | Large hail (damages crops, glass, leaves, mobs; size scales with updraft), downbursts, can spawn tornadoes | Solid roofs, greenhouses of strong glass, covered farms |
| Tornado | Supercells over flat to rolling land where warm, wet air meets cold, dry air (plains beside ranges), spring and early summer | Narrow, fast damage track; lifts entities and items; debris column; damage by the load model (intensity EF0–5) | Storm cellars, thick stone, sirens |
| Waterspout | Strong convection over warm lakes or sea | Small tornado over water; weakens fast on landfall | Stay off the water |
| Tropical cyclone (hurricane / typhoon / cyclone) | Warm sea (above ~26 °C), low shear, late warm season; drifts with the wind, curves with the Coriolis spin, which also sets its rotation | Category 1–5 winds, torrential rain feeding river floods, storm surge on surge-zone coasts, an eye; weakens over land and cold water | Seawalls, surge barriers, inland shelter, reading the forecast |
| Monsoon | Seasonal: summer land low pressure pulls sea air inland | Weeks of heavy rain, river floods, landslides; a dry season after | Drainage, levees, raised buildings |
| Gale and winter storm | Deep lows along fronts | Wide-area strong wind, rain or snow, coastal waves | Windbreak trees, solid walls |
| Blizzard | Cold air, snowfall and strong wind, above the snowline or in cold zones | Near-zero visibility, freezing, slowness, deep drifts in the lee of obstacles | Shelter, fires, warm clothing (configurable freezing) |
| Ice storm | Freezing rain: warm air aloft over sub-zero ground | Ice coats blocks and leaves; branches snap; slippery ground; airship icing | Covered paths, stay grounded |
| Lake-effect snow | Cold wind crossing a large unfrozen lake | Narrow bands of very heavy snow downwind | Plan routes around them |
| Avalanche | Deep snowpack on steep slopes (instability map plus snow depth), after heavy snowfall, warming, rain on snow, or earthquakes | A fast snow flow (reusing the mud flood sim with snow material); buries and destroys by the load model | Avalanche barriers, snow sheds, forests on slopes |
| Heatwave | A stalled high in summer, strongest inland | High temperatures, crops wilt, fire risk rises, water evaporates | Shade, water, irrigation |
| Drought | Long-term low rain and high evaporation | Rivers and lakes shrink (their levels drop), crops fail, wildfire risk peaks | Reservoirs, wells, Create pumps |
| Wildfire | Dry vegetation plus heat plus wind, ignited by lightning or lava | Spreads downwind and uphill faster; burns forests; ash; smoke reduces visibility | Firebreaks, cleared ground, water |
| Dust and sandstorm | Strong wind over dry desert, badlands or drought-dried soil | Visibility collapses, sand drifts pile up downwind | Walls, windbreaks, shelter |
| Fog | Night cooling in calm air (valleys), warm air over cold water (sea fog) | Visibility drops; dangerous for flying | Instruments, lights |
| Cold snap and frost | Clear, calm winter nights; cold air pooling in valleys | Crops damaged, water freezes, snow and ice form | Greenhouses, heated farms |
| Föhn and katabatic winds | Wind descending lee slopes (warm, dry, gusty) or cold air draining off ice caps at night | Sudden warming and snowmelt, or violent cold gusts; turbulence for airships | Know the terrain; avoid lee slopes when flying |
| River flood, flash flood, storm surge | See the flood system | See the flood system | See flood defences |
| Landslide, mudflow, lahar | See landslides and mudflows | See that section | See that section |
| Earthquake | Fault lines and volcanoes | Shaking, rockfall, triggers slides and avalanches | Strong foundations |
| Tsunami | Offshore earthquake or a big landslide into the sea | A surge wave run through the flood sim, much faster than storm surge | Seawalls, high ground, warning sirens |
| Volcanic eruption | Volcanoes (see below) | Lava, ash fall, bombs, lahars, ash clouds | Distance, roofs, avoid ash clouds |

All hazards share these rules:

- **Warnings** come first: the forecast, the barometer trend, darkening sky, distant thunder, rising wind, and siren triggers.
- Each hazard has its own config: on/off, frequency multiplier, intensity cap, block damage on/off.
- A **peaceful mode** keeps the visuals and effects on entities but turns off all block damage.
- Hazards are rare enough to matter: a typical seed sees a few strong events per in-game year per region, with the location and season deciding which.

### Create Aeronautics integration (soft dependency)

- Apply **wind force** to airships and planes through the Sable/Aeronautics physics API: base climate wind + gusts + storm winds, scaled by a config factor. Research the actual API first and report back before implementing.
- Turbulence inside storms; strong updrafts and downdrafts near thunderstorms and mountains (lee waves on the downwind side of ridges).
- Expose a small API or capability so cockpit instruments (e.g. AeroCockpit-style addons) can read local wind, pressure and temperature.
- Never move player-built ships through blocks. If the physics API can't apply forces safely, fall back to visual effects only and say so.

Weather hazards for aircraft:

- **Turbulence** in storms, behind ridges (lee waves) and in föhn and katabatic flows.
- **Downbursts and updrafts** near thunderstorms.
- **Icing** in freezing cloud: ice adds mass and drag (via the physics API) until the ship leaves the cloud or warms up.
- **Lightning strikes** on tall or metal ships (damage configurable).
- **Volcanic ash clouds** that stall engines or propellers (configurable).
- **Poor visibility** in fog, blizzards and sandstorms, so instruments matter.

### Volcanoes

- **Placement at generation:** rare, on land, using a seeded hotspot noise. Some are isolated cones, some in chains. Build the cone into the heightmap before erosion so rivers and glaciers carve it naturally. Store a volcano list per region (position, type, activity level).
- **Runtime eruptions** (rare, telegraphed by earthquakes, smoke and rumbling): lava flows that follow the drainage map downhill (placed under a block budget), ash fall downwind that leaves a thin layer of ash-like blocks (e.g. tuff or a custom ash layer), and volcanic bombs. Lava flows add new rock (basalt, blackstone, magma) and never remove player builds.

### Earthquakes

- Triggered near volcanoes or along seeded fault lines (store as polylines at generation).
- Effects: camera shake and sound scaled by distance; rockfall on steep natural slopes near players (re-run thermal collapse on a small area under a budget); cracks in natural stone; optional landslides on saturated slopes after heavy rain.
- Only natural, non-player-placed blocks are affected (see Player block tracking under Flood system).

## Flood system

Everyday rivers, lakes and seas are **vanilla water** and are never simulated. Floods are separate events: when the weather meets flood conditions, a **2D shallow-water simulation** runs over the affected flood zones and is written into blocks only where players are.

### Triggers

- **River floods:** accumulated rain over a catchment (use the flow/receiver maps to sum upstream precipitation over the last N in-game hours) exceeds a threshold that scales with the river's normal flow. Small steep catchments are **flashy** (fast rise, high peak, quick drop); big lowland rivers rise slowly and stay up for days.
- **Choke-point backwater floods:** a river flood at a choke point backs water up into the flagged upstream basin.
- **Storm surge:** hurricanes raise the sea level along coasts in the surge zones (surge height from storm strength and coast shape).
- **Lake outbursts (rare):** a lake overtops its rim after extreme rain or a glacier/landslide event and empties down its valley.
- Optionally, warn players (louder river, muddy water, debris particles, a chat or HUD warning when a flood starts upstream).

### The simulation

- Grid: **2×2 blocks** per cell by default (4×4 for very large events). Each cell stores ground height, water depth and outflow to its 4 neighbours (the "virtual pipes" shallow-water method).
- Each step: outflow to each neighbour grows with the difference in water surface height (ground + depth) and is scaled down if it would drain the cell below zero; depth updates from net flow. Velocity comes from the flows. Use a fixed timestep at 2–4 updates per second on a background thread.
- **Sparse:** only wet cells and their neighbours are active. Store them in tiles (e.g. 64×64 cells) created and freed on demand.
- **Ground height:** from the saved region maps, so the sim runs in **unloaded chunks** too, and a flood wave can travel thousands of blocks with no one nearby. When players change blocks in a flood zone (walls, levees, sandbags), update that cell's ground height from the real world so the sim goes around player defences.
- **Sources:** the river flood adds water at upstream river cells along a hydrograph (rise, peak, fall). Surge raises a sea boundary along the coast. The sea is a bottomless sink; water reaching sea level leaves the sim.
- Existing vanilla water (rivers, lakes, the player's pools) is fixed ground level plus its own water, never removed.

### Writing to the world

- Only in **loaded chunks near players**, under a per-tick block budget (config; default ~1,500 block changes per tick server-wide).
- Convert depth to vanilla water: full blocks below the surface, plus a top layer using the 8 flowing heights for a smooth surface that rises visibly. Mark written blocks as non-spreading so vanilla flow doesn't fight the sim. If that needs a custom fluid state, use a custom fluid that renders and swims exactly like water and converts to vanilla water when the flood ends where water legitimately remains.
- **Ownership:** record every position the flood writes in a per-section bitmask (data attachment). Draining removes only recorded positions that are still flood water. The player's water sources, ponds and rivers are never touched. Buckets taken from flood water give a normal water bucket; water a player places becomes theirs.
- **Waterlogging:** the flood may waterlog slabs, stairs, fences etc. only if they weren't waterlogged before; record them and un-waterlog only those on draining.
- **Interiors:** the 2D sim knows one ground level per cell. When writing, run a small bounded 3D flood fill so water enters connected interiors (open doors, cave mouths, basements) up to the flood surface, and never sealed rooms.
- **Chunks loaded later** catch up instantly to the sim's current depth (respecting the budget across ticks).
- **Draining:** remove the top layer first so water visibly sinks. Leave puddles in local hollows that evaporate over a few in-game days.

### Flood damage and defences

Floods, storm surge and mudflows can erode terrain and **destroy player-built structures**, and well-built structures can **stop them**. Both come from one model: the sim gives the water depth, speed and surface height on each side of every block, and each block has a strength. Damage happens when the load exceeds the strength.

#### Load on a block

For each solid block touching active flood water (checked under the block budget, a few times per second):

- **Hydrostatic load:** the difference in water surface height between the block's two sides. A wall holding back 4 blocks of water with dry land behind takes far more load than one with water on both sides.
- **Dynamic load:** ½ × density × speed² on faces the flow hits. Fast water hits much harder than deep, still water.
- **Debris impact:** an extra term when the cell carries entrained blocks or logs.
- **Overtopping:** water pouring over the top of a wall scours the ground on the landward side, which is how real levees usually fail.

#### Strength of a structure

- **Material strength** comes from a data-driven table (block tags, defaulting to blast resistance and hardness). Rough tiers: sand, gravel, dirt and mud are very weak (they erode like terrain); wood, glass, wool and leaves are weak; cobblestone and bricks are medium; stone bricks, deepslate and concrete are strong; obsidian and metal blocks are very strong.
- **Thickness:** each solid block directly behind it in the flow direction adds strength, up to ~4 blocks, so thick walls hold.
- **Support:** blocks with a solid path down to natural ground get full strength. Overhanging or poorly supported blocks are weaker, and foundations on loose soil can be undermined.
- Damage builds up over time. Store a per-position damage value in a sparse map, so a wall can hold for a while and then give way. Damage decays slowly once the flood ends.

#### When a block fails

- It is **dragged away**: removed, then carried in the flow as debris and dropped downstream where the water slows (as items or deposited blocks; config). **Later option:** a few large pieces become falling-block or physics entities.
- Blocks it was holding up lose support. Run a bounded support check, and collapse unsupported player blocks into the flow.
- **Breaches grow:** once a wall or levee has a gap, water rushes through it, scours both sides and widens it, as in a real levee breach.
- **Undermining:** fast water erodes soil next to and under structures. Foundations on soil can collapse; foundations on stone or concrete, or protected by riprap, resist.

#### Natural erosion and deposition

- **Normal floods:** a thin layer of mud on low grass and farmland where water stood; rivers run muddy for a while.
- **Big floods:** occasional one-block rises on natural levees where fast channel water meets slow floodplain water; sand bars; debris lines (sticks, leaves, gravel) at the high-water mark.
- **Extreme floods:** fast water drags loose blocks (sand, gravel, dirt, mud, grass) downstream and drops them where the water slows, cutting gullies and leaving sand fans. Natural levees can breach, spreading a crevasse splay behind them. Storm surge pushes sand inland as a washover fan and flattens berms.
- Crops are destroyed, fires go out, torches and loose items get washed away.
- All under the same block budget, and fully deterministic given the event.

#### Player defences

The sim treats every solid block as ground, so anything players build changes where the water goes:

- **Levees and flood walls:** earth levees are cheap but erode when overtopped; stone or concrete walls are strong; thicker is stronger.
- **Sandbags (new block):** cheap (sand + string or wool), quick to place, removable, and strong for their cost. Meant for emergency walls as a flood approaches.
- **Riprap:** cobblestone or boulders along banks and wall bases stop scour and undermining.
- **Flood gates (new block):** a door-like barrier that seals when closed, plus a Create-powered version.
- **Drainage:** open channels and culverts route water away (they're just lower ground to the sim). Drain grates connected to lower ground remove water.
- **Pumps:** Create mechanical pumps in flood water remove volume (sink cells in the sim) at a rate based on RPM.
- **Stilts and raised foundations:** water passes underneath with little load.
- **Seawalls and breakwaters** against storm surge; dunes and coastal vegetation reduce wave energy.
- **Bank vegetation:** trees and plants slow the water near the bank, which reduces scour.

#### Config

- `floodBuildDamage`: off / weak blocks only / full (default full).
- Erosion and damage strength multipliers; debris as items or deposited blocks.
- An option to respect chunk claims from common claim mods when present (claimed builds take water but no damage).

### Player block tracking

Keep a per-section bitset of player-placed positions (set on place events from players and from known placers like Create deployers; cleared on break). It is used to identify structures for the support check, to apply the `floodBuildDamage` setting, to keep natural-sediment rules from treating builds as loose soil, and to protect builds from earthquakes and tornadoes, which still only affect natural blocks. Store it in chunk data attachments and keep it compact; empty bitsets aren't stored.

### Create crossovers

Water wheels in flood water spin faster from the sim's flow speed. Rescue and supply missions by airship are left for players and pack makers to build; just expose flood state (active floods, depth at a position) through a small API.

### Entities in floods and storm surge

- Flood and surge water push entities, boats and dropped items along the sim's flow, with force proportional to speed × depth. Players can swim against weak currents but are swept away by strong ones; there is a config multiplier.
- Drowning works normally in flood and surge water, for players and mobs. Mobs caught in fast water are carried downstream.
- Surge water arrives as a fast inland push, so standing on a low coast during a hurricane is dangerous.

## Landslides and mudflows

Landslides and mudflows reuse the flood simulation with a different material, **mud flood**. They are the one hazard that can permanently reshape terrain and, by config, destroy builds.

### Instability map (at generation)

Give every land cell a **stability score**, like a slope's factor of safety, and save it with the region:

- **Steepness:** how close the slope is to the local rockfall limit (1.15 × rockStrength × tv).
- **Saturation:** rain, water converging from upslope (flow accumulation), and closeness to springs, sources and rivers.
- **Weak ground:** thick soil, clay or mud, loose debris below cliffs, recent deposits.
- **Volcanic ash slopes:** ash-covered cones and their valleys are prone to **lahars** when it rains or snow melts.

Mark cells below a threshold as **unstable zones** and group them into slide bodies (connected patches, with their volume = area × soil depth). Show them in `/tc map unstable`.

### Triggers (at runtime)

- **Earthquakes:** shaking intensity (by distance from the epicentre) lowers stability; any zone that drops below zero fails.
- **Rain:** long or extreme rain raises saturation in the weather state; the weakest zones fail on their own.
- **Volcanoes:** eruptions plus rain or snowmelt trigger lahars from ash slopes.
- Optional warnings: small rockfalls, cracking sounds, trees tilting.

### Mud flood simulation

The same shallow-water grid (1×1 or 2×2 blocks, since slides are small), with these differences:

1. **Momentum:** keep velocity between steps (the virtual-pipe outflows already carry it), with high friction and high density.
2. **Yield stress:** mud only moves where depth × slope exceeds a threshold. Below it, it stops. This makes slides pile up into lobes and fans instead of spreading flat, and makes speed decide everything else.
3. **Impact:** dynamic pressure = density × speed² × depth. Blocks in the path whose hardness or blast resistance is below it are destroyed and **entrained**: their volume joins the flow (blocks become mud, gravel, logs or cobble in the mix). Stronger blocks are buried instead.
4. **Setting:** cells that stop moving for a few seconds turn into **solid deposit**: mud, packed mud, coarse dirt and gravel, with boulders and broken logs mixed in according to what was entrained. This is permanent.
5. **Volume is conserved:** the source zone is lowered by the volume that left, leaving a **scar** of bare rock and dirt, and the deposit holds the same volume plus what was picked up.

### The source zone

Everything standing on a failing zone (trees, soil, structures) is broken up and mixed into the flow. **Later option:** turn a few large pieces (boulders, tree trunks, building chunks) into physics bodies that tumble down (falling-block entities or Sable bodies). Cap their number (e.g. 32 per slide) for performance.

### Rendering and entities

- Mud flood is a custom fluid: brown, opaque, very slow to move through, and you can't swim up in it. It is written into loaded chunks under the same block budget and ownership rules as floods, then replaced by deposit blocks when it sets.
- Entities in mud are pushed by its flow (stronger than water at the same speed), get heavy slowness, take suffocation damage when covered, and take damage while buried in set deposit until they dig out.

### Damage to player builds (config)

Mud uses the same load and strength model as floods (see Flood damage and defences), with higher density and impact, so the same defences (thick walls, riprap, diversion channels) work against it. The setting for mud:

- **Default:** weak player blocks (glass, wood, wool, plants, panes) are smashed and entrained; strong ones (stone, bricks, concrete, metal) are buried, not destroyed.
- **Full destruction:** player blocks are treated like natural ones.
- **Off:** player blocks are never destroyed, only buried.

All slide effects run under the same per-tick block budget as floods.

## Presets, config, tooling, testing and milestones

### Settings and defaults

All generation settings live in one record that is hashed into region files. They are set at world creation (a custom world-preset screen with sliders and preset buttons) and locked afterwards.

| Setting | Default | Range |
| --- | --- | --- |
| landAmount | 0.2 | −0.2 to 0.6 |
| maxMountainHeight (blocks) | 1,500 | 300–1,900 |
| peakSharpness | 1.9 | 1–3 |
| rockStrength | 0.9 | 0.6–1.6 |
| sunZoneSize (blocks) | 12,000 | 3,000–40,000 |
| globalWarmth | 0 | −0.4 to 0.4 |
| oceanModeration | 0.6 | 0–1 |
| lapseRate | 0.65 | 0.3–1.2 |
| coriolisSpin | seed | seed / right / left |
| coriolisStrength (°) | 45 | 0–85 |
| windCarriesHeat | 0.4 | 0–0.8 |
| oceanHumidity | 1.0 | 0.1–2 |
| glacierCarving | 0.6 | 0–1 |
| erosionPasses | 4 | 0–8 |
| riverCarving (K) | 0.04 | 0–0.12 |
| sourceSpacing (blocks) | 288 | 128–768 |
| sourceThreshold | 0.4 | 0.05–0.9 |
| lakeEvaporation | 0.4 | 0–1.5 |
| cellSize (blocks) | 32 | 64 / 32 / 16 / 8 |
| regionSize (blocks) | 8,192 | 4,096 / 8,192 / 16,384 |

Runtime settings (weather, storm frequency, flood budget, damage toggles) go in a normal server config and can change at any time.

### Presets (tested in the prototype; each sets the values below, everything else at defaults)

| Preset | Seed tested | Settings | What it makes |
| --- | --- | --- | --- |
| Default | 8675309 | defaults | Mixed temperate world, big inland sea |
| Welsh valleys | 8675309 | land 0.25, warmth 0.14, mountains 750, peaks 1.4, rock 0.8, humidity 1.5, glacier 0.3, moderation 0.3, sun zones 9,000 | Rainy rounded uplands forested to the top |
| Alpine | atlas | mountains 1,800, peaks 2.4, rock 1.1, glacier 0.9, warmth 0.05, land 0.3, lapse 0.75 | Sharp peaks, U-valleys, tarns, meadows |
| Fjords | 8675309 | land −0.05, mountains 1,400, glacier 1, warmth −0.1, peaks 2.2, rock 1.2, K 0.06, humidity 1.3 | Cold coastal mountains, glacier-cut inlets |
| Frozen north | 99 | warmth −0.28, land 0.25, glacier 1, mountains 1,300, lapse 0.8 | Snowy plains and taiga, frozen seas |
| Desert continent | 2025 | land 0.55, warmth 0.3, moderation 1, mountains 1,300, rock 1.3, sun zones 20,000, heat 0.2, humidity 0.12, glacier 0.2 | ~28% desert plus badlands |
| Monsoon | reef | land 0.3, warmth 0.38, moderation 0.9, Coriolis 20, heat 0.7, mountains 1,700, humidity 2 | Hot, wet forest, sparse jungle, savanna |
| Tropical archipelago | torrent | land −0.15, mountains 900, warmth 0.32, moderation 0.3, peaks 1.6, glacier 0.2, humidity 1.7 | Warm seas, islands, jungle, beaches |
| Rolling hills | atlas | mountains 450, peaks 1.2, rock 0.65, land 0.35, K 0.06, glacier 0.2, sun zones 8,000, warmth 0.1 | Soft hills, good for building |
| Rain shadow | reef | land 0.35, warmth 0.2, mountains 1,900, peaks 2.2, rock 1.2, humidity 0.7, Coriolis 30 | Wet forested side vs dry savanna side |
| Patchwork | olympus | sun zones 3,000, land 0.25, moderation 0.8, heat 0.2 | Most biome variety (29 biomes) |

Seeds were chosen for an 8,192-block region around spawn at 64 blocks/cell in the JS prototype; in Java the layout will differ unless the noise is ported bit-for-bit. Don't promise exact seed matches. Re-pick showcase seeds in Java.

### Debug tooling (build early)

- `/tc map <layer> [region]`: export a region map as PNG to the world folder. Layers: height, before-erosion, carved, temperature (°C), sun, pressure + wind arrows, rain, flow, biomes, HAND, flood zones.
- `/tc info`: at the player's position, print height, biome, °C, wind direction, rain, slope, flow, river/lake, HAND, flood zone and decoration state.
- `/tc region status`: queue, timings per stage, cache hits.
- `/tc flood start <river|surge> <strength>` and `/tc flood stop`: trigger and stop floods for testing.
- `/tc hazard spawn <type> [intensity]` for every hazard in the catalogue, `/tc weather` (local cell state and the 3-day forecast), `/tc season set <day>`, `/tc time-lapse <speed>` to watch seasons and systems evolve, and `/tc map weather <layer>`.
- A headless CLI (`gradlew runGenTool --args="--seed 42 --out maps/"`) running `gen.core` outside Minecraft to dump all layers as PNGs.
- **World-creation map preview** (user, 2026-12-09): on the world-creation screen, a height / climate / biome map you can pan and zoom before generating the world, updating as sliders change.
- Optional: in-game testing through an MCP bridge mod (e.g. YAMC MCP or MCP Fabric, both of which list NeoForge support) so an AI can take screenshots, run commands and read logs.

### Testing

- **Unit tests (`gen.core`):** determinism (same seed + region → byte-identical maps, any thread count), seam tests (adjacent regions agree within the overlap; big rivers cross at planned points), Priority-Flood correctness (every land cell drains to the sea or the edge, no cycles), lake water balance, biome neighbour rule (no grid jumps > 2 without a ≥ 250-block height difference), climate calibration (rain and temperature quantiles near the stated targets).
- **GameTests:** flood ownership (a player's water source survives a flood cycle; player structures fail only when the load exceeds their strength (a thick stone levee holds a standard test flood, a dirt one breaches when overtopped, and a breach widens)); waterlogging restore.
- **Performance:** benchmark region jobs and chunk fill; fail CI if they regress by more than 20%.

### Milestones (in order; each one ends with a working, committed build)

1. **Skeleton:** NeoForge 1.21.1 project, custom world preset and dimension type (min\_y −512, height 2,544), config record, debug commands stub.
2. **`gen.core` terrain + climate:** noise, base terrain, oceans, sun → temperature → pressure → wind → rain. Headless PNG export. Match the prototype's look.
3. **Erosion loop + hydrology:** rockfall, Priority-Flood, flow, river and glacial carving, sources, rivers, lakes, HAND. Region save/load and background scheduling with overlap margins.
4. **Biomes + chunk fill:** biome rules and neighbour smoothing, surface band, deep stone, rivers/lakes in-world, vegetation. First playable world.
5. **Continental drainage plan + seamless regions:** borders verified by seam tests.
6. **Underground:** caves, ores, aquifers, structures, all made with the chunk.
7. **Floodplain and coastal features** at generation.
8. **Weather simulation, seasons, instruments and the hazard catalogue**, then the Aeronautics wind bridge (research the API first and report).
9. **Flood system:** shallow-water sim, block writer with ownership, sediment effects, player block tracking, the load-and-strength damage model, and defences (sandbags, flood gates, drains, Create pump sinks).
10. **Volcanoes, earthquakes, landslides and mudflows (instability map at generation, mud flood reusing the flood sim).**
11. **World-creation screen** with sliders and the presets above; polish, docs and performance pass.

After each milestone, report: what was built, timings, screenshots or exported maps, deviations from this spec, and open questions.
