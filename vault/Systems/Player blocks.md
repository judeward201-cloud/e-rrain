---
status: built, not merged
tasks: [G3.3.1]
code: [placed.core.PlacedBlocks, placed.PlayerBlocks, mixin.BlockItemMixin, mixin.LevelChunkMixin, mixin.PistonBaseBlockMixin, mixin.FallingBlockEntityMixin, mixin.CreateContraptionMixin, mixin.CreateSchematicMixin, mixin.SableAssemblyMixin]
spec: ["Player block tracking"]
updated: 2026-12-29
---
# Player blocks

## What it does
The mod remembers which blocks players and their machines placed, so that floods, lava, landslides and earthquakes can leave
builds alone. It only records: nothing in the game behaves differently yet.

## How it works
1. **Marking.** While something places blocks (`PlayerBlocks.begin` … `end`), every block that appears is marked, also the
   other half of a door or bed. That is so for:
   - every block item, whoever uses it: players, dispensers, Create deployers, other mods' fake players (`BlockItem.place`);
   - Create contraptions that stop, the schematicannon, and Sable airships being assembled or put back (optional mixins: without
     the mod, or with a version where the method is gone, they do nothing);
   - mods that place with their own code but send NeoForge's place event.
2. **Keeping up.** Every block change in a loaded chunk passes `LevelChunk.setBlockState`. Air, liquid or fire there clears the mark.
   A block that turns into another (door opened, log stripped, concrete hardened, copper weathered) keeps it.
3. **Moving.** Pistons take marks along (and natural blocks stay natural); the piston's head belongs to whoever placed the piston.
   Placed sand, gravel and anvils keep their mark when they fall.
4. **Asking.** `PlayerBlocks.origin(level, pos)`: `PLAYER`, `NATURAL` or `UNKNOWN`.

Only in our overworld, on the server.

| Not marked | Why |
|---|---|
| Villages, mines and other generated structures | nobody built them |
| Water and lava from a bucket | [[Floods]] never touches water it did not place |
| Farmland and paths made with a hoe or shovel, trees grown from saplings | changed or grown, not built. Crops and saplings are marked |
| `/fill`, `/setblock`, `/clone`, WorldEdit | not caught yet, see Known problems |

## Saved data
Chunk attachment `earth_terrain:player_blocks`, one byte array, big-endian:

| Bytes | What |
|---|---|
| 1 | format version (1) |
| 1 | flags; bit 0: the chunk was watched from the start |
| then per 16x16x16 section that has marks: 2 | section number (y / 16) |
| 1 | kind: 0 a list, 1 a bit per block, 2 the whole section |
| kind 0: 2 + 2 each | how many, then positions (y, z, x: four bits each) |
| kind 1: 512 | bits |

A chunk without builds costs 2 bytes. In memory a section with marks takes about 0.5 KB.

**Old worlds.** A chunk without this data was made before the mod kept marks. If no player ever spent time near it (inhabited time 0) it
is taken as watched from the start; that saves each such chunk once more. In all others new marks are kept, and every block without one
answers `UNKNOWN`: hazards should spare those unless they are plainly terrain (what that means is up to the hazards, G3.2.1).

**Damaged data, or from a newer version:** kept and saved again unchanged, nothing is marked, and every block answers `UNKNOWN`.

## Talks to
- **Feeds** [[Floods]], [[Volcanoes]], [[Geological hazards]] (none of them asks yet).
- Shares the hook in `LevelChunkMixin` with [[Seasonal ground]].

## State
- Works: the core and the save format (unit tests); every Minecraft method the mixins hook exists (`MixinTargetsTest`).
- Tried in the game (2026-12-29, seed 42): placing by player and dispenser, door, stripped log, falling sand, TNT, piston push across a chunk
  border, restart. The mod starts with and without Create and Sable.
- Create 6.0.10 and Sable 2.0.6: the three hooked methods have the expected signatures; the Contraption and Sable mixins apply at run time.
  Whether a stopped contraption or an airship ends up PLAYER has not been seen (a Sable plot's position is not shown by any command).
  Old worlds (UNKNOWN) are only covered by unit tests.
- Known problems: commands and WorldEdit are not marked. Parts that Create adds a moment later (the rim of a large water wheel) are not
  marked. What a flood does with villages is for the user to decide.

## Test in the game later
Any E-rrain world, creative, one server slot; `/tc placed <pos>` says who placed a block. Create only for step 6.
1. New chunk: stone in the ground is NATURAL, "watched from the start: yes". Place planks and a door: planks and both halves PLAYER.
2. Break the planks: NATURAL. Burn or blow up another one: NATURAL. Strip a placed log, open the door: still PLAYER.
3. Piston: push a placed and a natural block one along: PLAYER and NATURAL at the new spots, NATURAL where they were. Same across a chunk border.
4. Let placed sand fall: PLAYER where it lands. A dispenser placing a shulker box: PLAYER.
5. Restart the server: same answers. In a world from an older version: UNKNOWN for blocks near spawn.
6. Deployer, a stopped contraption, an assembled and put back airship: PLAYER.

## Gotchas
- `/fill` or `/setblock` over a marked block with another solid block keeps the mark: it counts as the block turning into another.
- `begin` and `end` belong together; the count is set to 0 every tick in case a mod's code broke off in between.
- An attachment object is there in nearly every chunk (the flag), so ask `has`, not whether the data exists.

## History
- 2026-12-29 built (G3.3.1)
