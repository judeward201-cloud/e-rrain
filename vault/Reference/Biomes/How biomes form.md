---
tags: [reference, biomes]
updated: 2026-12-12
---
# How biomes form

A biome is the plant cover the climate allows. Two numbers decide most of it, the rest shift it.

## The two main numbers
- **Temperature** (mean, and how cold the coldest month is). Trees need a growing season mean of ~6.4 C (the treeline); broadleaf trees need mild winters; tropical forest needs no frost at all (coldest month > ~18 C).
- **Rain** against **evaporation**. The same 500 mm is forest in Finland (cool, little evaporation) and dry steppe in Texas (hot). Rule of thumb: dry if annual mm < 20 × (mean C) + 280 (Köppen's B line, rain spread through the year).

Whittaker plotted these two and every biome falls in a zone (see the chart in [[Biome reference bank]]): cold = tundra/boreal whatever the rain; warm = desert → grassland/savanna → seasonal forest → rainforest as rain grows.

## What shifts it
| Factor | Effect | Size |
|---|---|---|
| **Seasons** | A dry season turns forest into savanna (tropics) or scrub (Mediterranean: dry summer). A cold winter removes broadleaf evergreens. | Same total rain, other biome |
| **Height** | −6.5 C per km, so mountains stack belts: rainforest → cloud forest → páramo/meadow → snow in ~4-5 km of height. | 1 km up ≈ 600-800 km toward the pole |
| **Distance from the sea** (continentality) | Coasts mild and wet, interiors hot summers, cold winters, drier. W Europe oak forest → Russian steppe → Kazakh desert at the same latitude. | Change over 1,000-3,000 km |
| **Rain shadow** | Wet wind side, dry lee side. Cascades: 2,500 mm on the west, 250 mm 100 km east. Andes, Sierra Nevada, Southern Alps NZ the same. | 50-150 km |
| **Cold currents** | Coastal deserts beside the sea: Atacama, Namib, Baja. | Coast belts 50-300 km |
| **Latitude belts** | Rising air at the equator (wet), sinking at ~30° (deserts), westerlies 40-60° (wet west coasts), polar cold. | The world-scale pattern |
| **Soils and water** | Sand dries fast (pine, heath), clay holds water; flat wet ground makes bogs and swamps; rivers bring trees into dry land (gallery forest). Salt makes salt marsh. | Patches 0.1-100 km |
| **Fire and grazing** | Keep grassland open where trees could grow (prairie, savanna edges). | Moves borders 10-100 km |

## Köppen classes (the climate side of biomes)
| Class | Meaning | Typical biome | Our biomes |
|---|---|---|---|
| Af / Am | tropical, wet all year / monsoon | rainforest | jungle, sparse jungle |
| Aw | tropical, dry winter | savanna | savanna |
| BWh / BWk | hot / cold desert | desert | desert, badlands / cold steppe |
| BSh / BSk | hot / cold steppe | dry grassland, scrub | savanna, plains / cold steppe |
| Csa / Csb | dry-summer (Mediterranean) | scrub, evergreen oak | mediterranean scrub |
| Cfa / Cwa | humid subtropical | warm broadleaf forest | forest, dark forest |
| Cfb / Cfc | oceanic | temperate forest, rainforest on wet coasts | forest, birch, temperate rainforest |
| Dfa / Dfb | humid continental | mixed forest, forest-steppe | forest, birch forest, plains |
| Dfc / Dfd / Dwc | subarctic | boreal forest | taiga, snowy taiga, boreal bog |
| ET | tundra | tundra | snowy plains, alpine tundra |
| EF | ice | ice | frozen peaks, snowy slopes |
| (H) | highland: the above stacked by height | belts | grove, meadow, peaks, cloud forest |

Source maps: [[Biome reference bank#Sources and licences]].

## What it means for the generator
- Our `t` already includes height (lapse), so belts by height follow from `t`; a biome chosen by `t` and `r` can't break the order unless blending or patch merging does.
- Temperature changes slowly over the land (hundreds of km per class), so **neighbouring cells should never be two temperature classes apart** in lowland; only steep slopes may change a class within ~1 km.
- Rain changes fastest across mountains (rain shadow): that is the one place forest and dry steppe may be 50-100 km apart, never adjacent.

Go back: [[Biome reference bank]].
