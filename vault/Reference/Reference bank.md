---
tags: [reference, index]
updated: 2026-12-09
---
# Reference bank

Real-world terrain to compare E-rrain's generated terrain against. The goal: check that valleys, foothills, plateaus and plains **come out of the simulation** with real-looking sizes and slopes. 1 block = 1 m, so real metres and kilometres compare directly with blocks.

## How to use it for a comparison
1. Pick the place that matches what you are testing (a mountain range, a delta, a plateau...).
2. Make the same kind of picture of the world: a `runGenTool` height crop of similar size (see [[Debug commands and tools]]), or a height profile along a line.
3. Compare the numbers in each note's **Compare with** section: land median and 95th percentile height, slopes in m per km over 50 km, relief inside 50 km, valley widths, river spacing.
4. Write what differs in your report ("Board notes"), with the note you compared against.

Don't expect a match of shape: these are targets for **sizes, slopes and order** (plain -> ramp -> foothills -> front -> plateau), not maps to copy.

## Places (height maps)
Mountains: [[Himalaya and Tibet]] · [[Alps]] · [[Andes]] · [[Rockies and Great Plains]] · [[Appalachians]] · [[Scottish Highlands]] · [[Norway fjords]]
Plateaus and rifts: [[Colorado Plateau]] · [[East African Rift]] · [[Iceland]]
Lowlands and coasts: [[Netherlands lowlands]] · [[Ganges-Brahmaputra delta]] · [[Japan island arc]]

## Topics
- [[Cross-sections]]: height vs distance across seven ranges, with slope tables. **The land rises long before the mountains.**
- [[Landforms]]: valleys, rivers, fans, deltas, canyons, glacial forms; cause, scale in blocks, which E-rrain system should make each, photo links.

## Quick target numbers
| Thing | Real value |
|---|---|
| Big plain / delta slope | 0-0.5 m/km |
| Piedmont ramp before a range | 1-5 m/km over 100-400 km |
| Main mountain front | 20-50 m/km |
| High plateau | 3,500-5,000 m, relief 500-1,100 m per 50 km |
| Range width (young) | 150-400 km (Alps, Andes main), plateau up to 1,000+ km |
| Trunk river spacing (wet land) | 20-150 km |
| Glacial trough | 1-4 km floor, 1,000+ m walls |
| Old worn mountains | median ~300 m, peaks <2,000 m (Appalachians) |

## Sources and licences
- **Height maps and cross-sections** (`images/map-*.jpg`, `images/section-*.png`): made by us with `tools/reference/make_reference_maps.py` from **AWS Terrain Tiles** (Mapzen terrarium, open data on the AWS Registry of Open Data, `https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png`). Underlying data: NASA/USGS SRTM (public domain), USGS GMTED2010 (public domain), NOAA ETOPO1 (public domain), and others listed at https://github.com/tilezen/joerd/blob/master/docs/attribution.md . Numbers are in `measurements.json`. Rerun: `python tools/reference/make_reference_maps.py <tile cache dir> vault/Reference/images`.
- Resolution: maps at zoom 6-8 (0.3-2 km per pixel), sections at zoom 9 (~250 m); peaks read a few hundred m low.
- **Photos**: linked, not copied (Wikimedia Commons searches, NASA/USGS/NPS public domain); see [[Landforms]].

## History
- 2026-12-09: bank created (13 height maps, 7 cross-sections, 18 landforms).

How other terrain mods do it (speed and detail): [[Terrain mods research]].
