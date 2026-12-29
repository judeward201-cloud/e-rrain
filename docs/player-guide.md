# E-rrain player guide

For Minecraft Java Edition 1.21.1 with NeoForge. The mod is in development, so things here can change. What it needs
and how to install it: [README](../README.md).

- [Making a world](#making-a-world)
- [The land](#the-land)
- [Rivers, lakes and waterfalls](#rivers-lakes-and-waterfalls)
- [Coasts](#coasts)
- [Underground](#underground)
- [Weather and seasons](#weather-and-seasons)
- [Instruments](#instruments)
- [Commands](#commands)
- [Settings files](#settings-files)

The pictures are not screenshots: a tool in the repository draws the generated blocks in plain colours, without trees
or other plants, and the land in them is cut open at the front.

## Making a world

1. On **Create New World**, set **World Type** to **E-rrain**.
2. Press **Customize** to open the settings screen, or leave it alone for the default world.
3. Pick a preset or move sliders. The map beside them shows **height, temperature, rain or biomes** for your seed.
   Drag to pan, scroll to zoom. The first map takes a moment.
4. Press **Done** and create the world. **These settings cannot be changed afterwards.**

If the seed field is empty, a random seed is chosen when the world is made, so the map is only a sample. Type a seed to
keep what you see.

**Presets:** Default, Welsh valleys, Alpine, Fjords, Frozen north, Desert continent, Monsoon, Tropical archipelago,
Rolling hills, Rain shadow, Patchwork. Changing a slider shows the preset as "Custom".

**Sliders:**

| Page | Settings |
|---|---|
| Terrain | Land amount, Mountain height (300-1900, default 1500), Peak sharpness, Rock strength, Glacier carving, Erosion passes |
| Climate | Sun zone size, Warmth, Ocean moderation, Cooling with height, Wind spin, Wind turn, Wind carries heat, Ocean humidity |
| Water | River carving, Source spacing, Source threshold, Lake evaporation |
| Grid | Cell size, Region size (how finely and in what pieces the world is worked out; leave them unless you are experimenting) |

A dedicated server has no settings screen: `level-type=earth_terrain\:earth` in `server.properties` gives the default
settings.

## The land

The world reaches from **Y -512 to Y 2031**, so mountains can be far higher than in vanilla. Nothing is placed by
hand: shapes come out of the plate map, the rock and the wear on it.

- Long mountain ranges with foothills, plateaus and escarpments, rolling hills and plains.
- Different rock: hard beds stand out as cliffs, ledges and mesas; soft rock wears into wide valleys. Chalk, sandstone,
  volcanic rock and others each look different, and ores favour some of them.
- Canyons and gorges (not on every doorstep), glacier troughs and cirques.
- Volcanoes: steep cones and broad shields, some with a crater lake. They do not erupt.
- Climate comes from bands of stronger and weaker sun, height, wind and the sea. Land behind a range is drier.
- Biomes are vanilla's plus **Alpine Tundra, Temperate Rainforest, Cold Steppe, Floodplain Forest, Mediterranean
  Scrub, Boreal Bog, Salt Marsh, Kelp Forest Shelf, Coral Shelf and Cloud Forest**.
- Villages, temples and other structures are moved or left out so that they fit the ground.

![A river winding along the foot of a mountain](images/mountain-river.png)

## Rivers, lakes and waterfalls

- Rivers start in wet high ground, wind down their valleys and reach the sea; lakes fill hollows and drain out of them.
- Big rivers have levees, swamps, oxbow lakes, gravel bars and islands, and can end in a delta with several mouths.
- **Boats climb a one-block step** in the water, slowly, so you can follow a river up from the sea. Falls and steps of
  two or more stop you. Both the server and your game need the mod for this.
- Waterfalls are mostly on smaller streams, some stepping down over hard beds, a few with a cave behind. Rare giant
  falls stand on big rivers, each with a way to walk round.
- Spray and a roar mark a fall, including ones you build yourself.
- Cold rivers freeze over.

Some rivers still look odd, for example too straight on mountainsides.

## Coasts

The shape of a coast depends on its rock. Soft rock wears back into bays and beaches. Hard rock stands as headlands and
cliffs with coves, sea caves, arches and stacks. White chalk coasts have coves and pillars. Cold mountain coasts can
have fjords. The sea deepens gradually in front of most coasts, with kelp or coral on warm and cool shelves, and there
are volcanic islands and underwater volcanoes.

![White chalk cliffs with a pillar standing off them](images/chalk-coast.png)

![Sea stacks off a high coast](images/sea-stacks.png)

## Underground

- **Caves** of several shapes: tunnels, chambers, cracks and shafts, with entrances at the surface. Some areas have
  many, some none. Lush caves, dripstone caves and the deep dark occur.
- **Cave rivers** are uncommon: a sinkhole leads down to a stream you can follow on foot or by boat to a cave lake.
  Some surface streams run into them.
- **Groundwater** stands in pools where the land above is wet. Very deep caves (about Y -490 and below) hold lava.
- **Ores** are spread over the whole height, from the deep floor to high in the mountains, including ores from other
  mods that add them the usual way.

## Weather and seasons

In an E-rrain overworld the game's single rain switch is replaced by a simulation. Weather forms, moves and dies, so
it can rain in one valley and be dry over the hill. Other dimensions and world types keep vanilla weather.

- Rain or snow depends on the temperature where you stand; high up it snows.
- Fog, overcast skies, thunderstorms and wind that is stronger and differs higher up.
- The weather acts on the game: fire goes out, farmland gets wet, cauldrons fill (with powder snow in the cold),
  lightning strikes, you can sleep through a storm, and fishing and mobs notice.
- **Seasons:** the year starts in spring and is **96 Minecraft days** by default (24 per season). Winter brings the
  snow line down and freezes water; spring takes it back up. Snow you shovel away stays away until it snows again, and
  plants under the snow come back. Leaf and grass colours change.
- **Clouds** follow the simulated weather, soft ("volumetric") or blocky, or off.

`/weather clear`, `rain` and `thunder` work, with or without a duration; with a duration the weather holds that long.
The gamerule `doWeatherCycle false` freezes the weather.

## Instruments

There are **no crafting recipes yet**. Get them from the creative menu (Redstone Blocks or Functional Blocks tab) or
with `/give @s earth_terrain:<name>`.

Each instrument reads the weather where it stands, every 2 seconds, and gives a **redstone signal from 0 to 15** on all
sides (also to a comparator). Use it to see the reading.

| Block | ID (`earth_terrain:`) | Reading | Signal |
|---|---|---|---|
| Barometer | `barometer` | air pressure, its change in 3 hours, a short outlook | 970 hPa = 0, 1040 hPa = 15 |
| Anemometer | `anemometer` | wind speed and direction | 1 per 2 m/s, 15 from 30 m/s |
| Thermometer | `thermometer` | temperature | -20 °C = 0, 40 °C = 15 |
| Rain Gauge | `rain_gauge` | kind and strength of rain or snow, snow depth | 0 when dry, stronger = higher |
| Weather Station | `weather_station` | opens a radar screen | warning level |
| Storm Siren | `storm_siren` | warning level | 15 and a wail when the warning level is 8 or more |

The **weather station** screen shows rain, cloud, land and sea around it (3, 8 or 16 km from the centre), with the
station's readings. Its **Forecast** button gives the next 3 days: low and high temperature, wind, chance of rain or
snow, thunder, and how sure it is. Treat it as a forecast: the first day is the useful one, and it says rain a bit more
often than rain comes.

The warning level rises with thunderstorms, fast-falling pressure, gales, blizzards, freezing rain and hail.

## Commands

The `/tc` commands need cheats or operator rights (level 2).

| Command | What it does |
|---|---|
| `/tc info` | what the generator knows about where you are |
| `/tc weather` | the weather here, the nearest rain and the forecast |
| `/tc weather storm` | brings a storm past you |
| `/tc weather forward <hours>` | moves the weather ahead without changing the time of day |
| `/tc weather wind <speed> <toward>` / `wind off` | holds the wind (m/s; degrees, 0 = north, 90 = east) / releases it |
| `/tc season set <day or season>` | jumps to a day of the year, or to the middle of spring, summer, autumn or winter |
| `/tc locate entrance` (or `mouth`, `sinkhole`) | the nearest cave entrance |
| `/tc locate cave_river` | the nearest cave river |
| `/tc map <layer>`, `/tc map weather <layer>` | writes map images to files |
| `/tc region status`, `/tc genspeed` | how world generation is doing |

Vanilla's `/locate biome` and `/locate structure` work as usual.

## Settings files

In the game folder's `config/`. The client and Distant Horizons settings are also in the mod's config screen (Mods
list, E-rrain, Config).

**`earth_terrain-server.toml`** (a world's `serverconfig` folder can override it)

| Setting | Default | Meaning |
|---|---|---|
| `weather.yearDays` | 96 | length of the year in days (8-2000); read when the world starts |
| `weather.seasonalSnow` | true | snow and ice come and go with the weather |
| `weather.maxSnowLayers` | 3 | deepest snow on flat ground (1-7); drifts can be deeper |
| `shipWind.enabled` | true | wind pushes Create Aeronautics ships (needs Sable) |
| `shipWind.forceFactor` | 1.0 | strength of the push (0-20) |
| `shipWind.shelterFactor` | 1.0 | how much walls and hills shelter a ship (0-1) |
| `shipWind.turbulenceFactor` | 1.0 | strength of gusts (0-2) |

**`earth_terrain-client.toml`**

| Setting | Default | Meaning |
|---|---|---|
| `clouds.style` | VOLUMETRIC | VOLUMETRIC, BLOCKY or OFF (vanilla clouds). The game's own Clouds option does not affect these. |
| `clouds.quality` | MEDIUM | LOW for slower graphics cards |
| `clouds.distance` | 4096 | how far clouds are drawn, in blocks (1536-5120) |
| `clouds.withShaders` | OURS | with a shader pack: these clouds, or PACK for the pack's own |
| `waterfalls.mist`, `waterfalls.sound` | true | spray and roar at waterfalls |

**`earth_terrain-common.toml`** (only matters with Distant Horizons)

| Setting | Default | Meaning |
|---|---|---|
| `distant_horizons.far_terrain` | E_RRAIN | E_RRAIN: fast far terrain from the mod's maps. DISTANT_HORIZONS: Distant Horizons builds real chunks (slower, exact). Applies when a world loads; far terrain already made stays. |
| `distant_horizons.trees` | true | show forests on the far terrain |
