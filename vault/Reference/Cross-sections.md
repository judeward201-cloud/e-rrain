---
tags: [reference]
updated: 2026-12-09
---
# Cross-sections

Height vs distance along straight lines, sampled every ~1 km from the open DEM (zoom 9, ~250 m pixels, so single peaks read a few hundred m low). Tan = raw samples, brown = ~15 km smoothed line. Vertical exaggeration is printed on each chart. Made by `tools/reference/make_reference_maps.py`.

## The main lesson
**Land rises long before the mountains.** Before the steep front there is almost always a long gentle ramp or a foothill step:
- Great Plains: **2-3 m/km for 400 km** (750 -> 1,700 m) before the Front Range.
- Himalaya: dead flat plain, then a ~50 km foothill belt to ~1,500 m, then the main front (22-46 m/km), then a plateau.
- Alps (French side): ~150 km of rising foreland and pre-Alps (10-26 m/km in steps).
- Andes: the high ground is a 300 km wide plateau, not a ridge line.
- Norway, Scotland, East Africa: a plateau with an edge, cut by valleys; asymmetric (steep wet side, gentle dry side).

Typical numbers to aim for (smoothed over 50 km):
| Zone | m per km | relief inside 50 km |
|---|---|---|
| Lowland / delta / big plain | 0-0.5 | <30 m |
| Piedmont ramp (plains, forelands) | 1-5 | 100-250 m |
| Foothills | 5-15 | 250-800 m |
| Main mountain front | 20-50 | 1,200-3,200 m |
| High plateau top | -10 to +10 (wavy) | 500-1,100 m |
| Lee / dry side descent | 5-15 | 300-1,000 m |

## india-tibet
india-tibet (1001 km, max 6123 m)

![[section-india-tibet.png]]

| km | start m | end m | m per km | relief in window m |
|---|---|---|---|---|
| 0-50 | 123 | 125 | 0.0 | 30 |
| 50-100 | 125 | 126 | 0.0 | 17 |
| 100-150 | 126 | 124 | -0.0 | 21 |
| 150-200 | 124 | 115 | -0.2 | 14 |
| 200-250 | 115 | 130 | 0.3 | 19 |
| 250-300 | 130 | 377 | 4.9 | 253 |
| 300-350 | 377 | 1502 | 22.5 | 1511 |
| 350-400 | 1502 | 3820 | 46.4 | 2720 |
| 400-450 | 3820 | 3603 | -4.3 | 3126 |
| 450-500 | 3603 | 5061 | 29.2 | 1972 |
| 500-550 | 5061 | 4610 | -9.0 | 874 |
| 550-600 | 4610 | 5155 | 10.9 | 711 |
| 600-650 | 5155 | 5734 | 11.6 | 1065 |
| 650-700 | 5734 | 4818 | -18.3 | 1107 |
| 700-750 | 4818 | 4818 | -0.0 | 1043 |
| 750-800 | 4818 | 5328 | 10.2 | 1248 |
| 800-850 | 5328 | 4841 | -9.7 | 900 |
| 850-900 | 4841 | 4873 | 0.6 | 642 |
| 900-950 | 4873 | 4912 | 0.8 | 552 |
| 950-1000 | 4912 | 5015 | 2.1 | 432 |

## andes
andes (897 km, max 5468 m)

![[section-andes.png]]

| km | start m | end m | m per km | relief in window m |
|---|---|---|---|---|
| 0-50 | -2217 | 643 | 57.2 | 3368 |
| 50-100 | 643 | 782 | 2.8 | 852 |
| 100-150 | 782 | 1849 | 21.3 | 1287 |
| 150-200 | 1849 | 2484 | 12.7 | 1008 |
| 200-250 | 2484 | 2303 | -3.6 | 988 |
| 250-300 | 2303 | 3653 | 27.0 | 1326 |
| 300-350 | 3653 | 4591 | 18.8 | 1840 |
| 350-400 | 4591 | 4118 | -9.5 | 557 |
| 400-450 | 4118 | 3889 | -4.6 | 718 |
| 450-500 | 3889 | 3412 | -9.5 | 961 |
| 500-550 | 3412 | 3018 | -7.9 | 1726 |
| 550-600 | 3018 | 2362 | -13.1 | 3482 |
| 600-650 | 2362 | 349 | -40.2 | 2717 |
| 650-700 | 349 | 434 | 1.7 | 144 |
| 700-750 | 434 | 247 | -3.8 | 228 |
| 750-800 | 247 | 223 | -0.5 | 26 |
| 800-850 | 223 | 206 | -0.3 | 20 |
| 850-900 | 206 | 194 | -0.2 | 15 |

## plains-rockies-utah
plains-rockies-utah (941 km, max 3918 m)

![[section-plains-rockies-utah.png]]

| km | start m | end m | m per km | relief in window m |
|---|---|---|---|---|
| 0-50 | 757 | 855 | 2.0 | 110 |
| 50-100 | 855 | 963 | 2.2 | 145 |
| 100-150 | 963 | 1070 | 2.1 | 152 |
| 150-200 | 1070 | 1227 | 3.1 | 189 |
| 200-250 | 1227 | 1377 | 3.0 | 145 |
| 250-300 | 1377 | 1511 | 2.7 | 170 |
| 300-350 | 1511 | 1574 | 1.3 | 142 |
| 350-400 | 1574 | 1719 | 2.9 | 212 |
| 400-450 | 1719 | 2210 | 9.8 | 640 |
| 450-500 | 2210 | 3329 | 22.4 | 1242 |
| 500-550 | 3329 | 3074 | -5.1 | 1311 |
| 550-600 | 3074 | 2215 | -17.2 | 1316 |
| 600-650 | 2215 | 2507 | 5.8 | 1421 |
| 650-700 | 2507 | 2379 | -2.6 | 606 |
| 700-750 | 2379 | 2213 | -3.3 | 510 |
| 750-800 | 2213 | 1895 | -6.4 | 654 |
| 800-850 | 1895 | 1851 | -0.9 | 302 |
| 850-900 | 1851 | 2536 | 13.7 | 1626 |
| 900-950 | 2536 | 2471 | -1.3 | 826 |

## france-alps-italy
france-alps-italy (370 km, max 3622 m)

![[section-france-alps-italy.png]]

| km | start m | end m | m per km | relief in window m |
|---|---|---|---|---|
| 0-50 | 250 | 254 | 0.1 | 254 |
| 50-100 | 254 | 1063 | 16.2 | 1271 |
| 100-150 | 1063 | 1605 | 10.8 | 2034 |
| 150-200 | 1605 | 2916 | 26.2 | 2849 |
| 200-250 | 2916 | 336 | -51.6 | 3247 |
| 250-300 | 336 | 132 | -4.1 | 402 |
| 300-350 | 132 | 88 | -0.9 | 50 |
| 350-400 | 88 | 76 | -0.3 | 21 |

## scotland
scotland (256 km, max 1163 m)

![[section-scotland.png]]

| km | start m | end m | m per km | relief in window m |
|---|---|---|---|---|
| 0-50 | -26 | 202 | 4.6 | 658 |
| 50-100 | 202 | 587 | 7.7 | 1159 |
| 100-150 | 587 | 534 | -1.1 | 774 |
| 150-200 | 534 | 445 | -1.8 | 528 |
| 200-250 | 445 | -51 | -9.9 | 577 |
| 250-300 | -51 | -54 | -0.1 | 4 |

## norway
norway (438 km, max 1484 m)

![[section-norway.png]]

| km | start m | end m | m per km | relief in window m |
|---|---|---|---|---|
| 0-50 | -84 | 444 | 10.6 | 847 |
| 50-100 | 444 | 618 | 3.5 | 1247 |
| 100-150 | 618 | 1054 | 8.7 | 1630 |
| 150-200 | 1054 | 1103 | 1.0 | 1470 |
| 200-250 | 1103 | 1166 | 1.3 | 423 |
| 250-300 | 1166 | 805 | -7.2 | 1072 |
| 300-350 | 805 | 417 | -7.8 | 828 |
| 350-400 | 417 | 527 | 2.2 | 670 |
| 400-450 | 527 | 425 | -2.0 | 355 |

## east-african-rift
east-african-rift (611 km, max 2459 m)

![[section-east-african-rift.png]]

| km | start m | end m | m per km | relief in window m |
|---|---|---|---|---|
| 0-50 | 1264 | 1142 | -2.4 | 179 |
| 50-100 | 1142 | 1268 | 2.5 | 136 |
| 100-150 | 1268 | 1358 | 1.8 | 198 |
| 150-200 | 1358 | 1559 | 4.0 | 283 |
| 200-250 | 1559 | 1800 | 4.8 | 253 |
| 250-300 | 1800 | 1136 | -13.3 | 798 |
| 300-350 | 1136 | 1255 | 2.4 | 795 |
| 350-400 | 1255 | 1579 | 6.5 | 986 |
| 400-450 | 1579 | 1221 | -7.2 | 1254 |
| 450-500 | 1221 | 1159 | -1.2 | 115 |
| 500-550 | 1159 | 995 | -3.3 | 666 |
| 550-600 | 995 | 568 | -8.5 | 467 |
| 600-650 | 568 | 488 | -1.6 | 62 |

Go back: [[Reference bank]].
