---
status: being checked
tasks: [G5.1.1, G5.1.2, G5.1.3, G5.1.4]
code: [gen/core/GenPresets.java, gen/core/MapPreview.java, client/WorldSettingsScreen.java, client/MapView.java, client/PreviewTiles.java, client/WorldSettingsTexts.java]
spec: ["Presets, config, tooling, testing and milestones"]
updated: 2026-12-28
---
# World creation screen

## What it does
On Create New World, pick World Type "E-rrain" and press **Customize**. Sliders set every world-generation setting, a
Preset button picks one of the spec's eleven presets (Rolling hills, Alpine, Fjords, ...), and a map on the right shows
height, temperature, rain or biomes for the current seed and settings. Drag the map to pan, scroll to zoom. Done saves
the settings into the world; they can't change afterwards.

## How it works
- `GenPresets` (plain Java): one `Slider` per `GenSettings` field (label, range, step, page Terrain / Climate / Water /
  Grid; cell size, region size and wind spin are fixed choices) and the `PRESETS` map of overrides from the spec table.
  `match()` names the preset the settings equal, else the screen shows "Custom".
- `WorldSettingsScreen` is registered with NeoForge's `RegisterPresetEditorsEvent` for `earth_terrain:earth`. Done calls
  `updateDimensions` and replaces the overworld generator with a new `TerrainChunkGenerator(biomeSource, settings)`.
  The settings travel in the generator codec (`"settings": {...}` in level.dat), so they are saved with the world and
  hashed into region files as before. An untouched world keeps `"settings": {}` = `GenSettings.DEFAULT`, today's world.
- `MapPreview` runs the normal `RegionPipeline` on two single background threads (low priority): **coarse** tiles at
  64 blocks/cell on 4,096-block regions first, then **fine** tiles at the chosen settings once zoomed in below 40
  blocks/pixel (at most 4 visible). Each tile keeps ARGB pixels of the inner region for the four layers
  (`MapExport.render`). A settings or seed change clears both queues and all tiles; the screen waits 300 ms after the
  last slider move before asking.
- `MapView` (plain Java) holds the map's arithmetic: pan, zoom about the cursor (2 to 96 blocks/pixel), which tiles are in
  view (nearest the centre first). Zooming out stops where the map would touch more than 5 x 5 coarse tiles, so on a
  large window it stops earlier. The centre stops at the world border (30,000,000).
- `PreviewTiles` asks `MapPreview` for one tile per grid at a time, always the one nearest the centre of the view as it is
  now. After a settings change it starts a fresh `MapPreview`, so the first new tile doesn't wait for a region of the old
  settings (that one can't be stopped). At most one old preview is left finishing; a further change meanwhile waits as before.
- Texts: all in `en_us.json` under `screen.earth_terrain.world_settings.`; `WorldSettingsTexts` builds the keys. The names in
  `GenPresets` stay the English source. `WorldSettingsTextsTest` fails when a new slider, page or preset has no text.
- Seed: the screen reads the seed field of the Create World screen. An empty field means a random seed chosen at
  creation, so the map is only a sample then (the screen says so).

## Talks to
- **Reads from** [[World generation pipeline]]: `RegionPipeline.generate`, `MapExport` layer colours.
- **Feeds** [[Regions and borders]]: the `GenSettings` the world is built with (settings hash in region headers).

## State
- Works: sliders, presets, preview (unit tests `GenPresetsTest`).
- Being checked: the screen in game, a world made with a preset.
- Known problems: a coarse tile takes ~2-3 s cold (the pipeline has fixed costs: plan, climate), so the first map
  appears after a moment. Coarse tiles differ in detail from the real world (other cell size); fine tiles match.

## Gotchas
- Preset values must sit on slider steps, or touching nothing would turn a preset into "Custom" (test checks it).
- Textures are `DynamicTexture`s registered per tile and layer; they are released on every settings change and when
  the screen closes.
- The Done button reuses the old generator's biome source; `TerrainChunkGenerator`'s constructor writes the new
  settings into it.
- Checked in game 2026-12-12 (seed 8675309): map appears in a few seconds, picking a preset or moving a slider shows
  "Custom"/the preset name and regenerates the map; a world made with "Rolling hills" has maxMountainHeight 450 in
  level.dat and low hills near spawn; a world made without pressing Customize has no `settings` key on the overworld
  generator (default).
- Layout nit: the "Seed ..." line above the map overlaps the Page button at small window sizes.
- **Time after a slider change** (2026-12-28, G5.1.4; four tiles of each grid, mountain height 1,900, change made while the
  old map was still being built, two runs without the game): last fine tile after 5.1 / 6.1 s before, 3.9 / 4.4 s now; first
  fine tile 3.1 / 4.2 s before, 2.2 / 2.8 s now. The ~10 s was seen in game and has not been measured there again. Fixed in
  the screen: waiting for the old region, and tiles that had been scrolled away. What is left lies in `gen/`:
    - the continental plan is built anew after each change, and twice, by the coarse and the fine `WorldNoise` (about
      0.6 and 0.7 s warm, 1.5 s cold). Idea: let the coarse grid use the fine grid's plan. `ContinentalPlan` reads the cell size only at river mouths
      (`GRADED_MOUTHS`), so the coarse map would change a little there;
    - `RegionPipeline.generate` can't be stopped. Idea: pass a "cancelled" check, looked at between stages and erosion passes;
    - fine tiles (0.4-1.1 s each without the plan) are built one after another. Idea: two threads for fine tiles if memory allows.
- Fine tiles are only asked for when at most 4 are in view: a map that touches 6 or 9 regions keeps the coarse ones there.
- Testing it: the test viewer has UI control off; to drive the Create World screen via the bridge, edit the instance's
  mcpfabric.config.json (enableUiControl, enableMenuUiControl = true) after `testenv.ps1 client` and relaunch the instance
  through Prism (testenv rewrites that config on every `client`).

## In-game check (to do, G5.1.4)
Viewer only, no world needed: Create New World, seed 8675309, World Type "E-rrain", Customize.
1. Every text reads as normal English, no `screen.earth_terrain...` key anywhere: title, all four pages, all presets, Wind spin
   (from seed / right / left), the map layers, the line with the seed (also with an empty seed field).
2. Drag the map: the place under the cursor stays under it. Coordinates in the corner of the map stay the same while dragging.
3. Scroll over a coast: the coast stays under the cursor, in and out. Zoomed out as far as it goes, the map still fills.
4. Let the map fill, move Mountain height, and time it until "Generating map..." goes: the middle fills first. Then move the
   slider again while it is still working: old tiles never come back.
5. Large window at GUI scale 1: the map shows tiles (before 2026-12-28 it stayed empty).

## History
- 2026-12-28 Translation keys, tested map arithmetic, no waiting for old tiles, no empty map when zoomed out or in a large
  window (feat/world-screen-texts, G5.1.4)
- 2026-12-12 Built: sliders, presets, map preview (feat/worldscreen)
