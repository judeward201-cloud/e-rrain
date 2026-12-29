---
status: built, not merged
tasks: [G4.2.1]
code: [quake.core.Faults, quake.core.Quakes, quake.core.Quake, quake.core.Shaking, quake.core.Site, gen.core.Plates]
spec: ["Earthquakes"]
updated: 2026-12-29
---
# Earthquakes

## What it does
The ground shakes where the plates of the world move against each other: often a little, rarely hard. A quake is strongest beside its
fault, fades over a few kilometres, and shakes soft wet valley ground more than bare rock.
**So far only the plain Java core: nothing shakes in the game yet.**

## How it works
1. **Faults** (`Faults`) are the borders of the plates ([[Tectonic plates]]), not lines of their own: short straight pieces that join up, worked
   out per square of 4096 blocks when asked for. What the two plates do there gives the kind:

   | Kind | Strongest | |
   |---|---|---|
   | One plate dives | 7.2 | quakes start deeper and deeper under the upper plate, below its volcanoes |
   | Plates fold up a range | 6.8 | shallow, on the side of the harder plate |
   | Plates slide past each other | 7.0 | upright and shallow |
   | Plates part | 6.2 | mostly small ones |

2. **Quakes** (`Quakes`) are drawn from the seed, per square and per 8 days. Whoever asks for a place and a stretch of days gets the same list, for
   the past and the future, so **nothing runs or is saved** while nobody is near. The faster the plates move at a piece of fault, the more
   quakes it has. Per step of 1 in magnitude there are 7 times fewer (`B` 0.85; on Earth 10).
3. **Others:** small ones (up to 4.4) under volcanoes that are not dead, fewer with age; very rare ones (up to 5.6) inside plates.
4. **Aftershocks:** a quake from 4.6 on is followed by weaker ones along its fault, most within hours, the last after 8 days.
5. **How strongly it is felt** (`Shaking`) is a number on the scale people know (Mercalli): a formula measured on real quakes, from the magnitude and the
   distance to the *broken stretch* of fault, not to one point. The plates here are about 10 times smaller than the Earth's, so shaking fades 10 times
   faster and faults break over 10 times shorter lengths (magnitude 6: 1.4 km, 7: 4.5 km).
6. **The ground** (`Site`) adds to it: up to 1.8 on deep wet valley fill, a little less than nothing on hard rock. Read from the region maps.
7. **Arrival:** first a weak rumble (600 blocks a second), then the shaking (340): 5 km away that is about 6 seconds of warning.

| Strength | What happens (planned for the game) |
|---|---|
| 3 | felt standing still: soft rumble, hanging lanterns swing |
| 5 | everybody notices: camera shakes, loose things fall |
| 6 | rocks fall on steep natural slopes; slopes full of water slide ([[Landslides]]) |
| 7 | cracks in natural stone; many slopes slide |
| 8 and more | the same everywhere around; wet sand and mud give way |

Only natural blocks are affected, never a player's (needs the player block tracking of G3.3.1).

## Talks to
- **Reads from** [[Tectonic plates]] (`Plates.idAt`, `Plates.meeting`), [[Volcanoes]] (`Volcanoes.in`: where, how old), region maps (`Site`).
- **Feeds** [[Landslides]] (`Shaking.push`). Later: a strong quake under the sea makes a tsunami ([[Floods]]).
- An eruption's own rumbling belongs to [[Volcanoes]] (`EruptionClock`); the small quakes here go on in quiet times too.

## For the game part (not built)
- Ask `Quakes.between(last, now, x, z, FELT)` per player about once a second, or once for the next days, and keep what comes. Days that were slept through
  give all their quakes at once: show only what was strong, apply only the effects that stay.
- `Quakes` takes a config value: how many times as many quakes as usual, 0 for none.

## State
- How often a place on land is shaken, on firm rock, per year of 96 days (seeds 42, 777, 8675309, 4 years):

  | Nearest fault | felt (3+) | strong (5+) | rocks fall (6+) | damage (8+) |
  |---|---|---|---|---|
  | within 500 blocks | 14 | 2.8 | 0.8 | once in 9 years |
  | 500 to 2000 | 12 | 1.0 | 0.3 | once in 90 years |
  | 2 to 4 km | 3.5 | 0.2 | 0.03 | hardly ever |
  | 4 to 8 km | 1.6 | 0.05 | - | - |
  | further | 0.4 | 0.03 | - | - |
- Cost: the first question at a new place about 40 ms, later ones about 10 microseconds.
- Not in the game: no ticks, no blocks.

Tool: `gen.core.QuakeView` (test code): `map` draws faults and quakes, `often` counts how often a place is shaken.

## Gotchas
- Changing any number in `Quakes` draws other quakes for every world. Before a release that is free; afterwards a world's coming quakes change.
- Aftershocks can start in the next span of days: a question has to look one span back (`between` does).
- Plates and faults use belt coordinates; `Faults` turns them into blocks.

## Ideas
- A fault that has been quiet for long could be due for a strong one. Now quakes do not know of each other, apart from aftershocks.
- Foreshocks, as a rare warning.

## History
- 2026-12-29 design and core (G4.2.1)
