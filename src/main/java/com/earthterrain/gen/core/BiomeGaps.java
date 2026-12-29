package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;

import java.util.function.Predicate;

/**
 * Keeps far-apart biomes far apart (G1.4.8.3, "min_separation_blocks" in biome-rules.json). Where one lies too close to
 * the other, the side named here gives way to the biome that belongs between them:
 * taiga near desert, badlands or savanna becomes forest (windswept forest beside snow, which must keep its spruce,
 * and bare windswept hills on ground too cold for other trees);
 * jungle near snow or desert becomes sparse jungle; desert near snow becomes scrub.
 *
 * <p>Neighbours that need a belt between them get one (G1.4.8.4, "transition_width_blocks"), again from what is near:
 * plains toward birch and dark forest become open forest; forest gives way to steppe (plains, scrub or savanna by
 * temperature) before desert and badlands; savanna to sparse jungle before jungle; and snowfields start above a treeless
 * belt of meadow, or alpine tundra where dry, over the last spruce (white open ground where that spruce stands in snow too). The common side gives way, so the rare one keeps its size.
 *
 * <p>Each region has its own climate, so a region doesn't know what its neighbour really has: this works on the drawn
 * biome, block by block, with the distances of every region in reach. A region only counts where it can be drawn (its
 * own cells plus the blend band), never the rest of its margin.
 */
public final class BiomeGaps {
    private BiomeGaps() {}

    /** Off only to draw before/after maps: everything, or only the belts of G1.4.8.4. */
    public static volatile boolean ENABLED = true, BELTS = true;

    /** Reach in cells for a gap the audit wants to be at least {@code blocks}: one sample step, the cell warp on both sides, and the chamfer distance's error. */
    private static double reach(int blocks) {
        return (blocks / 32.0 + 5) * 1.05;
    }

    /** Reach in cells for a belt: less room for the warp than a gap, as a belt a little narrower here and there does no harm. */
    private static double beltReach(int blocks) {
        return (blocks / 32.0 + 3) * 1.05;
    }

    static final double TAIGA_DESERT = reach(512), TAIGA_DRY = reach(384), DESERT_SNOW = reach(768),
            JUNGLE_SNOW = reach(1024), JUNGLE_DESERT = reach(512);
    /** Cells beside snow or alpine tundra that keep spruce (the treeline belt is 2, plus the cell warp). */
    static final double SPRUCE = 3.5;
    /** Belts: steppe between forest and dry land, open forest between dense forest and plains, sparse jungle before savanna. */
    static final double STEPPE = beltReach(256), OPEN_FOREST = beltReach(256), JUNGLE_DRY = beltReach(128);
    /** Treeless cells between spruce and the snowfields. */
    static final double TREELINE = 2.7;
    /** The reach wanders by up to this share, outward only, so its edge is no smooth line. */
    static final double WOBBLE = 0.15;

    /** Cells a region can be drawn outside its own square: border warp 160 + blend 320 blocks. */
    static final int DRAWN = 16;
    /** Cells the distance maps go past the region's square. */
    static final int PAD = 64;
    /** A neighbour region is asked only this close (cells), enough for taiga; the longer gaps don't generate regions farther off. */
    public static final int ASK = 42;

    private static final int DESERTS = 0, BAD = 1, SAVANNAS = 2, SNOW = 3, TREELESS = 4, DENSE = 5, SPRUCES = 6, JUNGLES = 7, GREEN_SPRUCES = 8;

    /** Where to get a region that may not exist yet. */
    public interface Regions { RegionMaps region(int rx, int rz); }

    private static boolean dense(BiomeId b) {
        return b == BIRCH_FOREST || b == DARK_FOREST;
    }

    public static boolean applies(BiomeId b) {
        return ENABLED && (b == TAIGA || b == JUNGLE || b == DESERT
                || BELTS && (b == FOREST || dense(b) || b == PLAINS || b == SAVANNA || b == SNOWY_SLOPES));
    }

    /** How far off (cells) a neighbour region's drawn ground matters for {@code b}. */
    private static double ask(BiomeId b) {
        return switch (b) {
            case SNOWY_SLOPES -> TREELINE * (1 + WOBBLE) + DRAWN;
            case SAVANNA -> JUNGLE_DRY * (1 + WOBBLE) + DRAWN;
            case FOREST, PLAINS -> STEPPE * (1 + WOBBLE) + DRAWN;
            default -> ASK;
        };
    }

    /** Below this temperature (about 0 C) no forest stands in for taiga. */
    static final double FOREST_MIN = 0.3;

    /** Lowland belts narrow uphill, where the climate changes over a shorter way: 1 up to h 120, 0.4 from h 420. */
    static double uphill(double h) {
        return 1 - 0.6 * Grid.smoothstep(120, 420, h);
    }

    /**
     * The biome to draw instead of {@code b} at a map cell of temperature {@code t}, rain {@code r} and height {@code h};
     * {@code noise} in -1..1 lets the edge wander.
     */
    public static BiomeId apply(BiomeId b, int gi, int gj, int inner, Regions regions, double t, double r, double h, double noise) {
        if (!applies(b)) return b;
        double k = 1 + WOBBLE * Grid.clamp(0.5 + 0.5 * noise, 0, 1), ask = ask(b);
        double[] d = new double[9];
        java.util.Arrays.fill(d, Double.MAX_VALUE);
        int rx = Math.floorDiv(gi, inner), rz = Math.floorDiv(gj, inner);
        for (int z = rz - 1; z <= rz + 1; z++) for (int x = rx - 1; x <= rx + 1; x++) {
            int ox = Math.max(0, Math.max(x * inner - gi, gi - (x + 1) * inner + 1));
            int oz = Math.max(0, Math.max(z * inner - gj, gj - (z + 1) * inner + 1));
            if (Math.max(ox, oz) > ask) continue;
            byte[][] near = distances(regions.region(x, z));
            int c = (gj - z * inner + PAD) * (inner + 2 * PAD) + gi - x * inner + PAD;
            for (int s = 0; s < d.length; s++) d[s] = Math.min(d[s], near[s][c] / 2.0);
        }
        BiomeId far = switch (b) {
            case TAIGA -> d[DESERTS] < TAIGA_DESERT * k || Math.min(d[BAD], d[SAVANNAS]) < TAIGA_DRY * k
                    ? (d[TREELESS] <= SPRUCE ? WINDSWEPT_FOREST : t + 0.03 * noise < FOREST_MIN ? WINDSWEPT_HILLS : FOREST) : b;
            case JUNGLE -> d[SNOW] < JUNGLE_SNOW * k || d[DESERTS] < JUNGLE_DESERT * k ? SPARSE_JUNGLE : b;
            case DESERT -> d[SNOW] < DESERT_SNOW * k ? MEDITERRANEAN_SCRUB : b;
            default -> b;
        };
        return BELTS ? belt(far, d, k, t + 0.02 * noise, r + 0.03 * noise, uphill(h)) : far;
    }

    private static BiomeId belt(BiomeId b, double[] d, double k, double t, double r, double up) {
        double hot = Math.min(d[DESERTS], d[BAD]);
        return switch (b) {
            // Snow lies under snowy taiga and groves too: a green belt between them and the snowfield broke it into scraps (G1.4.8.6).
            case SNOWY_SLOPES -> d[SPRUCES] > TREELINE * k ? b : d[GREEN_SPRUCES] > TREELINE * k ? SNOWY_PLAINS : r > 0.28 ? MEADOW : ALPINE_TUNDRA;
            case SAVANNA -> d[JUNGLES] < JUNGLE_DRY * k ? SPARSE_JUNGLE : b;
            // Not beside desert: that forest would need its own steppe.
            case PLAINS -> d[DENSE] < OPEN_FOREST * k * up && hot >= STEPPE * k * up ? FOREST : b;
            case FOREST, BIRCH_FOREST, DARK_FOREST -> {
                if (hot < STEPPE * k * up && d[TREELESS] > SPRUCE + 2) yield t < Biomes.HOT ? PLAINS : t < 0.72 ? MEDITERRANEAN_SCRUB : SAVANNA;
                yield b != FOREST && hot < (STEPPE + OPEN_FOREST) * k * up ? FOREST : b;
            }
            default -> b;
        };
    }

    /** Half cells to the nearest of each kind of ground (DESERTS...) the region can draw, capped at 127. */
    private static byte[][] distances(RegionMaps m) {
        byte[][] d = m.biomeGaps;
        if (d == null) {
            m.biomeGaps = d = new byte[][]{
                    distance(m, b -> b == DESERT), distance(m, b -> b == BADLANDS), distance(m, b -> b == SAVANNA),
                    distance(m, b -> b == SNOWY_PLAINS || b == SNOWY_TAIGA || b == SNOWY_SLOPES), distance(m, Biomes::aboveTreeline),
                    distance(m, BiomeGaps::dense),
                    distance(m, b -> b == TAIGA || b == SNOWY_TAIGA || b == GROVE), distance(m, b -> b == JUNGLE),
                    distance(m, b -> b == TAIGA)};
        }
        return d;
    }

    private static byte[] distance(RegionMaps m, Predicate<BiomeId> is) {
        int n = m.inner + 2 * PAD, drawn = Math.min(DRAWN, m.margin);
        boolean[] src = new boolean[n * n];
        for (int j = -drawn; j < m.inner + drawn; j++) for (int i = -drawn; i < m.inner + drawn; i++) {
            src[(j + PAD) * n + i + PAD] = is.test(BiomeId.byId(m.biome[(j + m.margin) * m.n + i + m.margin]));
        }
        float[] f = Grid.chamfer(src, n);
        byte[] out = new byte[n * n];
        for (int c = 0; c < out.length; c++) out[c] = (byte) Math.min(127, Math.floor(f[c] * 2));
        return out;
    }
}
