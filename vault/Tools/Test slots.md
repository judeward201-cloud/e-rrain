---
tags: [tools]
updated: 2026-12-21
---
# Test slots (testing in the game)

Moved here from `CLAUDE.md` on 2026-12-18. Read it before opening the game. The game is the exception: see "Test scopes" in `CLAUDE.md` for when it is needed.

Testers (checker, fixer, or a builder self-checking a small change) test in **test slots**, so several can test at once while the user keeps using the computer. A slot is a throwaway **dedicated server** running the worktree's code plus a **viewer client** that joins it in the background: the viewer hands keyboard focus back when it opens, stays behind other windows and never captures the mouse (`-Dearth_terrain.background=true`, see `client/BackgroundClient.java`).

Everything goes through `tools\testenv\testenv.ps1`, run **from inside the worktree under test**:

| Command | Does |
|---|---|
| `testenv.ps1 server -Seed <n>` | Takes a free slot (or this worktree's), compiles, starts the server on a **fresh world** of that seed (~15 s). Run it again with another seed to switch worlds; the viewer reconnects with `join_world`. `-Keep` keeps the world; `-NoC2me`/`-NoDH` leave those mods out of the server; `-LevelType` (default `earth_terrain:earth`). |
| `testenv.ps1 client` | Builds the jar, installs it into the slot's own Prism instance `moddev-t<N>` (created from `moddev`, without its content mods, see "Viewer mods" below) and opens it, joined to the server as `Tester<N>`. Only needed for screenshots or to look at blocks and models; restart it after a code change. |
| `testenv.ps1 client -UiControl -DevTools -MaxFps 0 -JvmArgs '...'` | Options: MCPFabric menu/UI control (click_widget, set_text_field, menu screens), dev tools (read_log, run_script; also on `server`), no FPS cap, extra JVM flags. Changed flags or memory recreate the instance (a running Prism caches `instance.cfg`). Tokens are kept in `%LOCALAPPDATA%\earth-terrain-test\tokens`, so a restarted viewer or server is accepted by the open MCP connection. `server` refuses while unit tests run in the same worktree (`-Force`). |
| `testenv.ps1 status` | Every slot: owner, what's running, MCPFabric client names, log path. |
| `testenv.ps1 stop [-Server] [-Client]` | Stops this worktree's server and/or viewer. |
| `testenv.ps1 release` | Stops both and frees the slot. **Always run it when done** (a slot left idle for 30 min is freed for others anyway). |

- **MCP:** use the **`testgame`** MCP server (project `.mcp.json`). Every tool takes `client`: **`srv<N>`** for the server (`run_command`, `get_blocks_region`, `teleport_player`, `read_log`, `read_crash_report`, ...), **`view<N>`** for the viewer (`screenshot`, `get_screen`, `look`, `join_world`). Always pass `client`; `list_clients` shows what's running. The user-scope **`mcpfabric`** server is the user's own `moddev` game: testers don't use it.
- Slot N: game port 25570+N, bridges 25610+N (server) and 25620+N (viewer). Server folder `%LOCALAPPDATA%\earth-terrain-test\server<N>` (log in `logs\latest.log`). The test games use `%LOCALAPPDATA%\earth-terrain-test\home` as `user.home`, so their MCPFabric discovery files stay out of `~/.mcpfabric`. Stopping a slot's game (also on a restart or `release`) waits up to 30 s until the process is gone, then removes its discovery file (`bridges\<pid>.json`, G5.4.11, G5.4.18): an old one looked like a running game once Windows reused its pid, and `testgame` answered "unauthorized". Never read tokens or delete these files by hand.
- **Viewer mods: no content mods (G5.4.17).** The slot server only has MCPFabric, C2ME and Distant Horizons, and refuses a viewer with Create and the like ("Incompatible client"). So `tools/testenv/viewer_mods.py` picks the viewer's mods from the jars' own metadata: it leaves out jars that ship game data (`data/**` json, nbt or mcfunction, also in nested jars), jars that require one of those, and libraries only those need. Sodium, Iris, Xaero, JEI, Distant Horizons, C2ME and other client and performance mods stay. A library counts only when it is required on both sides: Submarine requires Sodium on the client, which must not remove Sodium. See the choice and the reasons: `python tools\testenv\viewer_mods.py <mods folder>`; tests: `python tools\testenv\test_viewer_mods.py`.
- Test viewers are always muted (user request, 2026-12-21): `soundCategory_master:0.0` is written to the slot's `options.txt` at every start, never to `moddev`'s.
- **`-AllMods`** on both `server` and `client` loads all of `moddev`'s mods on both sides. The slot remembers how its server was started, and `client` refuses a mismatch. Not tried in a game yet.
- Viewer mods follow `moddev` (after that choice): every `testenv.ps1 client` copies jars that are missing or changed, removes jars `moddev` no longer has (never `earth_terrain-*.jar`), adds missing config files and prints one line with what changed. Before 2026-12-21 they were copied only when the instance was made, and `moddev-t2` ran with mods from 8 December. So a jar put into a slot by hand is gone at the next start.
- Memory: server 4 GB (`-ServerMem`), viewer 5 GB (`-ClientMemMb`, applied when the instance is created; `reset-client` recreates it). **3 slots** on 32 GB of RAM: slot 3 refuses to start a server under 7 GB free or a viewer under 10 GB free; then wait for slot 1 or 2, don't work around it. Use it for server-only checks first, close viewers as soon as you have the screenshots, and don't run `testAll` in several worktrees while three slots are busy. Other number: `EARTH_TEST_SLOTS`.
- Most checks need no viewer: biomes, heights and blocks come from the server (`run_command` `locate biome`, `/tc ...`, `get_blocks_region`). Open the viewer for screenshots.
- C2ME and Distant Horizons (added by the user on purpose, to view and load terrain efficiently - keep them) run in the viewer and, by default, the server. If a worldgen bug looks like it could come from them, test once with `-NoC2me`/`-NoDH` to rule them out, and ask the user before removing them for good.

## The user's own instance (`moddev`)

`moddev` (NeoForge 21.1.268, MCPFabric, user-scope `mcpfabric` MCP server) is for the user and for a check that really needs singleplayer. Use it only when the user asks: install with `.\gradlew.bat installToPrism`, launch with `& "$env:LOCALAPPDATA\Programs\PrismLauncher\prismlauncher.exe" --launch moddev`, make a fresh world through the Create New World screen (Creative, seed on the "World" tab), quit from the title screen; never kill it while a world is open.

## Gotchas

- **`testenv.ps1 server` does not return while the server runs:** the server keeps the command's output open, so a background call only ends when the server stops. Don't wait for it: look at `testenv.ps1 status` and the server log for `Done (`.
- `testenv.ps1` stops games with a hard kill. A restart test that must not rely on the last autosave should run `stop` through `run_command` first.
- `-AllMods` cannot start the server (2026-12-29): Sodium crashes a dedicated server (`ClassNotFoundException: org.lwjgl.Version`). For Create or Sable use `-ExtraMods "<jar>","<jar>"`.
- A Distant Horizons "new update" screen can cover a fresh viewer: `close_screen`, don't press Update.
- `run_command` runs as the **server console**: `@s` and `~` relative to the player don't work. Use `@p` / `execute as @p at @s run ...` (or the player name `Tester<N>`).
- Aerial view: `run_command` on `srv<N>`: `gamemode spectator @p`, then `execute as @p at @s positioned over world_surface run tp @s ~ ~120 ~ 0 50`; wait ~8 s, `screenshot` on `view<N>`.
- Logs and crashes: `read_log`, `read_crash_report` on `srv<N>` (worldgen runs on the server), on `view<N>` for client problems (rendering, textures).
- If `testenv.ps1 client` times out, read the viewer log it prints (`moddev-t<N>\minecraft\logs\latest.log`).

Related: [[Testing]], [[Build and install]].
