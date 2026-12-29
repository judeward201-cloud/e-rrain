---
tags: [reference, index, biomes]
updated: 2026-12-12
---
# Biome reference bank

Real-world biomes to check E-rrain's biome placement against: where each biome belongs, what it borders, how wide the change is and how big patches get. Like the terrain [[Reference bank]]: 1 block = 1 m.

**Start here if you are checking:** [[How to check biomes]] (rules and numbers; machine-readable in `biome-rules.json`).

## Notes
- [[How biomes form]]: temperature, rain, seasons, height, distance from the sea, rain shadow, soils; Whittaker diagram, Köppen classes.
- [[Biome borders]]: what borders what, transition widths, treeline and snow line, coasts, rivers, pairs that never touch.
- [[Biome regions]]: western North America, Europe, East Africa, the Andes, Siberia: the belts in order, sizes of patches.
- [[Biome climate table]]: every biome our world uses (vanilla and the ten E-rrain ones), its climate range in our units and real units.

## Our grid against the real one
![[whittaker-erraingrid.png]]
Filled boxes: our temperature × rain grid (`Biomes.GRID`, before height and custom-biome rules). Red dashed: Whittaker's real zones. Main differences: our desert and savanna start at 14 C (real hot desert ~18 C+); our snowy biomes take everything below −5 C mean, real tundra is drier than 700 mm; we have no "cold desert" (Gobi, Great Basin): cold steppe covers it.

## Sources and licences
- `images/whittaker-erraingrid.png`: made by us, `python tools/reference/make_biome_charts.py vault/Reference/Biomes/images` (Pillow). Zone outlines after R. H. Whittaker, *Communities and Ecosystems* (1975), redrawn approximately; the facts are not copyrighted, the drawing is ours.
- Maps linked, not copied (openly licensed; check the licence on the page before copying any in):
  - Köppen-Geiger maps 1991-2020 and future, Beck et al. 2018/2023, *Scientific Data*, **CC BY 4.0**: https://www.gloh2o.org/koppen/ (Commons: search "Koppen-Geiger Map v2").
  - Ecoregions 2017 (RESOLVE, after Olson et al. 2001), **CC BY 4.0**: https://ecoregions.appspot.com/
  - Whittaker biome diagrams on Commons (CC BY-SA): https://commons.wikimedia.org/w/index.php?search=Whittaker+biome+diagram
  - Photos of each biome: Wikimedia Commons searches, same as [[Landforms]].
  - Treeline: Körner & Paulsen 2004, *J. Biogeography* 31:713 (growing-season 6.4 C). Snow line by latitude: standard climatology (e.g. Wikipedia "Snow line" table, CC BY-SA).
- Numbers are rounded ranges from these sources and textbook climatology, good for sizes and order, not exact.

## History
- 2026-12-12: bank created: check rules + JSON, formation, borders, regions, climate table, one chart (G1.4.8).
