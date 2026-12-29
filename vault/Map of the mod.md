---
tags: [overview]
updated: 2026-12-07
---
# Map of the mod

```mermaid
flowchart TD
  seed[World seed + GenSettings] --> plan[Continental plan]
  seed --> pipe[World generation pipeline]
  plan -->|big river valleys carved before erosion| pipe
  pipe --> region[(Region maps<br/>height, climate, flow, lakes, biomes)]
  region --> chunks[Chunk filling]
  plan -->|plan rivers drawn directly| chunks
  region --> biomes[Biome source]
  region -->|mean climate| weather[Weather engine]
  weather -->|cell under each player| client[Weather on the client]
  weather --> instr[Weather instruments]
  weather -.future.-> floods[Floods]
  region -.future.-> floods
  region -.future.-> hazards[Geological hazards]
  chunks -.future.-> under[Underground]
```

## In words
1. **[[Continental plan]]**: from the seed alone, a coarse map of whole continents (256 blocks a cell) with the big
   rivers already solved. Same answer everywhere, so big rivers cross region borders cleanly.
2. **[[World generation pipeline]]**: builds one region (a big square of the world) as 2D maps at 32 blocks a cell:
   base height, [[Oceans]], [[Volcanoes]], [[Climate]], erosion, [[Rivers and lakes]], [[Deltas]], [[Floodplains]], [[Biomes]]; on request [[Flood zones]]. Pure Java, deterministic.
3. **[[Regions and borders]]**: regions are built in the background, saved to disk and blended into their
   neighbours across irregular borders.
4. **[[Chunk filling]]**: when Minecraft asks for a chunk, every column reads the region maps (blended near borders)
   and gets a surface band, deep stone and water. Plan rivers are drawn here directly.
5. **[[Weather engine]]**: a live atmosphere around the players, anchored to the region climate; seasons shift it.
   Its result goes to [[Weather on the client]] and the [[Weather instruments]].

## Rules that hold everything together
- **Deterministic:** same seed + settings = same world, whatever order chunks or regions are made in. The live weather is the exception.
- **`gen.core` and `weather.core` are plain Java** (no Minecraft): unit-testable and runnable headless ([[Testing]]).
- **Generator version:** any change to what generation outputs bumps `RegionStore.GENERATOR_VERSION`, so old region files are refused, not mixed.
