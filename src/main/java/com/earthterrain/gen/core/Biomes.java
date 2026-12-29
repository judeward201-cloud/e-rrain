package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;

/** Biome assignment from the final maps. */
public final class Biomes {
    private Biomes() {}

    private static final BiomeId[][] GRID = {
            {SNOWY_PLAINS, SNOWY_PLAINS, SNOWY_TAIGA, SNOWY_TAIGA, SNOWY_TAIGA},
            {PLAINS, PLAINS, TAIGA, TAIGA, TAIGA},
            {PLAINS, PLAINS, FOREST, BIRCH_FOREST, DARK_FOREST},
            {DESERT, SAVANNA, FOREST, FOREST, SPARSE_JUNGLE},
            {DESERT, SAVANNA, SAVANNA, SPARSE_JUNGLE, JUNGLE},
    };

    /**
     * Climate class of a land biome on the climate grid: {temperature bin, rain bin}, or null for biomes that are not
     * climate-grid biomes (water, shores, peaks, swamps). Used to keep incompatible biomes from touching.
     */
    public static int[] climateClass(BiomeId b) {
        return switch (b) {
            case SNOWY_PLAINS -> new int[]{0, 1};
            case SNOWY_TAIGA -> new int[]{0, 3};
            case PLAINS -> new int[]{2, 1};
            case TAIGA -> new int[]{1, 3};
            case FOREST -> new int[]{2, 2};
            case BIRCH_FOREST -> new int[]{2, 3};
            case DARK_FOREST -> new int[]{2, 4};
            case DESERT, BADLANDS -> new int[]{3, 0};
            case SAVANNA -> new int[]{3, 1};
            case SPARSE_JUNGLE -> new int[]{3, 4};
            case JUNGLE -> new int[]{4, 4};
            case GROVE, SNOWY_SLOPES, FROZEN_PEAKS, JAGGED_PEAKS -> new int[]{0, 3};
            case MEADOW -> new int[]{1, 2};
            case ALPINE_TUNDRA -> new int[]{0, 2};
            case TEMPERATE_RAINFOREST -> new int[]{2, 4};
            case COLD_STEPPE -> new int[]{1, 0};
            case FLOODPLAIN_FOREST -> new int[]{2, 3};
            case MEDITERRANEAN_SCRUB -> new int[]{3, 1};
            case BOREAL_BOG -> new int[]{1, 3};
            case CLOUD_FOREST -> new int[]{3, 4};
            case WINDSWEPT_FOREST -> new int[]{1, 3}; // spruce (G1.4.7.6): clashes with desert and badlands
            default -> null;
        };
    }

    /** True if the two biomes are more than one climate step apart (e.g. snowy taiga next to dark forest). */
    public static boolean incompatible(BiomeId a, BiomeId b) {
        int[] ca = climateClass(a), cb = climateClass(b);
        if (ca == null || cb == null) return false;
        return Math.abs(ca[0] - cb[0]) > 1 || Math.abs(ca[1] - cb[1]) > 3;
    }

    /** A biome between two incompatible ones, from the climate grid at the midpoint of their classes. */
    public static BiomeId between(BiomeId a, BiomeId b) {
        return between(a, b, new BiomeId[]{a, b});
    }

    /**
     * A biome between two incompatible ones that also fits every biome in {@code around} (the biomes it will touch):
     * fewest clashes (a clash with a snowy biome counts double, so snow always meets spruce), then nearest to the
     * midpoint of a and b on the climate grid. When no single biome fits both a and b, the result always fits a and
     * is the step next to a toward b, so between(a, b) and between(b, a) form a two-step band that fits together.
     */
    public static BiomeId between(BiomeId a, BiomeId b, BiomeId[] around) {
        int[] ca = climateClass(a), cb = climateClass(b);
        // The grid cell at the midpoint can itself clash with a side (GRID[3][2] is FOREST, class temperature 2, which
        // clashes with jungle). Take the grid biome that clashes with the fewest sides (a clash with a snowy side counts
        // double, so snow always meets spruce), then the nearest to the midpoint.
        double mt = (ca[0] + cb[0]) / 2.0, mr = (ca[1] + cb[1]) / 2.0;
        // Too far apart for one biome (snow against desert, G1.4.4.1): make a two-step band. Each side takes the step
        // next to itself (snow side taiga, desert side forest), so the band's two halves fit each other and their side.
        boolean bridgeable = false;
        for (BiomeId[] row : GRID) for (BiomeId g : row) if (!incompatible(g, a) && !incompatible(g, b)) bridgeable = true;
        if (!bridgeable) {
            mt = ca[0] + Math.signum(cb[0] - ca[0]); // temperature counts 4x below: the step must be one class over
            mr = ca[1] + (cb[1] - ca[1]) / 3.0;
        }
        BiomeId best = GRID[(ca[0] + cb[0]) / 2][(ca[1] + cb[1]) / 2];
        double bestScore = Double.MAX_VALUE;
        for (BiomeId[] row : GRID) {
            for (BiomeId g : row) {
                int[] cg = climateClass(g);
                int clashes = 0;
                for (BiomeId s : around) if (s != null && incompatible(g, s)) clashes += aboveTreeline(s) ? 2 : 1;
                double score = (!bridgeable && incompatible(g, a) ? 10000 : 0) + clashes * 100
                        + (bridgeable ? 1 : 4) * Math.abs(cg[0] - mt) + Math.abs(cg[1] - mr);
                if (score < bestScore) {
                    bestScore = score;
                    best = g;
                }
            }
        }
        return best;
    }

    /**
     * The centre of a three-step band (G1.4.4.5), or null when two steps are enough. Jungle against snow is four
     * temperature classes apart: the step next to each side (sparse jungle, taiga) still clash with each other, so the
     * middle of a border band takes a biome that fits both steps.
     */
    public static BiomeId middle(BiomeId a, BiomeId b, BiomeId[] around) {
        BiomeId sa = between(a, b, around), sb = between(b, a, around);
        if (!incompatible(sa, sb)) return null;
        return between(sa, sb, new BiomeId[]{sa, sb});
    }

    /** Biomes whose ground is snow-covered (snow blocks on high ground). Snow blocks appear nowhere else. */
    public static boolean shore(BiomeId b) {
        return b == BEACH || b == STONY_SHORE || b == SALT_MARSH;
    }

    static boolean peak(BiomeId b) {
        return b == STONY_PEAKS || b == JAGGED_PEAKS || b == FROZEN_PEAKS;
    }

    public static boolean ocean(BiomeId b) {
        return b.isOcean();
    }

    /** A land biome a column can take from its surroundings: not water, shore or peak. */
    public static boolean isLand(BiomeId b) {
        return b != RIVER && b != FROZEN_RIVER && !ocean(b) && !shore(b) && !peak(b);
    }

    /** Lowest ground for peaks, highest for a beach (G1.4.7.3/4). */
    public static final int PEAK_MIN_Y = 110, BEACH_MAX_Y = 75;

    /** Sea-level temperature under which the sea freezes (about -4 C), and up to which open water beside the ice is cold (4 C). */
    static final double SEA_ICE = 0.22, COLD_SEA = 0.38;

    /** The open sea for a temperature: ice, cold, temperate, warm, never ice right beside temperate water. */
    public static BiomeId sea(double t, boolean deep) {
        if (t < SEA_ICE) return FROZEN_OCEAN;
        if (t < COLD_SEA) return deep ? DEEP_COLD_OCEAN : COLD_OCEAN;
        return deep ? DEEP_OCEAN : t > 0.8 ? WARM_OCEAN : OCEAN;
    }

    /**
     * A fixed replacement for a map biome that doesn't fit the column's real ground and water, or null (G1.4.7.2-4):
     * shores under more than 3 blocks of sea become sea, sea biomes on dry ground up to y70 become shore.
     * {@code waterTop} is Integer.MIN_VALUE for a dry column.
     */
    public static BiomeId refine(BiomeId b, int surfaceY, int waterTop, boolean riverOrLake, double t, double slope) {
        boolean wet = waterTop != Integer.MIN_VALUE && waterTop > surfaceY;
        if (shore(b) && wet && !riverOrLake && waterTop - surfaceY > 3) {
            return sea(t, false);
        }
        if (ocean(b) && !wet && surfaceY <= 70) return slope > 0.5 ? STONY_SHORE : BEACH;
        return null;
    }

    /**
     * The biome of river and lake water at height {@code level} (blocks above the sea) for the climate at sea level: frozen where the
     * land beside it may carry lasting snow ({@link #snowAllowed}). Only smooth numbers that change one way down a river, never the map
     * cell's biome, so a stretch does not switch back and forth (G1.4.15).
     */
    public static BiomeId river(double level, double tsl, double lapseRate) {
        return snowAllowed(level, tsl) && tsl - Math.max(level, 0) / 1000 * lapseRate < 0.3 ? FROZEN_RIVER : RIVER;
    }

    /** Whether the column needs a land biome from its surroundings: dry river biome, high shore, low peak, dry sea. */
    public static boolean needsLand(BiomeId b, int surfaceY, int waterTop, boolean riverOrLake) {
        boolean wet = waterTop != Integer.MIN_VALUE && waterTop > surfaceY;
        if (b == RIVER || b == FROZEN_RIVER) return !riverOrLake && !wet;
        if (b == BEACH || b == SALT_MARSH) return !wet && surfaceY > BEACH_MAX_Y;
        if (peak(b)) return surfaceY < PEAK_MIN_Y;
        if (ocean(b)) return !wet && surfaceY > 70;
        return false;
    }

    /**
     * Climate-grid biome for a climate, for a column with no land biome nearby: a strip among bare rock. Scrub instead
     * of desert or savanna and windswept forest instead of taiga, so no speck of them lies close to the other (G1.4.8.3).
     */
    public static BiomeId landFor(double t, double r) {
        BiomeId b = GRID[tempBin(t)][rainBin(r)];
        return b == DESERT || b == SAVANNA ? MEDITERRANEAN_SCRUB : b == TAIGA ? WINDSWEPT_FOREST : b;
    }

    public static boolean snowy(BiomeId b) {
        return switch (b) {
            case SNOWY_PLAINS, SNOWY_TAIGA, GROVE, SNOWY_SLOPES, FROZEN_PEAKS, JAGGED_PEAKS -> true;
            default -> false;
        };
    }

    /** Snowy biomes plus treeless alpine tundra: temperate forests keep a spruce belt between themselves and these. */
    static boolean aboveTreeline(BiomeId b) {
        return snowy(b) || b == ALPINE_TUNDRA;
    }

    /**
     * Permanent snow (G1.4.9, user 2026-12-18): snowy biomes only in a cold (tundra) climate, where even the sea-level
     * temperature is in the coldest bin, or on mountains above this height (Y 800). {@code TUNDRA}: that temperature. Below it, cold high ground made
     * by the lapse rate alone gets taiga and, above the spruce line, the mix of {@link #aboveSpruce}.
     */
    public static final double SNOW_LINE = 737, TUNDRA = 0.2;

    /** Tools turn this off to measure the snow cover from before G1.4.9. */
    public static volatile boolean SNOW_LINE_ON = true;

    /** True where a snowy biome may stand: tundra climate, or above {@link #SNOW_LINE}. */
    static boolean snowAllowed(double h, double tsl) {
        return !SNOW_LINE_ON || h > SNOW_LINE || tsl < TUNDRA;
    }

    /**
     * Temperature where the hot biomes start (desert, badlands, scrub, sparse jungle): 0.58 is 14 C (C = t x 50 - 15).
     * Real deserts start at about 18 C (0.66); 14 stays (user, 2026-12-29, G1.4.8.2), as 18 only costs badlands and scrub. Not final, so tools can measure other values.
     */
    public static volatile double HOT = 0.58;

    /** Temperature where desert and badlands start; hot, dry land below it is scrub. No effect up to {@link #HOT} (G1.4.8.2). */
    public static volatile double DESERT_MIN = 0.58;

    /** Temperature where scrub gives way to savanna (18 C). */
    static final double SAVANNA_MIN = 0.66;

    /**
     * Smoothed height (blocks above the sea) from which hot, dry land is badlands instead of desert. 250 instead of 150
     * (user, 2026-12-29, G1.4.14): desert 2.4 -> 4.8% of land, badlands 4.4 -> 2.0%. Not final, so tools can measure other values.
     */
    public static volatile double BADLANDS_MIN_H = 250;

    /** Hot, dry land by temperature and smoothed height. Below HOT only through the neighbour rule, which must stay desert. */
    static BiomeId dryHot(double t, double h) {
        return DESERT_MIN > HOT && t < DESERT_MIN ? MEDITERRANEAN_SCRUB : h > BADLANDS_MIN_H ? BADLANDS : DESERT;
    }

    static int tempBin(double t) {
        return t < 0.2 ? 0 : t < 0.38 ? 1 : t < HOT ? 2 : t < 0.72 ? 3 : 4;
    }

    static int rainBin(double r) {
        return r < 0.18 ? 0 : r < 0.33 ? 1 : r < 0.5 ? 2 : r < 0.7 ? 3 : 4;
    }

    /** Temperature where spruce stops on a mountain below the snow line: 0.2 is about -5 C (G1.4.10). */
    static final double SPRUCE_LINE = 0.2;
    private static final Simplex HIGH = new Simplex(0x7A1BE5L);

    /**
     * The biome of cold high ground without lasting snow (G1.4.10), or null where spruce still grows. Above the spruce
     * line it follows slope and rain: bare rock where steep, windswept hills where rough or dry, meadow where wet, and
     * alpine tundra only on the gentle, coldest tops. The spruce line climbs in hollows and drops on ridges
     * ({@code hollow}: blocks the ground lies below its surroundings) and wanders with noise, as do the other limits,
     * so nothing changes along one height.
     */
    static BiomeId aboveSpruce(double h, double t, double r, double slope, double hollow, int gi, int gj) {
        double a = HIGH.noise(gi / 21.0, gj / 21.0), b = HIGH.noise(gi / 17.0 + 400, gj / 17.0 - 900);
        double line = SPRUCE_LINE + 0.025 * a - 0.03 * Grid.clamp(hollow / 40, -1, 1) - 0.1 * (1 - Grid.smoothstep(150, 260, h));
        if (t >= line) return null;
        double sl = slope + 0.08 * b, rain = r + 0.05 * a;
        if (sl > 0.85) return STONY_PEAKS;
        if (sl > 0.5 || rain < 0.27) return WINDSWEPT_HILLS;
        if (t + 0.03 * b < 0.09 && sl < 0.35) return ALPINE_TUNDRA;
        return rain > 0.38 ? MEADOW : sl < 0.3 ? ALPINE_TUNDRA : WINDSWEPT_HILLS;
    }

    /** Cells before biomes are picked: fixed biomes (water, shores, peaks...) and climate-grid bins for the rest. */
    record Cells(BiomeId[] out, boolean[] grid, int[] tBin, int[] rBin, float[] oceanDist, float[] wetDist, float[] tb) {}

    static Cells classify(RegionMaps m) {
        int n = m.n, cs = m.cellSize, cells = n * n;
        float[] h = m.height;
        boolean[] ocean = new boolean[cells], wet = new boolean[cells];
        for (int c = 0; c < cells; c++) {
            ocean[c] = h[c] <= 0;
            wet[c] = m.river[c] != 0 || m.isLake(c);
        }
        float[] oceanDist = Grid.chamfer(ocean, n), wetDist = Grid.chamfer(wet, n);
        float[] tb = m.temp.clone(), rb = m.rain.clone();
        Grid.boxBlur(tb, n, 1, 1);
        Grid.boxBlur(rb, n, 1, 1);

        float[] shape = h.clone();
        Grid.boxBlur(shape, n, 4, 1);
        float[] rough = m.slope.clone(); // smoothed: the raw slope flips from cell to cell
        Grid.boxBlur(rough, n, 1, 2);
        BiomeId[] out = new BiomeId[cells];
        boolean[] grid = new boolean[cells];
        int[] tBin = new int[cells], rBin = new int[cells];
        for (int c = 0; c < cells; c++) {
            double hh = h[c], t = m.temp[c], sl = m.slope[c], r = m.rain[c];
            boolean snowOk = snowAllowed(hh, m.tsl[c]);
            BiomeId high;
            if (m.delta != null && m.delta[c] == 2) {
                out[c] = RIVER;
            } else if (m.delta != null && m.delta[c] == 1 && hh > 0 && t >= 0.3 && m.river[c] == 0) {
                out[c] = tempBin(tb[c]) == 4 && r > 0.3 ? MANGROVE_SWAMP : r > 0.45 && hh > 0.8 && tempBin(tb[c]) >= 2 ? SWAMP : SALT_MARSH;
            } else if (hh <= 0) {
                out[c] = sea(t, hh < -110);
                // Shallow continental shelves: coral on hot coasts, kelp forests on cool ones.
                if (hh > -20 && hh < -2 && t > 0.75) out[c] = CORAL_SHELF;
                else if (hh > -45 && hh < -8 && t >= SEA_ICE && t < 0.55) out[c] = KELP_SHELF;
            } else if (m.isLake(c)) {
                out[c] = RIVER;
            } else if (m.river[c] != 0 && m.flow[c] >= 7) {
                out[c] = RIVER;
            } else if (oceanDist[c] * cs <= 48 && hh < 25 && (m.delta == null || m.delta[c] != 1)) {
                out[c] = sl > 0.5 ? STONY_SHORE : (hh < 4 && sl < 0.03 && t >= 0.38) ? SALT_MARSH : BEACH;
            } else if (sl > 1.25) {
                out[c] = t < 0.15 && snowOk ? JAGGED_PEAKS : STONY_PEAKS;
            } else if (t < 0.3 && hh > 200 && snowOk) {
                out[c] = t < 0.15 ? (sl > 0.7 ? FROZEN_PEAKS : SNOWY_SLOPES) : (r > 0.35 ? GROVE : SNOWY_SLOPES);
            } else if (!snowOk && hh > 150 && (high = aboveSpruce(hh, tb[c], rb[c], rough[c], shape[c] - hh, m.globalI(c), m.globalJ(c))) != null) {
                out[c] = high;
            } else if (hh < 40 && sl < 0.08 && r > 0.45 && wetDist[c] * cs <= 64 && tempBin(tb[c]) >= 2) {
                out[c] = tempBin(tb[c]) == 4 ? MANGROVE_SWAMP : SWAMP;
            } else {
                grid[c] = true;
                tBin[c] = tempBin(tb[c]);
                if (tBin[c] == 0 && !snowOk) tBin[c] = 1; // cold only from height, below the snow line: no snowy taiga
                rBin[c] = rainBin(rb[c]);
            }
        }
        return new Cells(out, grid, tBin, rBin, oceanDist, wetDist, tb);
    }

    /**
     * Neighbour rule (spec "Biome assignment"): no jumps of more than 2 grid steps between touching grid cells without a
     * 250-block height difference. Moves both cells of a jump to their midpoint, up to 5 passes. Returns edges smoothed.
     */
    static int neighbourRule(boolean[] grid, int[] tBin, int[] rBin, float[] h, int n) {
        int smoothed = 0;
        for (int pass = 0; pass < 5; pass++) {
            int changed = 0;
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    int c = j * n + i;
                    if (!grid[c]) continue;
                    for (int q = 0; q < 2; q++) {
                        int ni = i + (q == 0 ? 1 : 0), nj = j + (q == 1 ? 1 : 0);
                        if (ni >= n || nj >= n) continue;
                        int nc = nj * n + ni;
                        if (!grid[nc]) continue;
                        int dist = Math.max(Math.abs(tBin[c] - tBin[nc]), Math.abs(rBin[c] - rBin[nc]));
                        if (dist > 2 && Math.abs(h[c] - h[nc]) < 250) {
                            int mt = (tBin[c] + tBin[nc]) / 2, mr = (rBin[c] + rBin[nc]) / 2;
                            tBin[c] = tBin[nc] = mt;
                            rBin[c] = rBin[nc] = mr;
                            changed++;
                        }
                    }
                }
            }
            smoothed += changed;
            if (changed == 0) break;
        }
        return smoothed;
    }

    /** Touching grid cells that still break the neighbour rule (for tests). */
    static int ruleViolations(boolean[] grid, int[] tBin, int[] rBin, float[] h, int n) {
        int bad = 0;
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) for (int q = 0; q < 2; q++) {
            int ni = i + (q == 0 ? 1 : 0), nj = j + (q == 1 ? 1 : 0);
            if (ni >= n || nj >= n) continue;
            int c = j * n + i, nc = nj * n + ni;
            if (!grid[c] || !grid[nc]) continue;
            int dist = Math.max(Math.abs(tBin[c] - tBin[nc]), Math.abs(rBin[c] - rBin[nc]));
            if (dist > 2 && Math.abs(h[c] - h[nc]) < 250) bad++;
        }
        return bad;
    }

    public static void assign(RegionMaps m) {
        int n = m.n, cs = m.cellSize, cells = n * n;
        float[] h = m.height;
        Cells k = classify(m);
        BiomeId[] out = k.out();
        boolean[] grid = k.grid();
        int[] tBin = k.tBin(), rBin = k.rBin();
        float[] oceanDist = k.oceanDist(), wetDist = k.wetDist(), tb = k.tb();
        m.smoothedEdges = neighbourRule(grid, tBin, rBin, h, n);
        // Badlands from smoothed height, so desert and badlands don't flip cell by cell on rough ground (G1.4.7.6).
        float[] hs = h.clone();
        Grid.boxBlur(hs, n, 3, 1);

        for (int c = 0; c < cells; c++) {
            if (grid[c]) {
                BiomeId b = GRID[tBin[c]][rBin[c]];
                double hh = h[c], sl = m.slope[c];
                if (b == DESERT) b = dryHot(tb[c], hs[c]);
                int tb0 = tBin[c], rb0 = rBin[c];
                // E-rrain biomes for climates vanilla doesn't cover well.
                if (tb0 == 1 && rb0 <= 1) b = COLD_STEPPE;
                if (tb0 == 1 && rb0 >= 3 && sl < 0.04 && hh < 120) b = BOREAL_BOG;
                if ((tb0 == 2 || tb0 == 1) && rb0 == 4 && oceanDist[c] * cs <= 3000) b = TEMPERATE_RAINFOREST;
                if (tb0 == 3 && rb0 == 1 && tb[c] < SAVANNA_MIN) b = MEDITERRANEAN_SCRUB;
                if (tb0 >= 3 && rb0 == 4 && hh > 250 && sl > 0.4) b = CLOUD_FOREST;
                if (tb0 >= 2 && rb0 >= 2 && sl < 0.05 && hh < 80 && m.hand[c] < 4 && wetDist[c] * cs <= 96
                        && (b == FOREST || b == BIRCH_FOREST || b == PLAINS || b == DARK_FOREST)) b = FLOODPLAIN_FOREST;
                // Windswept forest is spruce: only on temperate hills, never next to hot dry land (G1.4.7.6).
                if ((hh > 200 || sl > 0.5) && tb0 <= 2 && (b == PLAINS || b == SAVANNA)) {
                    if (m.rain[c] >= 0.33 && tb0 <= 1) b = WINDSWEPT_FOREST;
                    else if (hh > 300 && sl > 0.5) b = WINDSWEPT_HILLS;
                }
                out[c] = b;
            }
            m.biome[c] = (byte) out[c].ordinal();
        }

        boolean[] noSnow = new boolean[cells];
        for (int c = 0; c < cells; c++) noSnow[c] = !snowAllowed(h[c], m.tsl[c]);
        treelineBelt(m.biome, n);
        for (int pass = 0; pass < 6 && mergeTinyPatches(m.biome, n, noSnow) > 0; pass++) { }
        // A merged patch can now touch snow (groves and peaks have no climate class): keep the treeline belt.
        treelineBelt(m.biome, n);
        jungleEdge(m.biome, n);
        // The belts can leave or cut off small pieces: merge once more, then restore the belts' rules (G1.4.7.6).
        for (int pass = 0; pass < 3 && mergeTinyPatches(m.biome, n, noSnow) > 0; pass++) { }
        snowScraps(m.biome, n, h, m.tsl);
        treelineBelt(m.biome, n);
        clashStep(m.biome, n);
        jungleEdge(m.biome, n);
        m.biomeGaps = null; // distances of an earlier pick
    }

    /**
     * Last safety step (G1.4.7.7): a hot-class cell (desert, savanna, scrub, badlands...) still touching a boreal or
     * snowy cell within 2 cells (the cell warp can bring cells 2 apart side by side), becomes forest, the step between them.
     * Cold steppe as close to temperate rainforest becomes taiga (G1.4.10). Returns cells changed.
     */
    static int clashStep(byte[] biome, int n) {
        byte[] src = biome.clone();
        int changed = 0;
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int[] cl = climateClass(BiomeId.byId(src[j * n + i]));
            boolean steppe = src[j * n + i] == (byte) COLD_STEPPE.ordinal();
            if (cl == null || cl[0] < 3 && !steppe || src[j * n + i] == (byte) FOREST.ordinal()) continue;
            boolean cold = false;
            for (int dj = -2; dj <= 2 && !cold; dj++) for (int di = -2; di <= 2; di++) {
                int ni = i + di, nj = j + dj;
                if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                int[] o = climateClass(BiomeId.byId(src[nj * n + ni]));
                if (steppe ? src[nj * n + ni] == (byte) TEMPERATE_RAINFOREST.ordinal() : o != null && o[0] <= 1) { cold = true; break; }
            }
            if (cold) { biome[j * n + i] = (byte) (steppe ? TAIGA : FOREST).ordinal(); changed++; }
        }
        return changed;
    }

    /**
     * Jungle cells touching a biome they clash with (hot-climate forest, GRID[3][2], one grid step from jungle but two
     * climate classes) become sparse jungle where that fits all 8 neighbours (G1.4.7.1). Returns cells changed.
     */
    static int jungleEdge(byte[] biome, int n) {
        byte[] src = biome.clone();
        int changed = 0;
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            if (BiomeId.byId(src[j * n + i]) != JUNGLE) continue;
            boolean clash = false, fits = true;
            for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                int ni = i + di, nj = j + dj;
                if ((di == 0 && dj == 0) || ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                BiomeId o = BiomeId.byId(src[nj * n + ni]);
                if (incompatible(JUNGLE, o)) clash = true;
                if (incompatible(SPARSE_JUNGLE, o)) fits = false;
            }
            if (clash && fits) { biome[j * n + i] = (byte) SPARSE_JUNGLE.ordinal(); changed++; }
        }
        return changed;
    }

    /**
     * Patches of a land biome smaller than this many cells (32x32 blocks each) merge into their surroundings: 49 cells
     * (0.05 km²) for zonal biomes, 8 for belt and azonal ones (vault Reference/Biomes "How to check biomes", G1.4.7.6).
     */
    static final int TINY = 8, TINY_ZONAL = 49;

    /** Biomes the tiny-patch merge may remove: climate-grid biomes and lowland wetlands. */
    static boolean mergeable(BiomeId b) {
        return climateClass(b) != null || b == SWAMP || b == MANGROVE_SWAMP || b == WINDSWEPT_HILLS;
    }

    /** Biomes of cold high ground whose small patches may also join windswept hills, which have no climate class (G1.4.10). */
    private static boolean highGround(BiomeId b) {
        return b == ALPINE_TUNDRA || b == MEADOW || b == TAIGA || b == COLD_STEPPE;
    }

    /**
     * A patch on high ground is an island when every land biome around it is two or more climate classes off, such as
     * dry cold steppe inside taiga (G1.4.11). Islands under this many cells (0.25 km²) merge too; 0 turns this off (tools).
     */
    public static volatile int ISLAND_CELLS = 244;

    /** True if none of the land biomes in {@code around} is within one climate class of {@code b}. */
    static boolean island(BiomeId b, Iterable<Byte> around) {
        int[] a = climateClass(b);
        if (a == null) return false;
        boolean land = false;
        for (byte o : around) {
            BiomeId n = BiomeId.byId(o);
            if (!isLand(n)) continue;
            int[] c = climateClass(n);
            if (c == null || Math.abs(a[0] - c[0]) < 2 && Math.abs(a[1] - c[1]) < 2) return false;
            land = true;
        }
        return land;
    }

    static int tinyFor(BiomeId b) {
        return switch (b) {
            case FLOODPLAIN_FOREST, SWAMP, MANGROVE_SWAMP, BOREAL_BOG, SALT_MARSH, MEADOW, GROVE, ALPINE_TUNDRA, CLOUD_FOREST,
                 WINDSWEPT_HILLS, WINDSWEPT_FOREST, SNOWY_SLOPES -> TINY;
            // Badlands and desert are big dry-land forms: a patch under ~0.25 km² reads as a stray (G1.4.7.8).
            case BADLANDS, DESERT -> 244;
            default -> TINY_ZONAL;
        };
    }

    static int mergeTinyPatches(byte[] biome, int n) {
        return mergeTinyPatches(biome, n, null);
    }

    /**
     * Stray tiny biomes (G1.4.6): a patch of a climate-grid biome smaller than {@link #TINY} cells takes the most common
     * biome around it, if that fits every biome the patch touches. Shores, water and peaks
     * neither merge nor spread. Patches touching the map edge are left alone (their size is unknown). Returns patches
     * merged. A patch with ground where snow may not lie ({@code noSnow}, or null) never joins a snowy biome (G1.4.10).
     */
    static int mergeTinyPatches(byte[] biome, int n, boolean[] noSnow) {
        boolean[] seen = new boolean[n * n];
        int[] queue = new int[n * n];
        int merged = 0;
        for (int start = 0; start < n * n; start++) {
            if (seen[start]) continue;
            byte b = biome[start];
            int head = 0, tail = 0;
            queue[tail++] = start;
            seen[start] = true;
            boolean edge = false;
            java.util.Map<Byte, Integer> around = new java.util.HashMap<>();
            // Every biome the patch touches, diagonals too: the merged biome must fit them all (G1.4.4.6: a taiga belt
            // patch merged into rainforest that touched grove at a corner).
            java.util.Set<Byte> touch = new java.util.HashSet<>();
            while (head < tail) {
                int c = queue[head++], i = c % n, j = c / n;
                if (i == 0 || j == 0 || i == n - 1 || j == n - 1) edge = true;
                if (!edge) {
                    for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                        byte o = biome[c + dj * n + di];
                        if (o != b) touch.add(o);
                    }
                }
                int[] nb = {i > 0 ? c - 1 : -1, i < n - 1 ? c + 1 : -1, j > 0 ? c - n : -1, j < n - 1 ? c + n : -1};
                for (int o : nb) {
                    if (o < 0) continue;
                    if (biome[o] == b) {
                        if (!seen[o]) { seen[o] = true; queue[tail++] = o; }
                    } else around.merge(biome[o], 1, Integer::sum);
                }
            }
            BiomeId own = BiomeId.byId(b);
            if (edge || !mergeable(own)) continue;
            if (tail >= tinyFor(own) && !(tail < ISLAND_CELLS && highGround(own) && island(own, around.keySet()))) continue;
            // Fewest clashes with what the patch touches, then the most common neighbour. A clash left here is with a
            // neighbour the treeline belt and jungle edge steps run after this fix (G1.4.7.6: patches that fit no
            // neighbour stayed as strays).
            boolean bare = false;
            for (int q = 0; q < tail && noSnow != null && !bare; q++) bare = noSnow[queue[q]];
            byte best = -1; int bestCount = 0, bestClash = Integer.MAX_VALUE;
            for (var e : around.entrySet()) {
                BiomeId cand = BiomeId.byId(e.getKey());
                if (climateClass(cand) == null && !(cand == WINDSWEPT_HILLS && highGround(BiomeId.byId(b))) || bare && snowy(cand)) continue;
                int clash = 0;
                boolean snowClash = false;
                for (byte o : touch) if (incompatible(cand, BiomeId.byId(o))) { clash++; snowClash |= aboveTreeline(BiomeId.byId(o)); }
                if (snowClash) continue; // never against snow (G1.4.4.6)
                if (clash < bestClash || (clash == bestClash && e.getValue() > bestCount)) {
                    best = e.getKey(); bestCount = e.getValue(); bestClash = clash;
                }
            }
            if (best < 0) continue;
            for (int q = 0; q < tail; q++) biome[queue[q]] = best;
            merged++;
        }
        return merged;
    }

    /** Snowless scraps under this many cells (0.1 km²) inside a snowfield are too small to read as a place (G1.4.8.6); 0 turns this off (tools). */
    public static volatile int SCRAP_CELLS = 96;
    /** Snow covers a scrap only this close to where it may lie anyway: sea-level temperature over the tundra limit, blocks under {@link #SNOW_LINE}. */
    static final double SCRAP_WARMER = 0.03, SCRAP_LOWER = 40;

    /**
     * Small scraps of snowless land inside a snowfield, of whatever biomes, take the commonest snowy biome around them
     * (G1.4.8.6). Not where the climate or the height is clearly too warm for snow: a real valley stays green. At least
     * two thirds of the land round a scrap must be snowy. Scraps on the map edge stay (their size is unknown). Returns scraps covered.
     */
    static int snowScraps(byte[] biome, int n, float[] h, float[] tsl) {
        boolean[] seen = new boolean[n * n];
        int[] queue = new int[n * n];
        int covered = 0;
        for (int start = 0; start < n * n; start++) {
            if (seen[start] || !green(biome[start])) continue;
            int head = 0, tail = 0, snow = 0, bare = 0;
            boolean keep = false;
            int[] around = new int[BiomeId.values().length];
            queue[tail++] = start;
            seen[start] = true;
            while (head < tail) {
                int c = queue[head++], i = c % n, j = c / n;
                if (i == 0 || j == 0 || i == n - 1 || j == n - 1) { keep = true; continue; }
                if (tsl[c] >= TUNDRA + SCRAP_WARMER && h[c] < SNOW_LINE - SCRAP_LOWER) keep = true;
                for (int o : new int[]{c - 1, c + 1, c - n, c + n}) {
                    if (green(biome[o])) { if (!seen[o]) { seen[o] = true; queue[tail++] = o; } }
                    else if (snowy(BiomeId.byId(biome[o]))) { snow++; around[biome[o]]++; }
                    else if (peak(BiomeId.byId(biome[o]))) bare++;
                }
            }
            if (keep || tail >= SCRAP_CELLS || snow == 0 || snow < 2 * bare) continue;
            int best = -1;
            for (int b = 0; b < around.length; b++) if (!peak(BiomeId.byId((byte) b)) && around[b] > (best < 0 ? 0 : around[best])) best = b;
            if (best < 0) continue; // only peaks around
            for (int q = 0; q < tail; q++) biome[queue[q]] = (byte) best;
            covered++;
        }
        return covered;
    }

    private static boolean green(byte b) {
        BiomeId id = BiomeId.byId(b);
        return isLand(id) && !snowy(id);
    }

    /**
     * Treeline belt (G1.4.4.3): forests and hot biomes never touch snow. Steps from snow outward: taiga (spruce), then
     * forest, then the hot biome, each step one climate class apart. Distance is in cells (Chebyshev), through rivers
     * and lakes too. Temperate cells within 2 cells of snow become taiga; hot cells become taiga within 1 cell and forest
     * within 3 (so a hot cell never meets the temperate cells' taiga either); jungle also gets sparse jungle within 5.
     */
    static void treelineBelt(byte[] biome, int n) {
        byte[] snap = biome.clone();
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                BiomeId b = BiomeId.byId(snap[c]);
                int[] cl = climateClass(b);
                if (cl == null || cl[0] < 2 || snowy(b)) continue;
                int reach = cl[0] >= 4 ? 5 : cl[0] >= 3 ? 3 : 2, d = reach + 1;
                for (int dj = -reach; dj <= reach; dj++) {
                    for (int di = -reach; di <= reach; di++) {
                        int ni = i + di, nj = j + dj;
                        if (ni >= 0 && nj >= 0 && ni < n && nj < n && aboveTreeline(BiomeId.byId(snap[nj * n + ni]))) {
                            d = Math.min(d, Math.max(Math.abs(di), Math.abs(dj)));
                        }
                    }
                }
                if (d > reach) continue;
                BiomeId belt = d >= 4 ? SPARSE_JUNGLE : cl[0] >= 3 && d >= 2 ? FOREST : TAIGA;
                biome[c] = (byte) belt.ordinal();
            }
        }
    }
}
