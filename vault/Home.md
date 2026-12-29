---
tags: [home]
updated: 2026-12-07
---
# E-rrain vault

The mod's notebook: how each part works, what is done, how the parts talk to each other, and ideas.
Open this folder (`vault/`) in Obsidian as a vault; links like [[Rivers and lakes]] jump between notes.

- **What to build next and who is on it:** `TASKS.md` (the task board) in the repo root.
- **Why the code differs from the spec:** `DESIGN.md`. **The full spec:** `terrain-climate-mod-spec.md`.
- **This vault:** how things work and fit together, in plain words. How it's kept up to date: [[How this vault works]].

## Start here
- [[Map of the mod]]: every system on one page, and what feeds what.
- [[Changelog]]: what changed, newest first.
- [[Ideas]]: ideas and open questions, yours and the agents'.
- [[Reference bank]]: real-world height maps, cross-sections and landforms to compare generated terrain against.
- [[Biome reference bank]]: real biomes, borders and climate ranges; checks in [[How to check biomes]].

## Systems
**World generation**
- [[World generation pipeline]]: seed to finished region, step by step
- [[Regions and borders]]: the 2D map tiles, saving, seamless borders
- [[Continental plan]]: the big rivers, solved over the whole continent
- [[Rivers and lakes]]
- [[Oceans]]
- [[Volcanoes]]: where plates melt rock, on land and in the sea; shapes, wear, islands
- [[Deltas]]: river mouths that build land into the sea
- [[Floodplains]]: levees, swamps and oxbow lakes beside big slow rivers
- [[Climate]]: sun, temperature, wind, rain
- [[Biomes]]
- [[Chunk filling]]: turning the maps into blocks

**Weather**
- [[Weather engine]]: the live atmosphere, seasons
- [[Weather on the client]]: rain, fog and sky the player sees
- [[Clouds]]: the cloud layer drawn from the simulated weather
- [[Weather instruments]]

**Not started yet**
- [[Underground]] · [[Floods]] · [[Flood zones]] · [[Player blocks]] · [[Earthquakes]] · [[Landslides]] · [[Geological hazards]] · [[Aeronautics wind bridge]] (done: wind push, air pressure)

## Tools
- [[Debug commands and tools]]: `/tc ...`, GenTool, WeatherTool, scans
- [[Test scheduler]]: the queue that runs all tests on this PC
- [[Testing]]: unit tests, headless scans, in game with MCPFabric
- [[Test slots]]: testing in the game · [[Build and install]]: build, Avast, upload days · [[Models and textures]]
