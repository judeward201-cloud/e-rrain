package com.earthterrain.slide.core;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Volcanoes;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.quake.core.Site;
import java.util.List;

/**
 * The instability map of one region (G4.3.1): for every map cell what could slide there and how easily ({@link Slope}), worked out from the
 * finished maps, which it only reads. Nothing is saved: it takes a second at most and is only needed where something is about to happen.
 *
 * <p>The land has stood for a long time, so no cell slides in usual weather: where the sum says it would, that much soil has already gone
 * ({@link #STANDS}). That is why the steepest slopes are bare rock and score low, and steep soft wet ones just below them score highest.
 */
public final class Instability {
    /** Safety every slope has at least in usual weather. */
    static final double STANDS = 1.12;
    /** Most slopes hold better than that, because they came through the storms and quakes of the past: by up to so much on soft wet ground, and more on hard and on dry. */
    static final double SPARE = 0.6, SPARE_HARD = 0.6, SPARE_DRY = 0.5;
    /** Soil thinner than this (blocks) is none. */
    static final double THIN = 0.6;
    /** Friction of a soft bed under harder ones, cohesion there, and how thick the pack that slides is (blocks). */
    static final double BED_RUB = 0.36, BED_STICKS = 0.7, PACK = 9;
    /** Risk from which a cell counts as unstable ground in {@link #bodies}. */
    public static final double UNSTABLE = 0.5;

    public final RegionMaps maps;
    private final Slope[] cells;

    public Instability(RegionMaps m, WorldNoise wn) {
        maps = m;
        int n = m.n, cs = m.cellSize;
        cells = new Slope[n * n];
        RockField rocks = new RockField(wn);
        // Level of the beds at each cell and at its neighbours' heights: how the beds tilt.
        double[] at = new double[n * n], east = new double[n * n], west = new double[n * n], south = new double[n * n], north = new double[n * n], up = new double[n * n];
        byte[] rock = new byte[n * n], under = new byte[n * n];
        for (int j = 1; j < n - 1; j++) for (int i = 1; i < n - 1; i++) {
            int c = j * n + i, y = y(m, c);
            rocks.column((m.globalI(c) * cs) + cs / 2, m.globalJ(c) * cs + cs / 2);
            at[c] = rocks.bedLevel(y);
            up[c] = (rocks.bedLevel(y + 8) - rocks.bedLevel(y - 8)) / 16;
            // This column's level at the heights of the cells beside it: they read it as their neighbour's.
            east[c] = rocks.bedLevel(y(m, c - 1));
            west[c] = rocks.bedLevel(y(m, c + 1));
            south[c] = rocks.bedLevel(y(m, c - n));
            north[c] = rocks.bedLevel(y(m, c + n));
            rock[c] = (byte) rocks.rock(y - 2);
            under[c] = (byte) rocks.rock(y - 2 - (int) PACK);
        }
        List<Volcanoes.Volcano> volcanoes = Volcanoes.ENABLED ? wn.volcanoes.in(m.originX - 4000, m.originZ - 4000, m.originX + n * cs + 4000, m.originZ + n * cs + 4000) : List.of();
        for (int c = 0; c < cells.length; c++) {
            int i = c % n, j = c / n;
            boolean edge = i < 2 || j < 2 || i > n - 3 || j > n - 3;
            if (edge || m.height[c] <= 0 || m.isLake(c) || m.river[c] != 0) { cells[c] = Slope.NOTHING; continue; }
            Slope soil = soil(m, wn, c, volcanoes);
            double tilt = Math.max(0.2, up[c]);
            // Where the beds rise to the east, level falls to the east: the plane of a bed goes up by -dLevel/dx over dLevel/dy.
            double bx = -(east[c + 1] - west[c - 1]) / (2 * cs) / tilt, bz = -(south[c + n] - north[c - n]) / (2 * cs) / tilt;
            Slope beds = beds(m, wn, c, soil, bx, bz, rock[c], under[c]);
            cells[c] = beds.risk() > soil.risk() ? beds : soil;
        }
    }

    private static int y(RegionMaps m, int c) {
        return 63 + (int) Math.round(m.height[c]);
    }

    /** What could slide in a cell, by its index in the maps. */
    public Slope at(int c) {
        return cells[c];
    }

    /** Soil, weathered rock or ash on a cell. */
    private static Slope soil(RegionMaps m, WorldNoise wn, int c, List<Volcanoes.Volcano> volcanoes) {
        int n = m.n, cs = m.cellSize;
        double gx = Grid.gradX(m.height, n, c % n, c / n, cs), gz = Grid.gradZ(m.height, n, c % n, c / n, cs), slope = Math.hypot(gx, gz);
        if (slope < 0.08) return Slope.NOTHING;
        double hard = Site.hardness(m, c), rain = Grid.clamp(m.rain[c], 0, 1.2);
        double x = (m.globalI(c) + 0.5) * cs, z = (m.globalJ(c) + 0.5) * cs;
        BiomeId biome = BiomeId.byId(m.biome[c]);

        // Soft rock rots deeper, and more so where it is wet; ice has scraped cold heights bare.
        double soft = 1 - Grid.smoothstep(0.5, 1.45, hard);
        double thick = (2 + 5 * soft) * (0.5 + 0.7 * rain) * Grid.lerp(0.35, 1, Grid.smoothstep(0.1, 0.3, m.temp[c]));
        // Hollows collect what creeps down, ridges lose it.
        double around = (m.height[c - 1] + m.height[c + 1] + m.height[c - n] + m.height[c + n]) / 4 - m.height[c];
        thick += Grid.clamp(around * 0.35, -2.5, 5);
        // Rubble under a cliff: a much steeper cell uphill.
        int above = c - (int) Math.signum(Math.round(-gx / slope)) - n * (int) Math.signum(Math.round(-gz / slope));
        thick += 4 * Grid.smoothstep(1.1, 1.8, m.slope[above]) * (1 - Grid.smoothstep(0.6, 1.1, slope));

        double rub = Grid.lerp(0.72, 0.5, soft), root = forest(biome) ? 0.55 : biome == BiomeId.DESERT || biome == BiomeId.BADLANDS ? 0 : 0.2;
        double ash = 0;
        for (Volcanoes.Volcano v : volcanoes) {
            if (v.sea() || v.age() > 0.5) continue;
            double r = Math.hypot(x - v.x(), z - v.z()) / v.radius();
            ash = Math.max(ash, (v.shield() ? 0.35 : 1) * (1 - v.age() / 0.5) * (1 - Grid.smoothstep(0.35, 1.1, r)));
        }
        thick += 7 * ash;
        rub = Grid.lerp(rub, 0.6, ash);
        root *= 1 - ash;
        // Ground is never the same everywhere: some spots hold better than others.
        double spot = wn.surface.noise(x / 210 + 77, z / 210 - 31);
        double sticks = Math.max(0.1, (0.3 + 0.35 * soft + root) * (1 + 0.45 * spot));

        // Water: what falls, what gathers from uphill, and rivers beside the foot.
        double from = Math.log1p(m.flow[c] / Math.max(0.15, slope));
        double wet = Grid.clamp(0.05 + 0.3 * rain + 0.09 * from + 0.25 * (1 - Grid.smoothstep(2, 14, m.hand[c])), 0, 0.85) * (1 - 0.4 * ash);
        double gather = 1 + 0.5 * from;

        // What cannot stand has gone long ago.
        double c2 = 1 / (1 + slope * slope), sc = slope * c2, spare = STANDS * sc - c2 * (1 - Slope.WATER * wet) * rub;
        if (spare > 0) thick = Math.min(thick, sticks / spare);
        if (thick < THIN) return Slope.NOTHING;
        thick = Math.min(thick, 16);
        // Roots and old seams of clay hold most of what is left well; a few spots only just.
        double stands = STANDS + (SPARE + SPARE_HARD * (1 - soft) + SPARE_DRY * (1 - Math.min(1, rain))) * well(wn, x, z);
        sticks = Math.max(sticks, (stands * sc - c2 * (1 - Slope.WATER * wet) * rub) * thick);
        return new Slope(ash > 0.3 ? Slope.Kind.ASH : Slope.Kind.SOIL, thick, slope, rub, sticks, wet, gather, usual(rain), -gx / slope, -gz / slope);
    }

    /** 0 on the few weak spots, 1 on about half the land; patches of 100 to 200 blocks. */
    private static double well(WorldNoise wn, double x, double z) {
        return Grid.smoothstep(-0.85, 0.05, wn.surface.noise(x / 330 - 140, z / 330 + 55));
    }

    /** mm of rain the ground holds in the usual weather of a climate. */
    static double usual(double rain) {
        return 45 * Grid.clamp(rain, 0, 1.2);
    }

    /** Beds that dip the way the slope falls, less steeply than it, and end in the open: nothing holds them at their foot but friction. */
    private static Slope beds(RegionMaps m, WorldNoise wn, int c, Slope soil, double bx, double bz, int rock, int under) {
        int n = m.n;
        double gx = Grid.gradX(m.height, n, c % n, c / n, m.cellSize), gz = Grid.gradZ(m.height, n, c % n, c / n, m.cellSize), slope = Math.hypot(gx, gz);
        if (slope < 0.25 || rock == RockField.BASEMENT || rock == RockField.VOLCANIC) return Slope.NOTHING;
        double dip = (bx * gx + bz * gz) / slope;
        if (dip < 0.2 || dip > slope * 0.95) return Slope.NOTHING;
        // Shale in or under the pack is the grease; without it beds hold.
        if (rock != RockField.SHALE && under != RockField.SHALE) return Slope.NOTHING;
        double rain = Grid.clamp(m.rain[c], 0, 1.2), wet = soil.kind() == Slope.Kind.NONE ? 0.2 * rain : 0.6 * soil.wet();
        double c2 = 1 / (1 + dip * dip), sc = dip * c2, stands = STANDS + (SPARE + SPARE_HARD) * well(wn, (m.globalI(c) + 0.5) * m.cellSize, (m.globalJ(c) + 0.5) * m.cellSize),
                need = (stands * sc - c2 * (1 - Slope.WATER * wet) * BED_RUB) * PACK;
        // Cemented as well as it must be to have stood so far.
        return new Slope(Slope.Kind.BEDS, PACK, dip, BED_RUB, Math.max(BED_STICKS, need), wet, 1.5, usual(rain), -gx / slope, -gz / slope);
    }

    static boolean forest(BiomeId b) {
        return switch (b) {
            case WINDSWEPT_FOREST, SNOWY_TAIGA, TAIGA, FOREST, BIRCH_FOREST, DARK_FOREST, SPARSE_JUNGLE, JUNGLE, TEMPERATE_RAINFOREST, FLOODPLAIN_FOREST,
                 CLOUD_FOREST, GROVE, MANGROVE_SWAMP -> true;
            default -> false;
        };
    }
}
