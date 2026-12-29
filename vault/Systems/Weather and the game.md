---
status: testing
tasks: [G2.2.5, G2.2.5.1]
code: [weather.GameWeather, weather.core.SurfaceWeather, mixin.LevelMixin, mixin.ServerLevelMixin, mixin.FireBlockMixin, mixin.MonsterMixin, mixin.WeatherCheckMixin, mixin.DaylightDetectorBlockMixin, mixin.PhantomSpawnerMixin, mixin.MobMixin]
spec: ["Weather simulation, seasons and natural hazards"]
updated: 2026-12-22
---
# Weather and the game

## What it does
The simulated weather ([[Weather engine]]) decides what rain and thunder do in our overworld: putting out fire, wetting
farmland, filling cauldrons, fishing, mobs, lightning, sleeping. Vanilla's own rain and thunder are off there. Other
dimensions and world types keep vanilla weather.

## How it works
- `GameWeather` is the one place the mixins ask. Its answers read an immutable copy of the last finished step
  (`SurfaceWeather.Snapshots`, renewed every 2 s) through a volatile field: any thread may ask (C2ME), nothing waits.
- **Rain at a place:** precipitation over 0.02, a precipitation type in the block's cell, below the cloud top, and
  `PrecipKind` says rain (not snow) at that height's temperature. This is the rule the client draws by, so what you
  see is what counts. `WeatherSync.tempC` is now the temperature at the player's height, to make both agree on slopes.
- **Thunderstorm at a place:** `SurfaceWeather.thunders`: instability over 8 and precipitation over 0.5, where the
  client's thunder darkness starts.
- **No grid there** (forced chunks far from every player, or the first seconds of a world): dry, no thunder.
- **Cost:** 30 ns a check with 1 grid, 75 ns with 8 (measured 2026-12-19, `GameRulesWeatherTest.aRainCheckIsCheap`). The
  sky and height tests after it run only where it rains, as in vanilla.

### Which call decides what (1.21.1, NeoForge 21.1.268)

| Effect | Vanilla asks | Ours |
|---|---|---|
| Rain and thunder timers | `ServerLevel.advanceWeatherCycle` | Stopped just before it changes the level's rain: `rainLevel` and `thunderLevel` stay 0, no packets. The timers in the world data go on, because the other dimensions follow them |
| Fire goes out, spreads less | `FireBlock.tick`: `isRaining`, then `isRainingAt` on 5 blocks | `isRaining` counts as true, so the place decides |
| Farmland, fishing, leaves dripping | `isRainingAt` | `Level.isRainingAt` mixin |
| Burning mobs and players, endermen, blazes, wolves, riptide, conduits, arrows on fire | `Entity.isInRain` -> `isRainingAt` | same mixin |
| Cauldrons | `ServerLevel.tickPrecipitation`: `isRaining`, then the biome's `getPrecipitationAt` | Falls at the place; water or powder snow by the simulated temperature |
| Snow layers and ice | `tickPrecipitation`: the biome's `shouldSnow`, `shouldFreeze` | Off, `SeasonalSurface` lays both. With `seasonalSnow = false` vanilla's biome rule, while it falls at the place |
| Lightning | `ServerLevel.tickChunk`: `isRaining`, `isThundering`, 1 in 100,000 per chunk and tick, `isRainingAt` | The struck block must also stand under a thunderstorm |
| Monsters by day in a storm | `Monster.isDarkEnoughToSpawn`: `isThundering` | Thunderstorm at that block |
| Sleeping by day | `ServerPlayer.startSleepInBed`, `Player.tick`: `isDay` (sky darkness) | NeoForge's `CanPlayerSleepEvent` and `CanContinueSleepingEvent`: allowed under a thunderstorm, with vanilla's monster check |
| Channeling, loot, advancements, data packs | `WeatherCheck.test`: `isRaining`, `isThundering` | The place in the loot context, if it has one |
| Daylight detectors | `DaylightDetectorBlock.updateSignalStrength`: `getSkyDarken` | Under a thunderstorm: the darkness vanilla's storm gives (`SurfaceWeather.stormDarken`, 5 at noon). Rain alone changes nothing |
| Phantoms by day in a storm | `PhantomSpawner.tick`: `getSkyDarken` once, then each player | The storm's darkness if any player is under one, then only for the players under it |
| Phantoms burning | `Mob.isSunBurnTick`: `isDay` | Not under a thunderstorm (also where it snows) |
| Bees, foxes, pandas, lightning rods hit by a trident | `isRaining` / `isThundering` only | The answer without a place, below |
| `/weather` | `setWeatherParameters` | Replaced, below |

### `isRaining()` and `isThundering()` have no place
In our overworld they answer **"over any player there"**. Always "no" would break everything that asks it first and the
place second (lightning, other mods); "anywhere on the grids" would be true nearly always (8 km of weather), and bees
would never fly. Things only tick near players, so for one player it is simply "here". With players far apart, one
player's rain also keeps the other's bees home.

`getRainLevel` and `getThunderLevel` stay 0 on the server, so sky darkness there, and with it `isDay`, follows the clock only:
otherwise one player's storm would make night for everybody.

### Sleeping
Sleeping moves the clock, and the simulation steps through the skipped hours, so a storm has moved on by morning (tested:
half a day after `/weather thunder` no thunder is left). It may still rain: the morning's weather is whatever comes.

### `/weather`
Without a duration it changes the simulation around the player once (`WeatherGrids.order`), and the weather goes on by itself:
- `clear`: removes the lows that reach the place, dries the air for 8 km. Dry at once, for over 20 minutes in the tests.
- `rain`: cloud within 2 km and a low over it. Rain within 2 s, for 8-12 minutes; snow where it is cold.
- `thunder`: the same cloud plus the low of `/tc weather storm`, and cold air aloft (`AtmosphereGrid.unsettle`: instability 7
  before the storm adds its own, below the 8 where hail starts). Thunder within 2 s, for 3.5-5 minutes, also in the cold:
  cold air is stable by itself, and cold air aloft is how real thundersnow starts. Tested from -25 to 16 °C.

From another dimension the command is vanilla's.

**With a duration** (G2.2.5.1) the weather is held for all of it (`WeatherGrids.Hold`), then fades out over 3 minutes:
- After every step `AtmosphereGrid.hold` limits the air around the place: `clear` caps cloud, rain and humidity within 8 km; `rain`
  keeps cloud water up and the instability below thunder within 2 km; `thunder` keeps cloud, cold air aloft and instability up.
  Full strength in the inner two thirds, fading to the edge, so no wall of weather stands there.
- It goes along with the player it was asked for (nearest player for the console); `execute positioned` elsewhere holds it at that place.
- The time is weather time: a night slept through counts. Several players can each hold their own; a new command ends the held
  weather in its reach (the last one wins), also one without a duration.
- Saved at the end of `weather.dat`. Files without it load as before, and older versions of the mod ignore it.
- Cost: 1.2 ms a step without held weather, as before, and 1.6 ms with it (one player, 2026-12-23, shared computer).
- In hot, wet air (28 °C) it can thunder on for up to 15 minutes after the end, no longer than after a one-time `/weather thunder` (`HeldWeatherLongTest`).
- `/tc weather` shows what is held and for how long. Rejected: giving the one-time push again and again (gusts and jumps each time).

### `doWeatherCycle false`
The weather stays exactly as it is (`WeatherGrids.standStill`): clouds, rain, temperature, snowpack. The date goes on, and when the rule
is true again the weather goes on from there, without catching up on the time it stood still.
- `/weather` still works: only the order runs, for 10 s of weather time, and then stays. A duration counts from when the weather moves again.
- New ground (walking on, a player far away) gets 5 minutes of weather of its own once; all other cells are put back.
- With `doDaylightCycle false` the weather stands still too, as before, and `/weather` now works there at once in the same way.
- `/tc season set` and `/tc weather forward` move only the date while the weather is frozen (they say so).

### On the client
`Level.isRainingAt` answers from the synced weather (`GameWeather.client`, set by `ClientWeather`). The server sends no
vanilla rain any more, so vanilla's rain can't be drawn next to ours ([[Weather on the client]]).

## Talks to
- **Reads from** [[Weather engine]]. **Next to** [[Weather on the client]] (same rain rule) and `SeasonalSurface` (snow, ice).

## State
- Built, unit tested and seen in game (2026-12-19, seed 42, checker): fire out, farmland wet and cauldron water in warm rain; snow, powder snow and a burning zombie in cold rain; lightning under thunder; bed works by day only under a storm (morning: storm gone); Nether /weather leaves the overworld dry; a minecraft:normal world keeps vanilla /weather. Not looked at: rain drawn twice (one screenshot over sea shows one set of streaks).
- Thunderstorms stand over a place 0.2-2% of the time (`runWeatherTool`, seeds 42 and 12345, spring and summer). Under one, lightning
  strikes about every 10 s within a simulation distance of 10 chunks (vanilla's rate).
- Held and frozen weather, detectors and phantoms (2026-12-22): unit tested. Seen in game 2026-12-23 (seed 42, 896,1000): thunder held for its duration, held again after a restart, frozen weather unchanged over 20 s, `/weather clear` works while frozen, a detector at noon reads 14 clear and 9 under a storm. Not seen: phantoms, a hold following a moving player.

## Test plan (in game)
One slot, server and one viewer, a new E-rrain world, daytime (`/time set 6000`). "now" = within ~5 s.
1. The log has no mixin error; the weather has started (`/tc weather`).
2. `/weather clear`: dry now. Set planks on fire: they burn on. `execute in minecraft:the_nether run weather rain`: our overworld stays dry.
3. `/weather rain` (warm place): rain drawn once, not doubled. Fire on planks goes out; with `/gamerule randomTickSpeed 1000` dry
   farmland gets wet without water near and a cauldron fills with water. A zombie with no helmet in the open doesn't burn.
4. The same on a cold place (below -1 Â°C in `/tc weather`): snow drawn, the cauldron fills with powder snow, a zombie burns.
5. `/weather thunder`: with `randomTickSpeed` back at 3, a bed works by day, and in the morning the storm is gone. Lightning within a few
   minutes (or `/tick sprint 2400`). `/weather clear`: the bed says no by day again.
6. A normal (not E-rrain) world: `/weather rain` and `/weather thunder 100` work as in vanilla.
7. `/weather thunder 600s` (vanilla units are t, s, d; there is no m): a daylight detector in the open at noon drops from 15 to about 10, one far away (or after `/weather clear`)
   doesn't. `/tc weather` says "held by /weather". Fly 3 km: the storm comes along. Restart: still held.
8. `/gamerule doWeatherCycle false`, then `/weather rain`: rain within ~5 s, and it stays, also after `/time add 3d` and a restart. Walk 2 km: no
   hard edge in the clouds. Rule true again: the weather moves on.
9. Phantoms by day: `/weather thunder 1d`, noon, a player without sleep for 4 days (`/tick sprint 6000`): phantoms come and don't burn.

## Gotchas
- Freezing the day clock (doDaylightCycle false) freezes the weather simulation too.
- Worlds that already had `doWeatherCycle false` (it did nothing before 2026-12-22) now stand still.
- Fixed 2026-12-19: SeasonalSurface.fill overflowed (layers + Integer.MAX_VALUE) when a chunk with snow loaded and crashed the server.
- A mixin whose target is missing stops the game at start: `MixinTargetsTest` checks every target against the game's classes.
- The mixins are the mod's first; they use MixinExtras (comes with NeoForge) so other mods can change the same calls.

## History
- 2026-12-22 durations hold, doWeatherCycle freezes, storms reach daylight detectors and phantoms (feat/weather-commands, G2.2.5.1)
- 2026-12-20 `/weather thunder` works in cold, stable air; message for a frozen clock (feat/weather-command-msg, G2.2.5.2)
- 2026-12-19 first version (feat/weather-game, G2.2.5)

