---
status: done
tasks: [G2.3.1.1, G2.3.1.4, G2.3.1.6, G2.3.1.7]
code: [weather.core.CloudField, weather.core.CloudShape, weather.core.CloudMesher, weather.core.CloudBase, weather.CloudSync, weather.client.CloudLayer, weather.client.CloudConfig, weather.client.DhBridge, weather.client.VolumetricClouds, weather.client.CloudProgram, weather.client.PackClouds, weather.client.ShaderPacks, weather.core.CloudMap, weather.core.CloudNoise]
spec: ["On the client"]
updated: 2026-12-12
---
# Clouds

## What it does
The sky shows the simulated weather: scattered cumulus in fair weather, a flat grey sheet when it is overcast, dark rain
cloud, and 900-block storm towers with an anvil. Two styles: soft volumetric clouds (default) or the same clouds built from blocks. You see a storm or front from up to 4 km away and it drifts with the wind.

## How it works
Shared by both styles: server, height, shape and drift. Mesh, draw and the inside veil are the blocky style.

- **Server:** every 4 s each player gets a `CloudSync` (~7 KB): a 41 x 41 `CloudField`, one node per 256 blocks, with cover,
  rain, instability and cloud base, from the fine grid and the background grid beyond it; plus the wind at the player.
- **Height:** the simulation's cloud base hangs over each cell's own ground. The map averages it over ~1.8 km twice, so the
  deck is nearly level: you stand under it in a valley, in it on a shoulder, above it on a high summit.
- **Shape** (`CloudShape.column`, plain maths): noise decides where cloud is, cover decides how much of the noise counts.
  Overcast flattens it into a sheet, rain thickens and darkens it, heavy rain in unstable air (`storm`) grows towers and an anvil.
- **Mesh** (`CloudMesher`, worker thread): square patches of 64 blocks around the player, columns of 16, 32 and 64 blocks, heights
  in steps of 8. A mesh holds two states, the shape the clouds had and the next one, 2 s apart (40 ticks). Each vertex knows its
  height and brightness in both; columns that appear or vanish grow from, or shrink to, their middle. The next mesh only takes
  over when this one is done, so **nothing ever jumps**. Each build goes 35% of the way to the newest weather.
- **Height of the deck** (`CloudBase`): the mesh is relative to the cloud base. The vertex shader adds the base, which follows
  the weather smoothly, so a whole cloud rises over a mountain instead of stepping up column by column.
- **Draw** (`CloudLayer`): the mesh lives in "pattern space" and the wind only moves its offset, so a frame is one draw call into
  a picture of its own (colour and depth from 0.5 to 20,000 blocks). That picture is put on the screen twice: before water and
  glass (clouds show through them) and after (clouds in front of the sea cover it). Own shader (`shaders/core/clouds`): haze
  toward the fog colour with distance, fade-out at the end of the range.
- **Inside a cloud** 12 nested see-through boxes around the camera (the veil) hide everything past ~40 blocks, in that cloud's
  brightness.
- **Look:** blocky like vanilla, solid instead of see-through, dark undersides and white tops.

## Volumetric clouds (G2.3.1.7)
Shaders in `assets/earth_terrain/shaders/clouds`: `map` and `coarse` (this frame's cloud map), `march` (the clouds), `compose`
(onto the screen). Run from `VolumetricClouds`; `CloudLayer` decides when.
- **Same clouds, other look.** `CloudShape.column` decides where cloud is, how tall and how dark, for both styles. Blocky draws the
  columns as boxes; volumetric uses them as the density of a soft 3D cloud.
- **Cloud map** (`CloudMap`, worker, every 2 s): 512 x 512 columns of 16 blocks (8,192 blocks wide) with deck height, thickness,
  anvil and darkness. A column always has the same texel (the map wraps around), so nothing shifts when the player moves.
  Each frame a small pass blends the old map into the new one and adds the deck height (`CloudBase`); a 64 x 64 map of lowest and
  highest cloud lets rays skip empty air.
- **Density:** inside the column's height, eaten away by tiling 3D noise (`CloudNoise`, 64^3, made once): big billows bend the
  sides and tops, small ones fray the edges. Undersides stay flat.
- **Drawing:** one ray per pixel of a half-size picture, longer steps with distance, stops when it is opaque or hits something.
  At each step a few samples toward the sun (the moon at night) give the shadow inside the cloud: lit and shaded sides.
- **Light:** sun colour by its height (white, orange at sunset, dim blue moonlight), sky light from above, the simulation's
  darkness from below (rain and storm clouds). Far clouds fade into the fog colour.
- **Depth:** rays end at the nearest of the game's depth and Distant Horizons' depth. Going up to full size, each screen pixel only
  uses picture pixels that ended at a similar distance, so blocks keep sharp edges. Sky pixels are drawn before water and glass,
  the rest after (see the DH fade under Gotchas).
- **Long rays:** the steps stretch as a ray uses up its budget, so a ray that skims a deck still reaches the far end.
- **Cost:** all on the graphics card, depends on resolution and not on the weather. Measured 2026-12-11 on the user's PC (RTX 5070
  Laptop) in the test instance at 1920x1080, render distance 12, Distant Horizons on, seed 42, looking up at a storm tower:

  | Clouds | FPS | Cloud GPU time |
  |---|---|---|
  | Volumetric HIGH (default): half size, 128 steps | ~218 | 1.2-1.4 ms (before putting it on the screen) |
  | Volumetric MEDIUM: half size, 80 steps (third size since G2.3.1.12) | ~242 | 0.8 ms |
  | Volumetric LOW: quarter size, 48 steps | ~278 | 0.3 ms |
  | Blocky | ~304 | 0.15 ms |
  | Off | ~323 | |

  The map takes 30-50 ms on the worker every 2 s, its upload 0.3-0.4 ms. Not measured on a slow or built-in graphics card.
- If the graphics card refuses the shaders, the log says so and the blocky clouds are drawn instead.
- **Since 2026-12-12 (G2.3.1.10):** default quality MEDIUM (was HIGH); samples past 1,200 blocks take two fewer light
  samples. Measured 2026-12-12 at the user's settings (Solas V3.9, DH, C2ME, 1920x1080, render distance 12, seed 42 under a
  storm; other test slots were busy, so compare differences, not absolute FPS):

  | Clouds | FPS | Cloud GPU time |
  |---|---|---|
  | Off | 150-160 | |
  | Blocky | ~135 | (reading looked stale) |
  | Volumetric LOW, 4096 | 132-134 | 0.31 ms |
  | Volumetric MEDIUM, 4096 (new default) | 121-122 | 0.90 ms |
  | Volumetric MEDIUM, 2048 | ~121 | 0.86 ms |
  | Volumetric HIGH, 4096 (the user's setting) | 113-118 | 1.46-1.50 ms |
  | Volumetric HIGH, 2048 | ~112 | 1.43 ms |

  Distance hardly matters; the cost is the number of ray steps per pixel. HIGH is not broken, just the dearest: about 2.2 ms
  of a frame against 1.8 ms for MEDIUM. A graphics card at 100% is normal with uncapped FPS; cap FPS to lower its load.
  The far-light-sample change was not measured on its own.
- **G2.3.1.12 (feat/cloud-cost, 2026-12-13): MEDIUM marches one ray per 3x3 screen pixels** (was 2x2; `CloudConfig.Quality`),
  and the light in the march is cheaper, as bits of `Tune` (all on by default; test clients read `cloudtune.txt` in the game
  folder every second): 1 far clouds two fewer light samples (1b9dec2), 2 light reused on every other cloudy sample, 4 one
  fewer once the ray is mostly opaque, 8 light samples skip the small curls, 16 (Java side) MEDIUM at 3x3 instead of 2x2.
  Measured 2026-12-13, slot 1, Solas, 1280x720 uncapped, seed 42 storm overhead at (-1500, 68, 0) yaw -90 pitch -20, MEDIUM,
  median cloud GPU time over ~18 log samples, each setting run twice: all off (as main) 0.67 ms, light savings (15) 0.50 ms,
  all (31) 0.36 ms, i.e. -46%. Blocky in the same view 0.25 ms (the timer moves now). Look: screenshots 31 vs 0 in a storm
  view differ by 0.5/255 on average in the sky (max 7), max 9 along a hill's edge; no cloud over the hills. Temporal reuse was
  not tried, on purpose (see the next line).
- **No smoothing over time** (no frame reuse): that is what makes many volumetric clouds smear or shimmer when moving.

## With a shader pack (G2.3.1.4)
Our clouds are drawn with an Iris shader pack on too, and **the pack lights them**: its sun, sunset and night colours, then its
fog, bloom and tone mapping on top. Volumetric and blocky both work. Code: `PackClouds`, the `Part == 0` path in `compose.fsh`.

- **Why not simply draw our clouds with the pack's cloud program (`gbuffers_clouds`)?** Volumetric clouds have no surface to give it;
  packs fade their clouds out at 400-1,000 blocks (ours reach 4,000); Solas throws away soft edges; Bliss has no such program.
- **What we do instead:** every frame the pack's own cloud program colours two small plain sheets that fill the view: one as the
  sunlit top of a cloud, one as its shaded underside. Our cloud picture keeps sunlight and sky light apart (red and green), and
  `compose.fsh` mixes the two sheets by it. The result goes into the same picture the pack's program draws into.
- **Sheets, in layers:** first our own light, over it the pack's particle program (every pack has one), over that its cloud program.
  A pack whose cloud program draws nothing (see the steps below) is lit by its particle light: right colours, a bit flatter.
- **Volumetric style:** same clouds, same cost, same quality levels. **Blocky style:** the same mesh, drawn with plain OpenGL,
  because Iris blocks other mods' game shaders while a pack is on; the veil inside a cloud is part of `compose.fsh` then.
  Its mesh only knows brightness, so the shader reads from the slope of a face whether it is a top, side or underside.
  The pack's sunlit sheet is brighter than white: blocky uses 60% of it (`packLight` gain), or tops blow out with bloom.
- **Cost** (Solas, 1280x720, seed 42 under a storm, user's PC): no clouds ~258 FPS, ours volumetric HIGH ~193, ours blocky ~215-240.
  Without a pack nothing changed. The game also starts and draws clouds without Iris.
- **Far clouds** let the pack's sky through instead of fading into the game's fog colour, which no pack uses.
- Clouds are drawn **after** water and glass, not twice: the pack paints its sky just before water. So clouds behind glass with only
  sky behind them show through at 70%.
- If it fails, the log says so and the pack's clouds are used.
- **Setting:** `withShaders` OURS (default) / PACK, "Clouds with a shader pack" in the config screen.

### Turning the pack's own clouds off
Otherwise you see both. In the game: Options > Video Settings > Shader Packs, pick the pack, then "Shader Pack Settings". Apply at the end.

| Pack | Turn off | Turn on |
|---|---|---|
| **Solas V3.9** | Atmospherics > Shader Clouds Config > Volumetric Clouds Config > **Volumetric Clouds**: off. Same place > Planar Clouds Config > **Planar Clouds**: off | Atmospherics > Vanilla Clouds Config > **Vanilla Clouds**: on. This is the program that lights our clouds; with it off they look flatter |
| **Complementary Reimagined r5.10.1** | (the next setting replaces its clouds) | Atmosphere > Clouds > **Cloud Style**: Vanilla |
| **Bliss v2.1.2** | Cloud Settings > **Volumetric Clouds**: off | nothing: it has no cloud program, so its particle light is used |

Seen in the test viewer (seed 42, 2026-12-11). **Solas:** the best match, orange sunset clouds, dark storms. **Complementary:** as good.
**Bliss:** works, but storms are paler and bluer, because it brightens dark scenes and its sky light is very blue.

## Settings
Mods list > E-rrain > Config, or `config/earth_terrain-client.toml`, `[clouds]`: `style` VOLUMETRIC / BLOCKY / OFF, `quality`
LOW / MEDIUM / HIGH (blocky: LOW has 32-block columns), `withShaders` OURS / PACK and `distance` (1,536-5,120; volumetric clouds end at 3,896). Applies
while playing. Until 2026-12-11 `quality` was OFF / FAST / FANCY; old values turn into the defaults.
Blocky cost (seed 42, storm over mountains, 1280x720, test PC): ~30,000 quads, build 6-35 ms on the worker every 2 s, upload 0.3-0.9 ms,
per frame 0.03 ms CPU and 0.04 ms GPU. FAST: ~22,000 quads, build 4-12 ms. F3 shows quads, build, upload and draw time.

## Talks to
- **Reads from** [[Weather engine]] (through `WeatherManager.sync`).
- **Beside** [[Weather on the client]]: rain, light and fog.

## Gotchas

- The GPU timer under a shader pack: blocky clouds go through `paintForPack`, which used to return before the timer started,
  so the log repeated the last volumetric reading. Timed since G2.3.1.12.
- **Framebuffer and viewport:** `CloudLayer.render` saves both before a pass and restores them in `finally`. The volumetric
  picture is half or quarter size; a pass that stopped half-way once left that viewport set, and the game drew into the
  lower-left part of the screen (the black area, G2.3.1.11, 2026-12-12).
- **Volumetric and the map:** `coarse.fsh` must stay wider than what `body()` in `march.fsh` can fill (how far columns bend, how far
  tops reach over the column), or clouds get cut off along 128-block squares.
- Noise repeats every 512 / 256 / 128 / 32 blocks. These must divide the map's 8,192, or a seam shows where the map wraps.
- `CloudProgram` uses plain OpenGL: whatever it changes has to be put back (program, framebuffer, sampler, vertex array), because
  the game remembers what it last set.
- Fabulous graphics draws water into a picture of its own: clouds in front of water may look wrong there. Not checked.
- Distant Horizons switches vanilla's Clouds option off, so `DimensionSpecialEffects.renderClouds` never runs. We draw from
  `RenderLevelStageEvent` (after particles) and that option does not affect our clouds. DH's own clouds are hidden through its API.
- DH doesn't write the game's depth buffer: the shader reads DH's depth texture so far mountains cover clouds (`DhBridge`,
  compiled against `src/dhStubs`).
- Clouds reach past the game's far plane (768 blocks at render distance 12): that is why they have their own depth buffer.
- Don't write the clouds' depth into the game's: Distant Horizons fades out everything whose depth is near the end of the loaded
  chunks, and the deck got a see-through ring.
- View bobbing is mixed into the projection matrices (the game's and DH's). Take depth terms as "third row = a x fourth row + b",
  never as single cells: the old way misjudged a mountain at 3,000 blocks by up to 90 blocks on every step.
- `CloudBase.patchAt` and `base()` in `clouds.vsh` must stay the same maths.
- **Iris:** `ShaderInstance`s of mods draw nothing while a pack is on (`allowUnknownShaders=false`); use `CloudProgram`. A pack's uniforms
  we change for the sheets (`viewWidth`, `cloudHeight`, ...) must be put back: Iris only sends them when they change.
- **Iris:** anything drawn before water over the empty sky is painted over by the pack's sky. A pack's sun is ~16 times brighter than white,
  so 3% see-through is visible: thick cloud is rounded up to solid.
- Packs with a lens flare (Solas) still show faint flare spots when the sun is behind a cloud: it only checks for blocks.
- The game's fog does not reach Distant Horizons terrain, so fog can't be used for the inside of a cloud (the veil does it).
- The mesh is hollow and culled: without the veil you see through it from inside.
- Weather only moves while `doDaylightCycle` is on: freezing the time also freezes the clouds' weather (they still drift).
- The simulation's cloud base (100 m-2 km up) is squeezed to 130-390 blocks (`CloudField.clearance`): at full scale an overcast
  sky left the horizon blue.
- The drift is per player, so two players see the same weather but not the same puffs.
- Blocky mesh T-junctions: where a coarse column meets two finer ones (ring borders) or a merged strip meets two in the next row, the shared edge has a vertex on one side only, and the rasteriser leaves pixel cracks: white dashes under a far overcast deck. `CloudMesher.OVERLAP` (1/16 block) grows steady undersides and tops past their edges; the blocky picture is opaque, so the overlap never shows (G2.3.1.5, 2026-12-13).

## State
- Not done: sky light, mist and fog banks (G2.3.1.2); slanted rain and rain curtains (G2.3.1.3).

## History
- 2026-12-10 built (feat/clouds)
- 2026-12-10 first look in game (checker, seed 42): renders, shader compiles, no errors. Cloud base is ~1,100-1,600 blocks above a low valley, so from the ground clouds only show above ~15-20 degrees of elevation (4 km range). Rain cloud looked light grey, not dark. FPS/F3 numbers not measured (no F3 key through the test tools). Weather particles (snow) fill the air at Y 600-2800.
- 2026-12-10 after the first look in game: lower deck, darker rain cloud, veil inside clouds; seen from the ground, from above, inside, with Distant Horizons mountains (check/clouds)
- 2026-12-11 no more jitter (feat/cloud-jitter). Three causes: (1) every 2 s the weather was sampled anew under the drifting
  clouds and up to 45% of the columns jumped 8 blocks at once, (2) view bobbing upset the Distant Horizons depth test while walking,
  (3) columns changed size when the mesh re-centred (about 1% per rebuild). Also: clouds show through glass and water.
- 2026-12-11 volumetric clouds, blocky kept as a setting (feat/volumetric-clouds).
- 2026-12-11 drawn with Iris shader packs on, lit by the pack; setting for ours or the pack's (feat/pack-clouds).
- 2026-12-13 cheaper volumetric MEDIUM: third-size march, cheaper light; 0.67 -> 0.36 ms GPU under Solas at 720p (feat/cloud-cost, G2.3.1.12)
- 2026-12-13 steady blocky faces overlap 1/16 block against T-junction cracks (feat/rain-visuals, G2.3.1.5)
