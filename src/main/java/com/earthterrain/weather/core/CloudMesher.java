package com.earthterrain.weather.core;

/**
 * Turns the cloud pattern around a point into quads: square patches whose columns get coarser with distance. Every mesh
 * holds two moments, the state the clouds had ({@link State from}) and the one they are going to ({@code to}), and each
 * vertex knows its place in both, so the clouds change smoothly instead of jumping when a new mesh arrives. Heights are
 * relative to the cloud base, which the caller adds ({@link CloudBase}). Runs on a worker thread and reuses its arrays.
 */
public final class CloudMesher {
    /** Receives the quads, corners in order (counter-clockwise from outside). */
    public interface Sink {
        /**
         * @param x,y,z   place in the {@code to} state, relative to its centre and to the cloud base; shade there
         * @param oldY    height in the {@code from} state, and the shade it had
         * @param toX,toZ from here to the middle of the column: where a column grows from or shrinks to
         * @param change  {@link #STEADY}, {@link #GROWS} or {@link #SHRINKS}
         */
        void vertex(float x, float y, float z, float shade, float oldY, float oldShade, float toX, float toZ, int change);
    }

    /** What the clouds look like at one moment: the weather, the mesh centre in pattern space and the wind's offset. */
    public record State(CloudField field, int x, int z, double offsetX, double offsetZ) {}

    public static final int STEADY = 0, GROWS = 1, SHRINKS = 2;
    private static final int NONE = -1;
    /** Brightness of the sides facing x and z, so the blocks read as blocks. */
    private static final float SIDE_X = 0.93f, SIDE_Z = 0.87f;
    /** Finest columns along a patch, and how many sizes there are: 4, 2 and 1 columns per patch. */
    private static final int PER_PATCH = 4, LEVELS = 3;
    /** Patches from the centre to where each size but the last ends. */
    private static final int[] REACH = {12, 24};
    /**
     * Steady undersides and tops reach this far, blocks, past their edges into the next face. Where a coarse column
     * meets two finer ones (or one merged strip meets two in the next row) the edges are T-junctions, and the
     * rasteriser leaves pixel-wide cracks there: the white dashes under a far overcast deck (G2.3.1.5). The overlap
     * hides inside the neighbouring column, and the blocky picture is drawn opaque, so it never shows.
     */
    static final float OVERLAP = 0.0625f;
    /** If the centre moved further than this many patches, it was a teleport: start afresh. */
    private static final int MAX_SHIFT = 8;

    private final CloudShape.Weather weather = new CloudShape.Weather();
    private final CloudShape.Column a = new CloudShape.Column(), b = new CloudShape.Column();
    private final Part main = new Part(), anvil = new Part();
    private State from, to;
    private Sink sink;
    private int finest, patch, half, stride, cell;

    /** One layer of the columns of the current size: heights and shades in both states, row-major with a border. */
    private static final class Part {
        int[] lo0 = {}, hi0, lo1, hi1;
        float[] under0, under1, over0, over1;
        byte[] change;

        void reserve(int n) {
            if (lo0.length >= n) return;
            lo0 = new int[n]; hi0 = new int[n]; lo1 = new int[n]; hi1 = new int[n];
            under0 = new float[n]; under1 = new float[n]; over0 = new float[n]; over1 = new float[n];
            change = new byte[n];
        }

        void set(int k, int oldLo, int oldHi, int newLo, int newHi) {
            boolean had = oldHi > oldLo, has = newHi > newLo;
            change[k] = (byte) (had ? has ? STEADY : SHRINKS : has ? GROWS : NONE);
            lo0[k] = had ? oldLo : newLo; hi0[k] = had ? oldHi : newLo;
            lo1[k] = has ? newLo : oldLo; hi1[k] = has ? newHi : oldLo;
        }

        /** Column n hides everything of its neighbour k, all the way from the old state to the new one. */
        boolean covers(int n, int k) {
            return change[n] == STEADY && lo0[n] <= lo0[k] && hi0[n] >= hi0[k] && lo1[n] <= lo1[k] && hi1[n] >= hi1[k];
        }
    }

    /** Size of a patch. Mesh centres must be multiples of it, so columns keep their places between builds. */
    public static int centreStep(int finest) {
        return finest * PER_PATCH;
    }

    /**
     * Builds the layer.
     *
     * @param finest column width near the centre
     * @param range  blocks from the centre the layer reaches
     */
    public void build(State from, State to, int finest, int range, Sink out) {
        this.finest = finest;
        patch = centreStep(finest);
        boolean jumped = Math.max(Math.abs(from.x - to.x), Math.abs(from.z - to.z)) > MAX_SHIFT * patch;
        this.from = jumped ? to : from;
        this.to = to;
        sink = out;
        int edge = Math.max(REACH[LEVELS - 2] + 1, range / patch);
        for (int level = 0; level < LEVELS; level++) {
            cell = finest << level;
            int patches = level < LEVELS - 1 ? Math.min(edge, REACH[level] + MAX_SHIFT) : edge, per = PER_PATCH >> level;
            half = patches * per;
            stride = 2 * half + 2;
            main.reserve(stride * stride);
            anvil.reserve(stride * stride);
            sample(level, per);
            for (int j = -half; j < half; j++) for (int p = -patches; p < patches; p++) {
                row(main, j, p * per, (p + 1) * per);
                row(anvil, j, p * per, (p + 1) * per);
            }
        }
        sink = null;
        this.from = this.to = null;
    }

    /** Column size a patch has in a state. Patch numbers are in pattern space. */
    private int level(State s, int pi, int pj) {
        int i = pi - s.x / patch, j = pj - s.z / patch, d = Math.max(i < 0 ? -i - 1 : i, j < 0 ? -j - 1 : j);
        for (int l = 0; l < LEVELS - 1; l++) if (d < REACH[l]) return l;
        return LEVELS - 1;
    }

    private void sample(int level, int per) {
        for (int j = -half - 1; j <= half; j++) for (int i = -half - 1; i <= half; i++) {
            int k = index(i, j);
            main.change[k] = anvil.change[k] = NONE;
            if (i < -half || j < -half || i >= half || j >= half) continue;
            int pi = Math.floorDiv(i, per) + to.x / patch, pj = Math.floorDiv(j, per) + to.z / patch;
            int was = level(from, pi, pj), is = level(to, pi, pj);
            // A patch that changes size is drawn in the finer one until it has taken the new shape.
            if (Math.min(was, is) != level) continue;
            int x = to.x + i * cell, z = to.z + j * cell;
            shape(from, x, z, was, a);
            shape(to, x, z, is, b);
            main.set(k, a.bottom, a.top, b.bottom, b.top);
            anvil.set(k, a.anvilBottom, a.anvilTop, b.anvilBottom, b.anvilTop);
            float u0 = shade(a.under), u1 = shade(b.under), o0 = shade(a.over), o1 = shade(b.over);
            // Where there is no cloud, a column has no brightness of its own.
            if (a.empty()) { u0 = u1; o0 = o1; }
            if (b.empty()) { u1 = u0; o1 = o0; }
            main.under0[k] = anvil.under0[k] = u0; main.under1[k] = anvil.under1[k] = u1;
            main.over0[k] = anvil.over0[k] = o0; main.over1[k] = anvil.over1[k] = o1;
        }
    }

    /** The column of the given size around pattern block (x, z), its heights relative to the cloud base. */
    private void shape(State s, int x, int z, int level, CloudShape.Column out) {
        int c = finest << level;
        double px = (Math.floorDiv(x, c) + 0.5) * c, pz = (Math.floorDiv(z, c) + 0.5) * c;
        s.field.at(px + s.offsetX, pz + s.offsetZ, weather);
        weather.base = 0;
        CloudShape.column(px, pz, weather, out);
    }

    private static float shade(float s) {
        return Math.round(s * 24) / 24f;
    }

    private int index(int i, int j) {
        return (j + half + 1) * stride + i + half + 1;
    }

    /** One patch's row of columns [from, to): merged undersides and tops, then the sides. */
    private void row(Part p, int j, int from, int to) {
        for (int i = from; i < to; ) {
            int k = index(i, j), e = i + 1;
            if (p.change[k] == NONE) { i = e; continue; }
            if (p.change[k] == STEADY)
                while (e < to && same(p, k, k + e - i, p.lo0, p.lo1, p.under0, p.under1)) e++;
            flat(p, k, i, e, j, true);
            i = e;
        }
        for (int i = from; i < to; ) {
            int k = index(i, j), e = i + 1;
            if (p.change[k] == NONE) { i = e; continue; }
            if (p.change[k] == STEADY)
                while (e < to && same(p, k, k + e - i, p.hi0, p.hi1, p.over0, p.over1)) e++;
            flat(p, k, i, e, j, false);
            i = e;
        }
        for (int i = from; i < to; i++) {
            int k = index(i, j);
            if (p.change[k] == NONE) continue;
            if (!p.covers(k - 1, k)) wall(p, 0, k, i, j);
            if (!p.covers(k + 1, k)) wall(p, 1, k, i, j);
            if (!p.covers(k - stride, k)) wall(p, 2, k, i, j);
            if (!p.covers(k + stride, k)) wall(p, 3, k, i, j);
        }
    }

    private static boolean same(Part p, int k, int n, int[] y0, int[] y1, float[] s0, float[] s1) {
        return p.change[n] == STEADY && y0[n] == y0[k] && y1[n] == y1[k] && s0[n] == s0[k] && s1[n] == s1[k];
    }

    private void flat(Part p, int k, int i, int e, int j, boolean bottom) {
        float x0 = i * cell, x1 = e * cell, z0 = j * cell, z1 = z0 + cell, cx = (x0 + x1) / 2, cz = z0 + cell / 2f;
        float y0 = bottom ? p.lo0[k] : p.hi0[k], y1 = bottom ? p.lo1[k] : p.hi1[k];
        float s0 = bottom ? p.under0[k] : p.over0[k], s1 = bottom ? p.under1[k] : p.over1[k];
        int c = p.change[k];
        if (c == STEADY) { x0 -= OVERLAP; x1 += OVERLAP; z0 -= OVERLAP; z1 += OVERLAP; }
        float za = bottom ? z0 : z1, zb = bottom ? z1 : z0;
        put(x0, za, y0, y1, s0, s1, cx, cz, c);
        put(x1, za, y0, y1, s0, s1, cx, cz, c);
        put(x1, zb, y0, y1, s0, s1, cx, cz, c);
        put(x0, zb, y0, y1, s0, s1, cx, cz, c);
    }

    /** A whole side of a column, also where a neighbour hides part of it: so no gap opens while heights change. */
    private void wall(Part p, int side, int k, int i, int j) {
        float x0 = i * cell, x1 = x0 + cell, z0 = j * cell, z1 = z0 + cell, cx = x0 + cell / 2f, cz = z0 + cell / 2f;
        float ax = side == 0 || side == 3 ? x0 : x1, az = side == 0 || side == 2 ? z0 : z1;
        float bx = side == 0 || side == 2 ? x0 : x1, bz = side == 1 || side == 2 ? z0 : z1;
        float f = side < 2 ? SIDE_X : SIDE_Z;
        // The anvil hangs far above the dark base, so its sides are lit all the way down.
        float b0 = f * (p == main ? p.under0[k] : p.over0[k]), b1 = f * (p == main ? p.under1[k] : p.over1[k]);
        float t0 = f * p.over0[k], t1 = f * p.over1[k];
        int c = p.change[k];
        put(ax, az, p.lo0[k], p.lo1[k], b0, b1, cx, cz, c);
        put(bx, bz, p.lo0[k], p.lo1[k], b0, b1, cx, cz, c);
        put(bx, bz, p.hi0[k], p.hi1[k], t0, t1, cx, cz, c);
        put(ax, az, p.hi0[k], p.hi1[k], t0, t1, cx, cz, c);
    }

    private void put(float x, float z, float y0, float y1, float s0, float s1, float cx, float cz, int change) {
        sink.vertex(x, y1, z, s1, y0, s0, cx - x, cz - z, change);
    }
}
