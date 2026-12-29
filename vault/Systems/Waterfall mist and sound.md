---
status: done
tasks: [G1.9.15.2.11]
code: [client.falls.Falls, client.falls.FallEffects, client.falls.FallSound, client.falls.MistParticle, weather.client.CloudConfig]
spec: []
updated: 2026-12-22
---
# Waterfall mist and sound

## What it does
Spray drifts up at the foot of a waterfall and it roars. Both are stronger for taller and wider falls and fade smoothly with
distance. Works for every fall of water, also one a player built. Client only: the server sends nothing for it.

## How it works
- **Finding falls** (`FallEffects.search`): 3 chunks a tick around the camera, up to 12 chunks away (one from the nearest 49, so a new
  fall close by shows up within ~2.5 s; two from the rest, round in ~10 s). A section is only read when its palette has falling water.
  The columns found are kept per chunk and grouped again (`Falls.group`) only when some chunk's columns changed.
- **What is a fall** (`Falls`): a column of falling water that drops 4+ blocks (lip included) and ends on water or ground. Columns up to 2 blocks apart
  whose water overlaps and whose feet are within 3 blocks are one fall, also over chunk borders.
- **Strength** 0..1 = `1 - exp(-height * sqrt(width) / 40)`: 0.2 for 5 high and 3 wide, 0.8 for 25 high and 8 wide.
- **Sound** (`FallSound`): the game's own elytra wind loop, deeper for bigger falls, under the Ambient/Environment volume. Heard to 12 + 180 x strength^1.3
  blocks (~35 for a small fall, ~155 for a big one). The 3 loudest falls play. Volume eases 0.02 a tick. Quieter when only one of listener and fall is under the open sky.
- **Mist** (`MistParticle`): the game's white cloud puff pictures, thin (campfire smoke came out brown); at most 10 puffs a tick for all falls together, drawn to
  24 + 104 x strength blocks. Vanilla splash drops within 32 blocks. Particles setting: Decreased 40%, Minimal none.
- **Giant falls** ([[Rivers and lakes]], up to 69 high and 120 wide): no more puffs than any big fall (8 a tick); each is up to 3 times as large and spreads further (`Falls.mistSize`, by width). Not seen in game yet.
- **Switches**: `waterfalls.mist` and `waterfalls.sound` in `earth_terrain-client.toml` (Mods > E-rrain > Config). Both off: no search either.

## Talks to
- **Reads from** the blocks only: the falls [[Rivers and lakes]] makes ("Vertical waterfalls"), and any other.
- Shares the client settings file with [[Clouds]].

## Gotchas
- The elytra recording is stereo, and the game plays stereo without a direction. `FallSound.Mono` adds both channels up as it streams. A streamed
  sound uses one of the game's 8 streaming channels (music too), hence 3 falls at most.
- With the master volume at 0 (test viewers) the game never starts a sound. `-Dearth_terrain.fallStats=true` (viewer: `-JvmArgs`) logs every 10 s the time per
  tick, the falls and each sound's volume and pitch.
- The sound event is only in `sounds.json`, not registered; `MistParticle` is not a registered particle type either.

## History
- 2026-12-22 larger puffs for wide falls (G1.9.15.2.5)
- 2026-12-22 made (feat/fall-mist)
- 2026-12-22 seen in a test slot (seed 42, 12234,166: found as 22 high, 9 wide), mist made stronger and white. Client time per tick, view distance 8: 0.14 ms beside that
  fall (14 falls loaded, ~80 puffs a second), 0.05-0.09 ms where every fall is out of earshot; at most ~0.4 ms once chunks are loaded. The sound was never played (muted viewer), only its volume and pitch were read.
