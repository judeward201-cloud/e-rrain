package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Where boulders and rock outcrops stand, what shape they have and what they are made of (G1.9.7.2, G1.9.33). Plain
 * Java, so maps and tests can draw them; {@link com.earthterrain.gen.feature.RocksFeature} places the blocks.
 * Boulders lie in groups on a jittered world grid: one or two big ones and several small ones around them. On a wider grid stand crags: jagged rocks of
 * several peaks with ledges, rubble around them (the user's pictures, 2026-12-19). Each rock of
 * a group decides by the ground at its own place whether it is there, so it doesn't matter which chunk asks.
 */
public final class Rocks {
    private Rocks() {}

    /** Farthest a rock reaches from its centre, in blocks (a feature may write one chunk beyond its own). */
    public static final int MAX_REACH = 14;
    /** Farthest from a rock's centre the ground is looked at. */
    public static final int MAX_LOOK = 32;
    /** Blocks a rock reaches into the ground. */
    public static final int ROOT = 2;
    /** Grid of boulder groups, in blocks. */
    static final int GROUP = 24;
    /** Grid of crags, in blocks. */
    static final int CRAG = 72;
    /** Share of the groups that ice carried in from elsewhere; they lie only where ice was. */
    static final double ERRATIC = 0.2;
    /** Ice lay where the map temperature is below this (as {@link Erosion#glacial} gathers it). */
    static final double ICE_TEMP = 0.32;
    /** A boulder stays off ground that falls away steeper than this (blocks per block): it would have rolled on. */
    static final double MAX_FALL = 0.95;

    /** The ground a rock would stand on. */
    public interface Ground {
        /** Biome at a column, or null where water stands. */
        BiomeId biome(int x, int z);

        /** Map slope at the column last asked for with {@link #biome}. */
        double slope();

        /** Map temperature at the column last asked for with {@link #biome}. */
        double temp();

        /** Top of the ground or the water at a column. */
        int height(int x, int z);
    }

    /** What rocks and the ground around them are made of. */
    public enum Stone { STONE, GRANITE, DIORITE, ANDESITE, CALCITE, SANDSTONE, RED_SANDSTONE, COBBLESTONE, MOSSY_COBBLESTONE, TUFF, GRAVEL, COARSE_DIRT, MOSS, GRASS }

    /**
     * One rock.
     *
     * @param boulder a loose boulder, otherwise a crag of the rock below
     * @param a       half-length along {@code angle}
     * @param b       half-width across it
     * @param height  top above the ground at the centre
     * @param foreign what ice brought it from elsewhere as, or null for the local rock
     */
    public record Rock(int x, int z, boolean boulder, double a, double b, double height, double angle, long seed, Stone foreign) {
        /** Half the side of the square that holds the rock. */
        public int reach() {
            return Math.min(MAX_REACH, (int) Math.ceil(Math.max(a, b) * (boulder ? 1.27 : 1.05)));
        }

        /** Half the side of the square that holds the rock and the rubble around its foot. */
        public int skirtReach() {
            return Math.min(MAX_REACH, reach() + 3);
        }

        private double p1() { return (seed & 1023) / 163.0; }
        private double p2() { return (seed >>> 10 & 1023) / 163.0; }
        private double u(int px, int pz) { return ((px - x) * Math.cos(angle) + (pz - z) * Math.sin(angle)) / a; }
        private double v(int px, int pz) { return (-(px - x) * Math.sin(angle) + (pz - z) * Math.cos(angle)) / b; }

        /** Distance from the centre, 1 at the rock's outline, which has a lump or two so rocks aren't ovals. */
        private double out(int px, int pz) {
            double u = u(px, pz), v = v(px, pz), phi = Math.atan2(v, u);
            return Math.hypot(u, v) * (1 + 0.13 * Math.sin(2 * phi + p1()) + 0.08 * Math.sin(3 * phi + p2()));
        }

        /** Top of the rock at a column, in blocks above the ground; 0 or less: no rock. */
        public double top(int px, int pz) {
            if (!craggy()) {
                double r = out(px, pz);
                return r >= 1 ? 0 : Math.max(0.5, height * Math.pow(1 - Math.pow(r, 2.2), 0.6));
            }
            double dx = px - x, dz = pz - z;
            if (Math.hypot(dx, dz) > 1.05 * a) return 0;
            // Broken edges: the ground plan is pushed about a little, blocks a few wide stand higher or lower.
            double wx = dx + 0.6 * Math.sin(0.8 * dz + p1()), wz = dz + 0.6 * Math.sin(0.9 * dx + p2());
            double most = 0;
            int peaks = a < 3 ? 2 : 3 + (int) ((seed >>> 20 & 3) + 1) / 2;
            for (int k = 0; k < peaks; k++) most = Math.max(most, peak(k, wx, wz));
            if (most < 0.6) return px == x && pz == z ? 1 : 0;
            double broken = Simplex.hash01(seed + 5, Math.floorDiv(px + (pz >> 2), 2), Math.floorDiv(pz + (px >> 2), 2)) - 0.5;
            most += Math.min(1, most / 5) * 1.3 * broken;
            // Beds: parts of the rock step in ledges.
            double bed = 2 + (seed >>> 24 & 1), n = Math.sin(0.5 * dx + p2()) + Math.sin(0.45 * dz + p1());
            if (n > 0 && most > 2) most = Math.floor(most / bed) * bed + 0.3 * (most % bed);
            return Math.max(0.5, Math.min(most, 1.15 * height));
        }

        /** Big enough to have peaks and flat faces; smaller ones are worn round. */
        private boolean craggy() { return !boulder || a >= 2.3; }

        /** One peak: a block cut by six flat faces, steep on most sides, with one long back. The first is the highest. */
        private double peak(int k, double dx, double dz) {
            double at = angle + (k & 1) * Math.PI + 1.3 * (Simplex.hash01(seed, k, 1) - 0.5);
            double off = k == 0 ? 0.2 * a * Simplex.hash01(seed, k, 2) : a * (0.4 + 0.2 * Simplex.hash01(seed, k, 2));
            double size = k == 0 ? Math.min(0.9 * a, 1.1 * b) : (a - off) * (0.95 + 0.25 * Simplex.hash01(seed, k, 3));
            double top = height * (k == 0 ? 1 : 0.3 + 0.5 * Simplex.hash01(seed, k, 4));
            double u = dx - off * Math.cos(at), v = dz - off * Math.sin(at), turn = 2 * Math.PI * Simplex.hash01(seed, k, 5);
            // The flat top leans, so it ends in an edge rather than a table.
            double lean = 0.3 + 0.6 * Simplex.hash01(seed, k, 6), h = top + lean * (u * Math.cos(turn) + v * Math.sin(turn)) - 0.3 * lean * size;
            for (int f = 0; f < 6; f++) {
                double phi = turn + (f + 0.6 * (Simplex.hash01(seed, k, 10 + f) - 0.5)) * Math.PI / 3;
                double steep = f == 3 ? 0.8 + 0.7 * Simplex.hash01(seed, k, 20) : 2 + 4 * Simplex.hash01(seed, k, 20 + f);
                double far = size * (0.8 + 0.2 * Simplex.hash01(seed, k, 30 + f)) - u * Math.cos(phi) - v * Math.sin(phi);
                h = Math.min(h, steep * far);
            }
            return h;
        }

        /**
         * Highest block of the rock at a column, or MIN_VALUE for none. It leans with the ground it lies on, small ones wholly, so they don't stand up like posts.
         *
         * @param gy ground block at the rock's centre
         * @param g  ground block at the column
         */
        public int topY(int px, int pz, int gy, int g) {
            double t = top(px, pz);
            if (t <= 0 || Math.abs(g - gy) > (boulder ? Math.max(2, Math.min(6, Math.ceil(1.2 * a))) : 6)) return Integer.MIN_VALUE;
            int y = (int) Math.round(gy + (craggy() ? 0.65 : 1) * (g - gy) + t);
            if (px == x && pz == z) y = Math.max(y, g + 1);
            return y > g ? y : Integer.MIN_VALUE;
        }

        /** The rock's material at a block: its main stone mixed with its worn forms in patches with ragged edges. */
        public Stone at(Stone main, boolean damp, int px, int y, int pz) {
            if (main == Stone.SANDSTONE || main == Stone.RED_SANDSTONE) return main;
            double speck = Simplex.hash01(seed + 31 * y, px, pz) - 0.5;
            double n = Math.sin(0.8 * px + p1()) + Math.sin(0.9 * pz + p2()) + Math.sin(1.1 * y + p1() + p2()) + 1.2 * speck;
            if (damp && n > 0.7) return Stone.MOSSY_COBBLESTONE;
            if (foreign != null) return main;
            double m = Math.sin(0.55 * px + 0.7 * y + p2()) + Math.sin(0.6 * pz - 0.5 * y + p1()) + speck;
            return switch (main) {
                case STONE -> n < -1.1 ? Stone.COBBLESTONE : m > 0.8 ? Stone.ANDESITE : m < -1.2 ? Stone.TUFF : main;
                case ANDESITE -> n < -1.1 ? Stone.COBBLESTONE : m > 0.8 ? Stone.TUFF : m < -1.1 ? Stone.STONE : main;
                case CALCITE -> m > 1 ? Stone.DIORITE : main;
                default -> main;
            };
        }

        /**
         * What grows on a ledge or top of the rock, or null for bare rock.
         *
         * @param level how many of the four columns around are within a block of this one
         */
        public Stone cover(Stone main, boolean damp, int px, int pz, int level) {
            if (!craggy() || level < 2 || main == Stone.SANDSTONE || main == Stone.RED_SANDSTONE) return null;
            double n = Math.sin(0.7 * px + p2()) + Math.sin(0.8 * pz + p1()) + 1.5 * Simplex.hash01(seed + 2, px, pz);
            return n < 1.5 - 0.35 * level ? null : damp && n > 1.4 ? Stone.MOSS : Stone.GRASS;
        }

        /** What takes the place of the soil beside the rock's foot, or null. */
        public Stone skirt(Stone main, boolean damp, int px, int pz) {
            if (main == Stone.SANDSTONE || main == Stone.RED_SANDSTONE) return null;
            double far = (out(px, pz) - (boulder ? 1 : 0.8)) * Math.min(a, b) / (0.8 + 0.45 * Math.min(a, 5));
            if (far < 0 || Simplex.hash01(seed, px, pz) > 0.75 * (1 - far)) return null;
            double kind = Simplex.hash01(seed + 1, px, pz);
            if (damp) return kind < 0.6 ? Stone.MOSS : kind < 0.8 ? Stone.COARSE_DIRT : Stone.GRAVEL;
            return kind < 0.5 ? Stone.COARSE_DIRT : kind < 0.85 || main != Stone.STONE ? Stone.GRAVEL : Stone.COBBLESTONE;
        }
    }

    /** Material of a rock: sandstone in deserts and badlands, what ice brought it as, else the main stone of the rock below. */
    public static Stone material(Rock r, BiomeId biome, int rock) {
        if (biome == BiomeId.DESERT) return Stone.SANDSTONE;
        if (biome == BiomeId.BADLANDS) return Stone.RED_SANDSTONE;
        if (r.foreign != null) return r.foreign;
        return rock == RockField.CHALK ? Stone.CALCITE : rock == RockField.VOLCANIC ? Stone.ANDESITE : Stone.STONE;
    }

    /** Forests where rocks gather moss. */
    public static boolean damp(BiomeId b) {
        return switch (b) {
            case TAIGA, FOREST, DARK_FOREST, BIRCH_FOREST, TEMPERATE_RAINFOREST, CLOUD_FOREST, JUNGLE, SPARSE_JUNGLE -> true;
            default -> false;
        };
    }

    /** How common boulders are in a biome, 0 to 1. */
    static double boulders(BiomeId b) {
        return switch (b) {
            case ALPINE_TUNDRA, WINDSWEPT_HILLS, STONY_PEAKS -> 1;
            case MEADOW, WINDSWEPT_FOREST, GROVE, STONY_SHORE, COLD_STEPPE -> 0.7;
            case SNOWY_PLAINS, SNOWY_TAIGA, TAIGA, SNOWY_SLOPES, MEDITERRANEAN_SCRUB -> 0.5;
            case FOREST, BIRCH_FOREST, DARK_FOREST, TEMPERATE_RAINFOREST, CLOUD_FOREST, SAVANNA -> 0.3;
            case PLAINS, DESERT, BADLANDS, JUNGLE, SPARSE_JUNGLE -> 0.2;
            default -> 0; // seas, rivers, beaches, swamps, bogs, marshes, floodplains, ice peaks
        };
    }

    /** How common crags are in a biome, 0 to 1: landmarks on open land, more in hills and mountains. */
    static double crags(BiomeId b) {
        return switch (b) {
            case ALPINE_TUNDRA, WINDSWEPT_HILLS, STONY_PEAKS, WINDSWEPT_FOREST, MEDITERRANEAN_SCRUB -> 0.6;
            case MEADOW, COLD_STEPPE, GROVE, STONY_SHORE, SNOWY_SLOPES, SNOWY_PLAINS, SAVANNA, DESERT, BADLANDS -> 0.35;
            default -> boulders(b) == 0 ? 0 : 0.22;
        };
    }

    /** Ground around a place: the steepest way up and down from it, and the steepest way up close by (blocks per block). */
    record Lie(double up, double down, double near) {
        static Lie of(Ground g, int x, int z) {
            int h0 = g.height(x, z), gx = Math.floorDiv(x, 8) * 8, gz = Math.floorDiv(z, 8) * 8;
            double up = 0, down = 0, near = 0;
            for (int j = -2; j <= 3; j++) for (int i = -2; i <= 3; i++) {
                int px = gx + 8 * i, pz = gz + 8 * j;
                double d = Math.hypot(px - x, pz - z);
                if (d < 5 || d > 24) continue;
                double rise = g.height(px, pz) - h0;
                if (rise >= 5) up = Math.max(up, rise / d);
                down = Math.max(down, -rise / d);
                if (d < 13) near = Math.max(near, rise / d);
            }
            return new Lie(up, down, near);
        }

        /** 1 at the foot of a cliff or steep face: steep above, much gentler below. */
        double foot() {
            return Grid.smoothstep(0.55, 1.0, up) * Grid.smoothstep(0.1, 0.35, up - down);
        }
    }

    /** Water lies about 8 blocks away. */
    private static boolean nearWater(Ground g, int x, int z) {
        for (int k = 0; k < 8; k++) {
            double phi = k * Math.PI / 4;
            if (g.biome(x + (int) Math.round(8 * Math.cos(phi)), z + (int) Math.round(8 * Math.sin(phi))) == null) return true;
        }
        return false;
    }

    /** The rocks whose centre lies in a chunk. No water lies under or within a block of any of them. */
    public static List<Rock> inChunk(WorldNoise wn, int cx, int cz, Ground ground) {
        List<Rock> out = new ArrayList<>(4);
        int x0 = cx * 16, z0 = cz * 16;
        for (int gz = Math.floorDiv(z0, GROUP) - 1; gz <= Math.floorDiv(z0 + 15, GROUP) + 1; gz++) {
            for (int gx = Math.floorDiv(x0, GROUP) - 1; gx <= Math.floorDiv(x0 + 15, GROUP) + 1; gx++) group(wn, gx, gz, x0, z0, ground, out);
        }
        for (int gz = Math.floorDiv(z0 - 32, CRAG) - 1; gz <= Math.floorDiv(z0 + 48, CRAG); gz++) {
            for (int gx = Math.floorDiv(x0 - 32, CRAG) - 1; gx <= Math.floorDiv(x0 + 48, CRAG); gx++) crag(wn, gx, gz, x0, z0, ground, out);
        }
        return out;
    }

    /** Adds the parts of a crag whose centre lies in the chunk: the crag, often a lower one beside it, and rubble. */
    private static void crag(WorldNoise wn, int gx, int gz, int x0, int z0, Ground ground, List<Rock> out) {
        long s = Simplex.mix(wn.seed ^ 0xC4A6L);
        double rank = Simplex.hash01(s, gx, gz);
        if (rank > 0.6) return;
        double mx = CRAG * (gx + Simplex.hash01(s + 1, gx, gz)), mz = CRAG * (gz + Simplex.hash01(s + 2, gx, gz));
        if (mx < x0 - 32 || mz < z0 - 32 || mx > x0 + 48 || mz > z0 + 48) return;
        // Most are small; now and then a big one.
        double u = Simplex.hash01(s + 3, gx, gz), main = 3.6 + 3 * u + 5 * u * u * u * u * u, turn = 2 * Math.PI * Simplex.hash01(s + 4, gx, gz);
        int n = 5 + (int) (6 * Simplex.hash01(s + 5, gx, gz));
        boolean beside = Simplex.hash01(s + 6, gx, gz) < 0.55;
        for (int k = 0; k < n; k++) {
            long t = s + 16 * (k + 1);
            double size = Simplex.hash01(t, gx, gz), far = Simplex.hash01(t + 2, gx, gz), flat = Simplex.hash01(t + 3, gx, gz);
            boolean crag = k == 0 || k == 1 && beside;
            double a = k == 0 ? main : crag ? Math.max(2.6, main * (0.4 + 0.25 * size)) : 1.1 + 1.2 * size * size;
            double phi = crag ? turn : 2 * Math.PI * Simplex.hash01(t + 1, gx, gz), d = k == 0 ? 0 : crag ? main + 0.6 * a : main + a + 5 * far * far;
            int x = (int) Math.floor(mx + d * Math.cos(phi)), z = (int) Math.floor(mz + d * Math.sin(phi));
            if (x < x0 || z < z0 || x > x0 + 15 || z > z0 + 15) continue;
            BiomeId biome = ground.biome(x, z);
            if (biome == null || rank >= crags(biome) * (0.4 + 0.6 * Grid.smoothstep(0.05, 0.4, ground.slope()))) continue;
            if (Lie.of(ground, x, z).down > MAX_FALL) continue;
            double b = Math.max(1.05, a * (0.65 + 0.3 * flat)), high = crag ? a * (0.8 + 0.5 * Simplex.hash01(t + 4, gx, gz)) : Math.max(0.8, 0.65 * a);
            Rock r = new Rock(x, z, !crag, a, b, high, Math.PI * Simplex.hash01(t + 5, gx, gz), Simplex.mix(t ^ ((long) gx << 32 ^ gz & 0xFFFFFFFFL)) >>> 1, null);
            if (dry(r, ground)) out.add(r);
        }
    }

    /** Adds the boulders of a group whose centre lies in the chunk. */
    private static void group(WorldNoise wn, int gx, int gz, int x0, int z0, Ground ground, List<Rock> out) {
        long s = Simplex.mix(wn.seed ^ 0xB0D1DE5L);
        double rank = Simplex.hash01(s, gx, gz);
        if (rank > 0.95) return;
        double mx = GROUP * (gx + Simplex.hash01(s + 1, gx, gz)), mz = GROUP * (gz + Simplex.hash01(s + 2, gx, gz));
        if (mx < x0 - GROUP || mz < z0 - GROUP || mx > x0 + 16 + GROUP || mz > z0 + 16 + GROUP) return;
        Stone foreign = null;
        if (Simplex.hash01(s + 3, gx, gz) < ERRATIC) {
            double kind = Simplex.hash01(s + 4, gx, gz);
            foreign = kind < 0.5 ? Stone.ANDESITE : kind < 0.85 ? Stone.GRANITE : Stone.DIORITE;
        }
        double u = Simplex.hash01(s + 5, gx, gz), big = u < 0.25 ? 1.5 : 1.9 + 2.7 * Math.pow((u - 0.25) / 0.75, 1.7);
        int n = 5 + (int) (6 * Simplex.hash01(s + 6, gx, gz));
        double[] px = new double[n], pz = new double[n], pa = new double[n];
        members:
        for (int k = 0; k < n; k++) {
            long t = s + 16 * (k + 1);
            double size = Simplex.hash01(t, gx, gz), a = k == 0 ? big : k < 3 ? Math.max(0.8, big * (0.35 + 0.3 * size)) : 0.75 + 0.65 * size;
            double phi = 2 * Math.PI * Simplex.hash01(t + 1, gx, gz), far = Simplex.hash01(t + 2, gx, gz), d = k == 0 ? 0 : big + a + 0.3 + 9 * far * far;
            double rx = mx + d * Math.cos(phi), rz = mz + d * Math.sin(phi);
            // Overlaps are settled before the ground is asked, so every chunk sees the same group.
            for (int o = 0; o < k; o++) if (pa[o] > 0 && Math.hypot(px[o] - rx, pz[o] - rz) < 0.85 * (pa[o] + a)) continue members;
            px[k] = rx; pz[k] = rz; pa[k] = a;
            int x = (int) Math.floor(rx), z = (int) Math.floor(rz);
            if (x < x0 || z < z0 || x > x0 + 15 || z > z0 + 15) continue;
            double scale = scale(wn, ground, x, z, rank, foreign != null);
            if (scale <= 0) continue;
            double flat = Simplex.hash01(t + 3, gx, gz);
            a = Math.max(1.1, a * scale);
            Rock r = new Rock(x, z, true, a, Math.max(1.05, a * (0.65 + 0.3 * flat)), Math.max(0.8, a * (0.55 + 0.35 * Simplex.hash01(t + 4, gx, gz))),
                    Math.PI * Simplex.hash01(t + 5, gx, gz), Simplex.mix(t ^ ((long) gx << 32 ^ gz & 0xFFFFFFFFL)) >>> 1, foreign);
            if (dry(r, ground)) out.add(r);
        }
    }

    /** Size factor of a boulder at a place, 0 where the place has too few boulders for a group of this rank (0 common, 1 rare). */
    private static double scale(WorldNoise wn, Ground ground, int x, int z, double rank, boolean erratic) {
        BiomeId biome = ground.biome(x, z);
        if (biome == null) return 0;
        double some = boulders(biome), slope = ground.slope(), temp = ground.temp();
        if (some == 0) return 0;
        double patch = SmallRelief.roughness(wn, x, z);
        if (erratic) {
            if (temp >= ICE_TEMP || rank >= Math.min(1, 1.5 * some) * patch * (0.06 + 0.2 * Grid.smoothstep(0.1, 0.4, slope))) return 0;
            return Lie.of(ground, x, z).down > MAX_FALL ? 0 : 0.9;
        }
        Lie lie = Lie.of(ground, x, z);
        if (lie.down > MAX_FALL) return 0;
        // Scree: small pieces against the face, the big blocks rolled farthest out.
        if (rank < Math.min(1, 3 * some) * lie.foot() * (0.65 + 0.3 * patch)) return 1.05 - 0.45 * Grid.smoothstep(0.4, 1.1, lie.near);
        if (rank < some * (0.004 + 0.3 * patch * Grid.smoothstep(0.15, 0.55, slope))) return 0.6 + 0.3 * Grid.smoothstep(0.1, 0.5, slope);
        return slope > 0.2 && rank < 0.3 * Math.min(1, 2 * some) && nearWater(ground, x, z) ? 0.7 : 0;
    }

    /** No water under the rock or within a block or two of it. */
    private static boolean dry(Rock r, Ground g) {
        int m = r.reach() + 2;
        for (int dz = -m; dz <= m; dz += m) for (int dx = -m; dx <= m; dx += m) if (g.biome(r.x + dx, r.z + dz) == null) return false;
        if (m > 4) for (int dz = -m / 2; dz <= m / 2; dz += m / 2) for (int dx = -m / 2; dx <= m / 2; dx += m / 2) {
            if (g.biome(r.x + dx, r.z + dz) == null) return false;
        }
        return true;
    }
}
