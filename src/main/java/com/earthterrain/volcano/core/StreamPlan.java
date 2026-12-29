package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;

/**
 * The waters of one chunk as the land was made, and what hot rock may do to them (G4.1.1.16, .18): how wide each is, which columns a flow or lava fills, and
 * in which order they open again. Follows from the land alone, so neighbouring chunks agree. Plain Java.
 */
public final class StreamPlan {
    /** Blocks round the chunk that have to be known, and the side of that square. */
    public static final int MARGIN = 32, SIDE = 16 + 2 * MARGIN;
    /** Half the width of streams lava and small flows close (6 wide), and large flows (14 wide). */
    public static final int SMALL = 3, MIDDLE = 7;
    /** Half widths are not told apart above this. */
    static final int WIDEST = 16;
    /** Water deeper than this gets no new land at its shore. */
    private static final int DEEP = 12;
    /** Rounds of thinning: enough for {@link #MIDDLE}, and what they reach stays within {@link #MARGIN}. */
    private static final int THINS = 8;
    /** Blocks to each side of the middle line of wide water that no new land comes into. */
    private static final double CLEAR = 2.5;
    /** Blocks between two steam pits. */
    private static final int APART = 10;
    /** Parcels of a pyroclastic flow under which it fills no water. */
    public static final int LEAST = 20;
    static final int DRY = Integer.MIN_VALUE;

    /** The land round the chunk, by column (z * SIDE + x), from {@link #MARGIN} blocks before its corner. */
    public static final class Land {
        /** Y of the bed; of the highest standing water, or {@link StreamPlan#DRY}; of the water falling in front of a waterfall, or lower. */
        public final int[] bed = new int[SIDE * SIDE], top = new int[SIDE * SIDE], fall = new int[SIDE * SIDE];
        /** Water of a river, not of a lake, a pond or the sea. */
        public final boolean[] river = new boolean[SIDE * SIDE];

        boolean wet(int k) {
            return top[k] > bed[k];
        }
    }

    /** By column (z * 16 + x): heights as in {@link Land}. */
    public final int[] bed = new int[256], top = new int[256], fall = new int[256];
    /** Half the width of the water a column belongs to, 0 for dry land; blocks to the shore. */
    private final byte[] half = new byte[256], shore = new byte[256];
    private final boolean[] river = new boolean[256];
    /** Blocks to the line along which the stream comes back first, 0 on it. */
    private final float[] brook = new float[256];
    /** Depth of the steam pit there. */
    private final byte[] pit = new byte[256];
    private final int x0, z0;
    /** How wet the climate is, 0 to 1. */
    private final double rain;
    private final boolean none;

    /** A chunk without water. */
    public static StreamPlan dry() {
        return new StreamPlan();
    }

    private StreamPlan() {
        x0 = z0 = 0;
        rain = 0;
        none = true;
    }

    public StreamPlan(int chunkX, int chunkZ, Land l, double rain) {
        x0 = chunkX << 4;
        z0 = chunkZ << 4;
        this.rain = rain;
        none = false;
        int[] shores = shores(l);
        byte[] wide = new byte[SIDE * SIDE];
        int near = MARGIN - APART - 5;
        for (int z = near; z < SIDE - near; z++) for (int x = near; x < SIDE - near; x++) wide[z * SIDE + x] = (byte) half(shores, x, z);
        boolean[] line = line(l);
        for (int c = 0; c < 256; c++) {
            int x = MARGIN + (c & 15), z = MARGIN + (c >> 4), k = z * SIDE + x;
            bed[c] = l.bed[k];
            top[c] = l.top[k];
            fall[c] = l.fall[k];
            if (!l.wet(k)) continue;
            river[c] = l.river[k];
            shore[c] = (byte) Math.min(WIDEST, Math.round(Math.sqrt(shores[k])));
            half[c] = wide[k];
            brook[c] = (float) toBrook(line, x, z);
        }
        pits(l, wide, line);
    }

    /** Squared distance to the nearest dry column, up to {@link #WIDEST} blocks. */
    private static int[] shores(Land l) {
        int[] out = new int[SIDE * SIDE];
        for (int z = 0; z < SIDE; z++) for (int x = 0; x < SIDE; x++) {
            if (!l.wet(z * SIDE + x)) continue;
            // Past the edge nothing is known: no wider than up to there.
            int edge = 1 + Math.min(Math.min(x, z), SIDE - 1 - Math.max(x, z)), best = Math.min(WIDEST * WIDEST, edge * edge);
            // Ring by ring; a ring is no nearer than its number.
            for (int r = 1; r * r < best; r++) for (int i = -r; i <= r; i++) {
                int d = r * r + i * i;
                if (d < best && (dry(l, x + i, z - r) || dry(l, x + i, z + r) || dry(l, x - r, z + i) || dry(l, x + r, z + i))) best = d;
            }
            out[z * SIDE + x] = best;
        }
        return out;
    }

    private static boolean dry(Land l, int x, int z) {
        return x >= 0 && z >= 0 && x < SIDE && z < SIDE && !l.wet(z * SIDE + x);
    }

    /** Radius of the largest circle of water a column lies in, 0 on dry land. */
    private static int half(int[] shores, int x, int z) {
        int best = shores[z * SIDE + x];
        if (best == 0) return 0;
        int reach = WIDEST - 1;
        for (int j = Math.max(0, z - reach); j <= Math.min(SIDE - 1, z + reach); j++) for (int i = Math.max(0, x - reach); i <= Math.min(SIDE - 1, x + reach); i++) {
            int s = shores[j * SIDE + i];
            if (s > best && (i - x) * (i - x) + (j - z) * (j - z) < s) best = s;
        }
        return (int) Math.round(Math.sqrt(best));
    }

    /** The middle line of all water, one column wide and never cut (thinning after Zhang and Suen), then one more to its side, so it joins at the sides and not only at corners. */
    private static boolean[] line(Land l) {
        boolean[] on = new boolean[SIDE * SIDE];
        for (int k = 0; k < on.length; k++) on[k] = l.wet(k);
        int[] dx = {0, 1, 1, 1, 0, -1, -1, -1}, dz = {-1, -1, 0, 1, 1, 1, 0, -1}, go = new int[SIDE * SIDE];
        boolean[] p = new boolean[8];
        for (int round = 0; round < 2 * THINS; round++) {
            int n = 0;
            for (int z = 1; z < SIDE - 1; z++) for (int x = 1; x < SIDE - 1; x++) {
                if (!on[z * SIDE + x]) continue;
                int count = 0, turns = 0;
                for (int d = 0; d < 8; d++) if (p[d] = on[(z + dz[d]) * SIDE + x + dx[d]]) count++;
                for (int d = 0; d < 8; d++) if (!p[d] && p[d + 1 & 7]) turns++;
                if (count < 2 || count > 6 || turns != 1) continue;
                boolean first = round % 2 == 0;
                if (first ? p[0] && p[2] && p[4] || p[2] && p[4] && p[6] : p[0] && p[2] && p[6] || p[0] && p[4] && p[6]) continue;
                go[n++] = z * SIDE + x;
            }
            for (int k = 0; k < n; k++) on[go[k]] = false;
        }
        boolean[] out = on.clone();
        for (int z = 1; z < SIDE; z++) for (int x = 1; x < SIDE; x++) {
            int k = z * SIDE + x;
            out[k] |= l.wet(k) && (on[k - 1] || on[k - SIDE]);
        }
        return out;
    }

    private static double toBrook(boolean[] line, int x, int z) {
        int best = (MIDDLE + 1) * (MIDDLE + 1);
        for (int j = -MIDDLE; j <= MIDDLE; j++) for (int i = -MIDDLE; i <= MIDDLE; i++) if (line[(z + j) * SIDE + x + i]) best = Math.min(best, i * i + j * j);
        return Math.sqrt(best);
    }

    /** Pits lie where the most water is buried: at the places along the line with more of it than any other within {@link #APART} blocks. */
    private void pits(Land l, byte[] wide, boolean[] line) {
        int reach = 5;
        for (int z = MARGIN - reach; z < MARGIN + 16 + reach; z++) for (int x = MARGIN - reach; x < MARGIN + 16 + reach; x++) {
            long much = water(l, wide, line, x, z);
            if (much <= 0) continue;
            boolean most = true;
            for (int j = -APART; j <= APART && most; j++) for (int i = -APART; i <= APART && most; i++) most = (i == 0 && j == 0) || water(l, wide, line, x + i, z + j) < much;
            if (!most) continue;
            int k = z * SIDE + x, deep = Math.min(4, l.top[k] - l.bed[k]);
            double r = Math.min(4.5, wide[k] - 0.5);
            // Not beside water that stays: it would run in.
            boolean beside = false;
            for (int j = -7; j <= 7; j++) for (int i = -7; i <= 7; i++) beside |= i * i + j * j < (r + 2) * (r + 2) && wide[(z + j) * SIDE + x + i] > MIDDLE;
            if (beside) continue;
            for (int c = 0; c < 256; c++) {
                double far = Math.hypot(MARGIN + (c & 15) - x, MARGIN + (c >> 4) - z);
                if (far < r) pit[c] = (byte) Math.max(pit[c], Math.round(deep * (1 - far * far / (r * r))));
            }
        }
        // Only in what is filled, and never next to water that stays.
        for (int c = 0; c < 256; c++) pit[c] = river[c] && half[c] <= MIDDLE ? (byte) Math.min(pit[c], top[c] - bed[c]) : 0;
    }

    /** How much water a place on the line stands for; no two the same. */
    private long water(Land l, byte[] wide, boolean[] line, int x, int z) {
        int k = z * SIDE + x;
        if (!line[k] || !l.river[k] || wide[k] < 2 || wide[k] > MIDDLE || l.top[k] - l.bed[k] < 2) return 0;
        int bx = x0 + x - MARGIN, bz = z0 + z - MARGIN;
        return ((long) wide[k] * wide[k] * (l.top[k] - l.bed[k]) << 40) + (long) (Simplex.hash01(0x504954L, bx, bz) * (1L << 38)) + 1;
    }

    public boolean none() {
        return none;
    }

    /** Whether a column is part of a stream so narrow that {@code half} closes it. */
    public boolean stream(int c, int half) {
        return river[c] && this.half[c] > 0 && this.half[c] <= half;
    }

    /** Whether a pyroclastic flow fills a column over which so many of its parcels came: streams, the wider the more it takes, and a fan at the shore of all other water. */
    public boolean flowFills(int c, int parcels) {
        if (half[c] == 0 || parcels < LEAST) return false;
        if (stream(c, parcels < 60 ? SMALL : MIDDLE)) return true;
        return !stream(c, MIDDLE) && shore(c, Math.min(8, 3 + parcels / 60));
    }

    /** Whether lava hardens in a column up to the water's top and runs over it: small streams, and lobes of new land at the shore of all other water. */
    public boolean lavaFills(int c) {
        return stream(c, SMALL) || half[c] > 0 && shore(c, 8);
    }

    private boolean shore(int c, int most) {
        // The middle line stays free, also in a narrow neck between two wide waters: new land never closes one.
        if (brook[c] < CLEAR || shore[c] > half[c] / 2.0 || top[c] - bed[c] > DEEP) return false;
        double lobes = 0.5 + 0.5 * Math.sin((x0 + (c & 15)) * 0.23 + 2 * Math.sin((z0 + (c >> 4)) * 0.11)) * Math.sin((z0 + (c >> 4)) * 0.19 + 2 * Math.sin((x0 + (c & 15)) * 0.13));
        return shore[c] <= 1 + (most - 1) * lobes;
    }

    /** Blocks a pit takes away of what fills a column. */
    public int pit(int c) {
        return pit[c];
    }

    /** Whether the stream comes back here first. */
    public boolean brook(int c) {
        return brook[c] == 0;
    }

    /** Days from the day a stream was filled by a flow to that on which a column of it is open again; middling rain: a brook after 2, all after 25. */
    public double flowOpens(int c) {
        if (!stream(c, MIDDLE)) return (25 - 2.0 * Math.min(8, (int) shore[c])) / speed(c);
        return (brook[c] == 0 ? 2 + 0.5 * uneven(c) : 6 + 19 * outward(c)) / speed(c);
    }

    /** The same for lava: a notch after 10 to 30 days, all after 60. New land at a shore stays: infinite. */
    public double lavaOpens(int c) {
        if (!stream(c, SMALL)) return Double.POSITIVE_INFINITY;
        double notch = Grid.clamp(20 / speed(c), 10, 30);
        return brook[c] == 0 ? notch + uneven(c) : notch + 5 + (55 - notch) * outward(c);
    }

    /** Days after which the steam under a pit breaks out. */
    public double blast(int c) {
        return 0.1 + 0.9 * Simplex.hash01(0x424C53L, x0 + (c & 15) >> 3, z0 + (c >> 4) >> 3);
    }

    private double outward(int c) {
        return Grid.clamp((brook[c] - 0.5 + uneven(c)) / half[c], 0, 1);
    }

    private double uneven(int c) {
        return Simplex.hash01(0x42454CL, x0 + (c & 15), z0 + (c >> 4));
    }

    /** How fast the stream works: with the rain of the climate, and with its own water. */
    double speed(int c) {
        return Grid.clamp(rain / 0.5 * Math.sqrt(half[c] / 3.0), 0.5, 3);
    }
}
