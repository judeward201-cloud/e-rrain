---
status: done
tasks: [G2.6.1, G2.6.2]
code: [compat.sable.SableWind, weather.core.WindExposure, weather.core.WindForce]
spec: ["Create Aeronautics integration (soft dependency)"]
updated: 2026-12-10
---
# Aeronautics wind bridge

## What it does
The simulated wind pushes Create Aeronautics airships and planes, with turbulence in storms. Only active when
Sable (the physics mod under Aeronautics) is installed. Without Sable nothing is loaded.

## What the research found
Read from the class signatures of Sable 2.0.6 and Aeronautics 1.3.2 (the jars in the user's `mod pack` instance;
the `1.21.1` instance has Sable 2.0.3 / Aeronautics 1.3.0). The push has since been run in game (see Measured).

- **The force can be applied safely through Sable's public API**, with no mixins:
  - Event: `dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent` (physics system + time step), fired
    before every physics step. Ships: `SubLevelContainer.getContainer(ServerLevel).getAllSubLevels()`, each a `ServerSubLevel`.
  - Per ship: `logicalPose()`, `boundingBox()`, `getMassTracker()` (mass, centre of mass), `latestLinearVelocity`.
  - Push: `ServerSubLevel.getOrCreateQueuedForceGroup(group).applyAndRecordPointForce(point, force)`, or
    `RigidBodyHandle.of(ship).applyLinearImpulse(...)`. `ForceGroups.REGISTRY` lets us register our own "Wind" group,
    which should make it show up beside gravity, drag and lift in the force displays.
  - The physics engine still does the collisions, so we only add force and never move a ship through blocks.
- **Sable has no wind of its own.** Drag and sail/wing lift (`BlockSubLevelLiftProvider`) use the ship's speed over the
  ground, not through the air. So wings will not feel a headwind unless we add it as a force ourselves.
- **Air thins out far below our summits.** Without a datapack entry Sable uses pressure = exp(-0.004 x (Y - sea level)):
  about 0.4 at Y 300, 0.17 at Y 500, 0.02 at Y 1,000 and under 0.001 at Y 1,900. Hot-air balloons, burners, steam
  vents, propellers and wing lift all read that pressure (their classes call `getAirPressure`), so airships very likely
  cannot cross this mod's mountains. How strongly each one loses lift is not measured yet.
  - Fix without code: a `dimension_physics` datapack file for `minecraft:overworld` with `pressure_function`
    (points of `altitude`, `value`, `slope`) stretched to our height, e.g. ~0.45 at Y 1,900. Other fields: `priority`,
    `universal_drag`, `base_gravity`, `base_pressure`, `magnetic_north`, `ignore_chunks`.
- **Licence:** PolyForm Shield. Compiling against it is allowed for a mod that does not compete with it; we must not
  bundle it. The jar would be `compileOnly`.

## How it works
The user's decision (2026-12-10): "Parked ships can be moved around it jsut depends how exposed they are". So exposure decides, not parking.

1. `EarthTerrain` registers `SableWind` only when the `sable` mod is loaded; nothing else refers to Sable's classes. The mod
   compiles against hand-written signatures in `src/sableStubs` (its README), so no Sable jar is needed to build and none is bundled.
2. Before each physics step, for every ship in the overworld: its bounding box is split in 2 × 2 × 2 parts. Each part gets
   `0.07 × factor × exposure × frontal area × air speed²`, where air speed = gusty wind at the ship's height minus the ship's
   own speed. One step never removes more than a tenth of the speed difference, so a ship drifts up to the wind's speed and not past it.
3. Parts have their own exposure and gust phase, and the push is applied at each part's middle: a half-sheltered ship twists, all ships rock a little.
4. **Exposure** (`WindExposure`, checked once a second): walls within 24 blocks upwind (none right behind a wall, all of it
   back after 4 + 4 × wall height blocks), ground height up to 144 blocks upwind (lee of hills, valleys), half under a roof.
5. A parked ship that stands still is left alone while the wind could speed it up by less than 1 block/s², so breezes do not
   make it creep or keep it awake. Above that, Sable's friction and mass decide.
6. The force shows up as "Wind" in Sable's force displays (own `ForceGroup`).
7. Air pressure: `data/earth_terrain/dimension_physics/overworld.json` stretches Sable's pressure to our height: 1 at sea level,
   0.83 at Y 500, 0.67 at Y 1,000, 0.45 at Y 1,900.
8. Config (`serverconfig/earth_terrain-server.toml`, `shipWind`): `enabled`, `forceFactor`, `shelterFactor`, `turbulenceFactor`.

## Air pressure (G2.6.3, done)
`data/earth_terrain/dimension_physics/overworld.json` (read by Sable 2.0.3 and 2.0.6, ignored without Sable) only replaces the
overworld's `pressure_function`, so balloons, propellers and wings keep lift over our mountains. Values from Sable's own
curve code run on its default and on this file (this mod's row confirmed in game, see Measured):

| Y | 64 | 300 | 500 | 1,000 | 1,500 | 1,900 | 2,031 |
|---|---|---|---|---|---|---|---|
| Sable's default | 1.00 | 0.39 | 0.17 | 0.02 | 0.003 | 0.0006 | 0.0004 |
| This mod | 1.00 | 0.90 | 0.83 | 0.67 | 0.54 | 0.45 | 0.43 |

Servers load cleanly with and without Sable + Create Aeronautics. The pressure at four heights was read from Sable in game (Measured); lift itself was not.
It applies to the overworld of every world type while the mod is installed. Because air thins ~9 times more slowly, a
balloon's height reacts more strongly to its heat than in plain Sable.

## Talks to
- **Reads from** [[Weather engine]], [[Jet stream]]: wind at the ship's position and height.

## State
- Checked 2026-12-10 in game (Sable 2.0.6, Create 6.0.10, Aeronautics 1.3.2, server only, slot with seed 12345): the push works, no NoSuchMethodError, no errors, 20 TPS (3 ms/tick) with 4 ships; `shipWind.enabled=false` stops it. The mod also loads cleanly without Sable.
- Not done: updrafts and downbursts, lift on wings from a headwind, icing, lightning (spec list).

## Measured (2026-12-10, 5x3x5 hollow oak hull, mass 33, on stone; wind forced to a fixed value by a temporary patch)
Friction on stone holds a parked hull until the push is about 150-200 (units of force) = 0.5 x mass x 9.8. Push = DRAG x 15 m2 x wind^2.
With the first DRAG 0.04 the hull only crept in a gale (16 m/s, roughness 1: push 125-200, a moved 5 blocks in 60 s, c 1 block and 11 deg); raised to 0.07 (this table).

| Case (forceFactor 1, DRAG 0.07) | Result |
|---|---|
| 3 and 5 m/s, 60 s (a open, b hangar, c half sheltered) | 0.000 block for all (5 m/s push 26 is under the sleep gate) |
| 10 m/s, roughness 0.3, 60 s | a 1.0 block (0.017 block/s), c 0.17, b 0 |
| 16 m/s, roughness 1 (gale) | a 9 m after 5 s, 36 m after 10 s (leaves the platform, ~3 block/s); c 0.6 m then 9 m after 10 s and spins (tilt 80-115 deg); b 0.00 |
| flying (held at Y ~105 by a temporary upward force), 5 m/s | settles at 3.65 m/s (73% of the wind), never above it |
| flying, 16 m/s, roughness 1 | 5 m/s after 1 s, 13.6 after 3 s, 17.5-19.6 from 4 s on (gusts, up to 1.2x the base wind) |
Hand-off tests with DRAG 0.04 (free ship dropped at Y 1,500, wind 53 m/s) reached 60-64 m/s the same way.

Pressure, measured: `DimensionPhysicsData.getAirPressure` (the value balloons, burners, propellers and wings read) returns
Y 64 = 0.9996, Y 500 = 0.8270, Y 1,000 = 0.6654, Y 1,900 = 0.4500, matching the table above. Lift itself was not measured
(a balloon or burner was not set up; the altitude sensor `simulated:altitude_sensor` reads altitude, not pressure).

## How to test
- Server with the three jars: `testenv.ps1 server -Seed 12345 -ExtraMods @(sable, create, create-aeronautics-bundled)` (a player is needed for `/tc weather`: copy the jars into `moddev-t<N>\minecraft\mods` for the viewer, remove them after).
- Ship from blocks: `fill ... oak_planks hollow` then `sable assemble area x1 y1 z1 x2 y2 z2` (needs loaded chunks).
- Read ships: `sable info @e` (all ships: position, orientation, mass, velocity); `execute positioned X Y Z run sable info @e[sort=nearest,limit=1]` for one; the `Linear Velocity` there reads ~0 for a creeping ship, use positions.
- Config reloads while the server runs: edit `server<N>/config/earth_terrain-server.toml` (`shipWind`).
- `simulated:altitude_sensor` reads altitude (redstone 3 at Y 64, 15 at Y 2,000), not pressure.

## Gotchas
- `fill ... hollow` with a ship inside a hangar: the hollow shell's floor is a real block row, so the ship rests one block higher.
- A `/tc weather storm` low forms beside the player and first passes over it: wind drops to ~0 for ~1-2 min, then rises to ~12 m/s (at Y 63-80) about 4-6 min after the command.
- A ship falling free can reach more than the base wind speed (gust factor up to about 1.4 in storms): 63 vs 53 m/s was seen.
- Sable takes point forces as impulses (force × step) in the ship's own coordinates: positions and directions go through `logicalPose()` inverse.
- The pressure file applies to the overworld of every world type while the mod is installed, not only E-rrain worlds. With air that thins so slowly, a balloon's height reacts about nine times as strongly to its heat as in plain Sable.
- The ship is seen as a box: a sail with gaps catches as much wind as a solid hull.
- Sable 2.0 changed its constraint API and marked classes internal: use only `api.*`, the NeoForge events and `ServerSubLevel`.

## History
- 2026-12-10 API research (feat/aero-research, G2.6.1)
- 2026-12-10 checked in game (wind-bridge checker)
- 2026-12-10 built: wind push by exposure, pressure file (feat/wind-bridge, G2.6.2, G2.6.3)
