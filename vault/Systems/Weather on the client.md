---
status: done
tasks: [G2.1.1, G2.3.1, G2.3.2]
code: [weather.WeatherSync, weather.client.ClientWeather, weather.client.WeatherSkyEffects, weather.client.SimPrecipRenderer, weather.core.PrecipKind]
spec: ["On the client"]
updated: 2026-12-10
---
# Weather on the client

## What it does
What the player sees and hears follows the weather in the cell they stand in, not vanilla's one global rain switch.

## How it works
- The server sends `WeatherSync` (cover, precipitation and type, wind, temperature, fog, cloud base, instability) every 2 s.
- `ClientWeather` eases toward it every tick and overrides vanilla's rain and thunder levels (particles, sound, sky
  darkening), and adds fog (valley/sea fog, blizzards).
- `WeatherSkyEffects` hands rain/snow drawing, splashes and rain sound to `SimPrecipRenderer` while the live weather runs (nothing under cloud-only skies, where the rain level is raised a little just to darken the sky).
- `SimPrecipRenderer` is vanilla's `renderSnowAndRain`/`tickRain` (1.21.1) with the biome check replaced by `PrecipKind.at(ptype, tempC, column height - player height)`: rain or snow from the simulated type, snow on columns ~32.5 °C colder per 1,000 blocks up (lapseRate 0.65 x 50 °C), sleet mixes per column. Dry biomes (desert, savanna) now show rain when the weather rains (G2.3.2).

## Talks to
- **Reads from** [[Weather engine]]. `isRainingAt` on the client and the server: [[Weather and the game]]. Since 2026-12-19 `WeatherSync.tempC` is the temperature at the player's height, not at the cell's ground.

## State
- Clouds have their own note: [[Clouds]].
- Not done: hail and freezing-rain visuals (G2.3.1).
- 2026-12-09 wind is now the wind at the player's height: blends into the upper wind and [[Jet stream]] between Y 900 and 1,500 (feat/jet-alt, G2.1.20.4)
- 2026-12-09 rain vs snow from the simulation, rain in dry biomes (feat/client-precip, G2.3.2)
- 2026-12-10 seen in game (seed 42, `/tc weather storm`): rain and splashes in the desert at -2525,2014, snow at 1923,453,1917 (-9 °C), nothing drawn under cloud without rain. Rain sound not heard by a tester (G2.3.2)

## Sky, horizon and mist (G2.3.1.2)
- `SkyTint` (plain math, unit tested): overcast share from cover (none under 30%), storm strength from instability and precipitation, and the overcast grey taken from the sky light clouds are lit with (`VolumetricClouds.light().sky`), darker under storms.
- `ClientWeather.fogColour` mixes the fog colour (horizon, and the `HazeColor` clouds fade into) toward that grey, and paler in mist. Eased: cover 0.01/tick, storm 0.005/tick.
- `SkyOverlay` draws a see-through grey full-screen layer right after the game's sky (`AFTER_SKY`), so the dome, sun, moon and stars grey and dim; terrain, Distant Horizons and clouds draw over it.
- Mist over Distant Horizons terrain: `CloudLayer.veil` (stage `AFTER_WEATHER`) draws the nested-box veil in the grey when mist is stronger than inside-a-cloud whiteness. The game's fog distance still shortens for vanilla terrain.
- Only in the overworld (`ClientWeather.live()`), client only.
- **With an Iris shader pack:** the pack draws its own sky and fog. Our sky layer and mist veil are skipped (`ShaderPacks.inUse()`); the fog colour change still reaches the pack's `fogColor` uniform, which some packs use for the horizon. Vanilla rain/thunder levels (which packs read) follow the local cell as before.
- Not done: the world's light (block shading) does not darken under storms beyond vanilla's rain-level darkening.
- 2026-12-12 sky, horizon, mist follow the weather (feat/sky, G2.3.1.2)

## Rain and snow that look right (G2.3.1.3)
- Maths in `weather.core.PrecipLook` (unit tested): slant per block fallen = wind / fall speed (rain 8, snow 1.5 m/s; capped 1.2 and 2.5), alpha heavier with rate and storm, storm shade (rain down to 50% grey), texture scroll up to 1.8x, above-deck fade, curtain strength by rain and distance.
- `SimPrecipRenderer` shears each streak around the camera height (top upwind), tints rain toward `ClientWeather.grey` in storms, widens the radius 10 -> 13 columns in storms (fancy).
- No rain or snow over the cloud: `CloudLayer.updateInside` compares the camera with the column's top (`CloudShape.column` + `CloudBase.at`) and eases `aboveDeck()`; rain drawing, splashes and sound fade with it. Over a clear gap above the deck base it is also off. With our clouds off it is never hidden.
- `RainCurtains` (stage `AFTER_WEATHER`): every 10 ticks, a 128-block grid out to 3,200 blocks is sampled through `CloudLayer.sample` (the field the clouds are drawn from, with drift); where it rains under a cloud, two crossed vertical sheets of 5 streaky strips hang from the cloud base to Y 48, leaning downwind, tinted the storm grey. Not nearer than 96 blocks (fades in to 220), fades out toward 3,200.
- Gotchas: curtains don't write depth, and clouds don't either, so curtains are skipped when the camera is above the deck base. Distant Horizons terrain isn't in the depth buffer at this stage, so a far curtain shows in front of DH mountains; the bottom is faint (35%) to hide this.
- **With an Iris shader pack:** near rain and snow are drawn by the pack's weather program (slant and tint pass as vertex data, the pack may ignore the colour); above-deck cut and heaviness still work. Curtains are off (would need `CloudProgram`).
- History: 2026-12-12 slanted, storm-heavy rain, curtains, none over the deck (feat/wx-rain, G2.3.1.3)

### Gotchas (checker, 2026-12-12)
- Rain curtains are thin tall quads under the cloud base; with a base at 1400+ (storm towers) they read as pale glass pillars over water unless wide and opaque. Widened to 110-220 half-width, alpha 0.45-0.95. Still sparse when only a few cells rain; judge in a live storm.
- Above the deck: no streaks (checked Y 4200 over a storm). The game has no FPS tool; compare F3 by hand.
