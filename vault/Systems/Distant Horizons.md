# Distant Horizons (far terrain)

**State:** built 2026-12-17 (G5.6.1, `feat/dh-terrain`), waiting for the terrain batch check in game.

## How it works
- Optional: `EarthTerrain.serverAboutToStart` calls `compat.dh.DhTerrain.register()` only when the mod `distanthorizons` is loaded. Compiled against `src/dhStubs` (signatures of DH 3.4.1), never in the jar.
- On DH's level-load event, for a `ServerLevel` whose generator is `TerrainChunkGenerator`, it registers `DhGenerator` as DH's world generator override (return type `API_DATA_SOURCES`).
- `DhGenerator.generateLod` fills a DH data source: one `FarColumn` per data column, sampled at the column centre (a coarse LOD costs one sample per column, not the chunks under it). Runs go top down, touching, down to the world floor (DH rejects gaps and overlaps).
- `gen.chunk.FarColumn` (plain Java, unit-tested in `FarColumnTest`): surface height and water from [[Chunk filling]]'s `ColumnSampler`, surface layers from `Surface` (through `FarBlocks`), then stone/deepslate. Forests: a 3-block run of the biome's leaves 4-6 blocks up over part of the ground (4x4-block cells, share by biome), only for the colour from afar.
- Snow and ice (G5.6.6): in biomes the freeze feature calls cold (`ClimateFreezeFeature.cold`), the top water block is ice, and a snow layer lies on the ground between tree crowns, except cliffs (`GroundSnow.farLayers`, from the slope only). Only the permanent cover: snow the weather lays in winter shows far away only where DH has seen the loaded chunks.
- **One setting** (G5.6.5; `config/earth_terrain-common.toml`, `[distant_horizons]`, also in the mod's config screen): `far_terrain = E_RRAIN` (above, default) or `DISTANT_HORIZONS` (no override: DH runs the real chunk generator, slow and exact). `trees = true` belongs to E_RRAIN. Read when a world loads.
- Old files are rewritten at start, before NeoForge would drop the old keys (`DhOldConfig`, plain Java, `DhOldConfigTest`): `quality = FULL` becomes E_RRAIN (it read like "better", not "off"), `enabled = false` becomes DISTANT_HORIZONS (it said so).
- **Which one is active:** `DhStatus` holds what DH really got (also "could not take over"). A chat line says it on joining, to the singleplayer owner and operators; the log says it when the world loads.
- **`/tc far <x> <z> <chunks>`** (`debug.FarCompare`) compares far columns with real chunks per biome: ground height, ground block, leaf cover and height, snow. It makes those chunks; works on a server without a viewer.

## Gotchas
- **Heights are relative to the world floor.** `DhApiTerrainDataPoint` bottom/top Y count from the level's min height (0 = y -512 in the tall overworld): `FullDataSourceV2.setApiDataPointColumn` converts with offset 0 and `FullDataToRenderDataTransformer` adds `getMinHeight()` when rendering (DH 3.4.1 bytecode). Passing absolute Y put far terrain 512 blocks too high and gave the bottom run negative heights (corrupt packed data: pillars, tendrils).
- DH's `generateLod` arguments are read as (chunk min x, chunk min z, lod x, lod z, detail, ...) and a data column as `1 << detail` blocks wide: if far terrain comes out shifted or scaled in game, check this first.
- Wrappers: `wrapperFactory.getBlockStateWrapper(new Object[]{BlockState})`, `getBiomeWrapper(new Object[]{Holder<Biome>})`, cached per block and biome.
- API validation is off (`runApiValidation` false) for speed; turn it on to debug data DH rejects.
- DH keeps far terrain it already made (in the world's DH database): changes here show only in new worlds or land DH has not made yet, or after deleting the DH data.
- No caves, ores or structures in far terrain, by design.

- **No snow on far tree crowns.** DH gives the whole run under a snow layer the snow's colour (`tintWithAvoidedBlocks`), so snowy leaf columns came out as white tower blocks. Putting the white in a run of its own (leaves over leaves, or a snow block on leaves) still left the sides white in one direction; why is not known. A crown is therefore always one run of leaves, and in cold biomes the snow lies on the ground between crowns.
- To look at a change on a test server, stop the viewer and delete its `Distant_Horizons_server_data` (check it is gone: the file stays locked a few seconds), else DH shows its old copy.
- Forest density comes from `FarColumn.treeCover`; when a biome's trees change, measure again with `/tc far` well inside the biome (locate finds its edge).

## History
- 2026-12-21 (G5.6.5): one setting instead of `enabled` + `quality`, message in game, `/tc far`. Measured on seed 12345: ground heights equal in nearly every column (worst mean 0.15), ground block the same in 75-100% (rest: podzol, disks and ores placed by features). Far forests were too dense (birch 62-71% under leaves against 18-50% real, taiga 67-77 against 41-53, temperate rainforest 69-92 against 33-53), so cover now follows the real chunks.
- 2026-12-20 (G5.6.6, user): snow and ice on far terrain in cold biomes; before, only snow-block ground high up was white.
- 2026-12-19 overhangs (G1.9.8, [[Chunk filling]]): far columns have the same tops, solid below (no gap).
- 2026-12-17: first version (G5.6.1).

- 2026-12-18 (terrain batch 3 check): server and viewer start with DH 3.4.1, no earth_terrain errors. Looking at it was inconclusive: no log line says the override is used, and at (3984,8112) (surface y 479) the DH view showed tall white pillars and floating cave tendrils that later gave way to real chunks. Offset and scale not confirmed; check at a flat low spot. Gotcha: 'positioned over world_surface' fails (resultValue 0) where chunks are not loaded; y 170 at that spot is inside rock.
- 2026-12-18 (G5.6.3, user: "DH is broken"): cause found in DH 3.4.1 bytecode, `DhGenerator` passed absolute Y; fixed to Y - minY. Not seen in game yet: no memory for a viewer (1.2 GB free), check far terrain lines up with real chunks next time a slot is free.
- 2026-12-18 (G5.6.4): FAST trees no longer a 3-block leaf slab floating over air (it cast odd shadows and looked unlike loaded chunks); the top block becomes leaves on forest cells instead.
- 2026-12-18 (G5.6.4 follow-up, user chose "raised canopy"): forests are solid leaf columns from the ground up 6-8 blocks, no air gap.

- 2026-12-18: setting `distant_horizons.enabled` (config/earth_terrain-common.toml, also in the mod's config screen): false leaves DH alone, so it generates far terrain itself, like quality FULL (user request). DhTerrain logs when it is off.
- 2026-12-18 Gotcha: with `distant_horizons.enabled = false` DH's own generation logs 'Unknown Chunk Generator ... may fail' and showed no LODs in the user's game, with no errors. After the user changed DH's own settings (suggested: `limitIfServerUnhealthy = false`, `chunkGeneratorMode = SURFACE` in DistantHorizons.toml) LODs worked. Mention this in the setting's comment next time DhConfig changes.
