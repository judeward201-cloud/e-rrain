---
tags: [tools]
updated: 2026-12-18
---
# Making models and textures

Moved here from `CLAUDE.md` on 2026-12-18. Pick the simplest option that works, in this order:

1. **Simple blocks and plants (most of this mod): no modelling tool.** Cube blocks, pillars, slabs, cross-shaped plants: write the blockstate and model JSON by hand using vanilla parents (`minecraft:block/cube_all`, `cube_column`, `cross`, ...). Make textures with a Python script using **Pillow** (installed): 16x16 PNG, pixel art, vanilla-like palette, saved to `src/main/resources/assets/earth_terrain/textures/block/`. Keep the scripts in `tools/textures/` so textures can be regenerated.
2. **Custom-shaped blocks, items or creatures: Blockbench** (installed) through the `blockbench` MCP (HTTP, `http://localhost:3000/bb-mcp`). Blockbench must be open with the MCP plugin loaded; if the tools fail, ask the user to open Blockbench. With no project open it only offers ~18 tools: call `create_project` with format `java_block` first, and the modelling tools (`place_cube`, `create_texture`, `export_model`, `capture_screenshot`, ...) appear. Use that "Java Block/Item" format and export the model JSON and textures into `assets/earth_terrain/`. Save the `.bbmodel` source in `art/` (not in `src/`, so it stays out of the jar).
3. **Blender: only for shapes that can't be built from boxes.** Blender 5.2 is installed but **no Blender MCP is set up**; ask the user before relying on it. Export OBJ (+ .mtl) and load it with NeoForge's OBJ loader (`"loader": "neoforge:obj"`).

- Terrain features that are just blocks (rocks, trees, cliffs) are not models: generate them with worldgen features or structure (NBT) templates.
- Every new model or texture goes to the `mod-checker`, which looks at it in game.

Related: [[Test slots]], [[Build and install]].
