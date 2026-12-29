# E-rrain (Earth Terrain)

E-rrain is a Minecraft mod for **Java Edition 1.21.1** on **NeoForge**. It replaces the overworld with land that
is worked out the way real land forms: plates raise mountain ranges, rain feeds rivers, rivers and ice wear the rock
down, the sea cuts the coast. A simulated weather system moves over that land, with its own rain, storms, wind and
seasons.

The mod is **in development** (version 0.1.0). There is no release to download yet: you build the jar yourself.

![A sea arch in a high rocky coast](docs/images/sea-arch.png)

*A sea arch, drawn from the generated blocks by a tool in the repository: plain colours, no plants, cut open at the front.*

**Players:** read the [player guide](docs/player-guide.md).

## What is in it now

- **A new world type**, "E-rrain", with a settings screen, eleven presets and a live preview map.
- **A tall world:** from Y -512 up to Y 2031.
- **Land:** long mountain ranges with foothills, plateaus, escarpments, canyons, gorges, mesas, volcanoes, glacier
  troughs and fjords, shaped by different rock types.
- **Water:** rivers that run downhill to the sea, lakes, waterfalls, deltas, floodplains with levees and oxbow
  lakes, and boats that can climb one-block steps in a river.
- **Coasts:** bays and headlands, sea cliffs, coves, sea caves, arches, stacks, chalk cliffs, a shelf that falls away
  gradually, volcanic islands.
- **Climate and biomes** that follow from latitude-like sun zones, wind, rain shadows and height, with ten added
  biomes.
- **Underground:** several kinds of cave, cave rivers, groundwater pools, and ores spread over the whole height.
- **Weather:** clouds, rain, snow, fog, thunderstorms and wind that differ from place to place, and four seasons with
  snow, ice and leaf colours that come and go.
- **Six instruments**, among them a weather station with a radar screen and a three-day forecast. They are only in
  the creative menu and `/give` for now: there are **no crafting recipes** yet.

## What is planned, not built

None of these are in the mod today, and there are no dates for them:

- floods, and player defences against them;
- earthquakes, landslides, mudflows and volcanic eruptions (volcanoes are shapes in the land only);
- crafting recipes for the instruments;
- biome slots that other mods can fill;
- Create and CC: Tweaked peripherals for the weather station;
- more performance work.

The full list is the task board, [`TASKS.md`](TASKS.md).

## Requirements

| | |
|---|---|
| Minecraft | Java Edition 1.21.1 |
| Loader | NeoForge 21.1.268 or newer (1.21.1) |
| Java (to build) | 21 |
| Side | install it on both the server and each player's game |

## Other mods

None of these are required.

| Mod | What happens |
|---|---|
| Distant Horizons | E-rrain hands it far terrain straight from its own maps (setting `far_terrain`). Built against Distant Horizons 3.4.1. |
| C2ME | World generation is written to be safe with chunks made in any order on many threads. It has been run together with C2ME and Distant Horizons. |
| Iris shader packs | The clouds are lit by the pack; a setting switches to the pack's own clouds. |
| Create Aeronautics (with Sable) | The simulated wind pushes airships, and air pressure is stretched to the tall world. The wind push has been tried in game; flying a real airship with it has not been checked. |
| Mods that add ores or structures | Ores added the usual way are spread over the taller world, and structures are fitted to the ground. Not yet tried with many real mods. |
| Mods that add or change overworld terrain or biomes | They do not apply to an E-rrain world: E-rrain makes the terrain and picks from its own list of biomes. Other world types are not changed by the terrain generator. |

## Install

1. Install NeoForge for Minecraft 1.21.1.
2. Build the jar (below) and put it in your `mods` folder.
3. Create a new world with **World Type: E-rrain**. On a dedicated server, set this in `server.properties` before
   the world is first made:

   ```
   level-type=earth_terrain\:earth
   ```

## Known limits

- **Back up your worlds.** While the mod is in development an update can change the terrain generator. Chunks already
  made stay as they were, and new ones next to them may not line up. Start a new world after an update if that matters.
- Making new land is slower than vanilla: each new 8,192-block region takes a few seconds, and a tall world holds more
  blocks. Weather needs some seconds after the first player joins.
- Balance, looks and performance are still being worked on, and much has been checked by tests and map tools more than
  by playing.
- Weather with several players at once has had little testing.
- English only.
- Weather is live and not part of the seed; terrain is fully determined by seed and settings.

## Building

Requires Java 21.

```powershell
.\gradlew.bat build
```

On Linux or macOS use `./gradlew build`. The mod jar is written to `build/libs/`.

`installToPrism` builds and copies the jar into a Prism Launcher instance named `moddev` (give another folder with
`-PprismModsDir=...`):

```powershell
.\gradlew.bat installToPrism
```

## Tests

```powershell
.\gradlew.bat test
```

Unit tests live in `src/test/java` (JUnit 5). The terrain and weather maths (`gen.core`, `weather.core`) are plain
Java and run without Minecraft. `test` is the fast suite; `testAll` runs everything. When several copies of the
repository work on one PC, run them through the queue instead (`python tools/testq.py test test`).

## For developers

- [`TASKS.md`](TASKS.md): the task board, what needs to be made and what is being worked on. New ideas and bugs go in
  its **Inbox**.
- [`vault/`](vault/Home.md): notes on how each system works, a changelog and ideas. It opens as an Obsidian vault.
- [`DESIGN.md`](DESIGN.md): where the code differs from the [spec](terrain-climate-mod-spec.md), and why.
- [`CLAUDE.md`](CLAUDE.md): the workflow the mod is built with. A builder session writes each feature and its tests on
  its own branch, then `mod-checker` and `mod-fixer` agents check and fix larger ones before they are merged. Terrain
  changes are tested together in batches.

## Build problems

**"Plugin [id: 'net.neoforged.moddev' ...] was not found"** or **"PKIX path building failed"**:
antivirus HTTPS scanning is re-signing downloads with a certificate Java doesn't trust.
Add exceptions in the antivirus for the download hosts (`*.gradle.org`, `*.maven.org`, `repo.maven.apache.org`,
`maven.neoforged.net`, `maven.parchmentmc.org`, `api.foojay.io`, `*.mojang.com`, `*.minecraft.net`),
or make Gradle use the Windows certificate store by adding this line to `%USERPROFILE%\.gradle\gradle.properties`:

```
systemProp.javax.net.ssl.trustStoreType=Windows-ROOT
```

or turn off HTTPS scanning in the antivirus.

**Gradle runs on the wrong Java:** if `JAVA_HOME` points to an older JDK, set the folder of your Java 21 in
`%USERPROFILE%\.gradle\gradle.properties`:

```
org.gradle.java.home=C:/path/to/jdk-21
```

## Licence

**All Rights Reserved.** The source being visible does not give permission to copy, change or redistribute it, or
to publish builds of it.

## Credits

Project template: [NeoForge MDK](https://github.com/NeoForgeMDKs/MDK-1.21.1-ModDevGradle).
