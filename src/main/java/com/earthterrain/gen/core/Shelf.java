package com.earthterrain.gen.core;

import java.util.Arrays;
import java.util.List;

/**
 * The shelf in front of a coast (G1.9.38). Waves plane off the rock they reach and spread what they and the rivers wear off over the
 * floor before the shore, so it falls away slowly (depth by distance^(2/3), as beaches do) down to the depth waves stir, and only then steeply
 * to the deep sea. How wide it is follows from the coast: wide before soft, low land, narrower before hard rock, hardly any where a range or a
 * volcano goes on down under the sea. The sea floor is only ever raised: land, the shore itself and what stands on the floor stay.
 */
public final class Shelf {
    private Shelf() {}

    /** Debug switch for comparisons; always true in game. */
    public static volatile boolean ENABLED = true;
    /** Width in blocks before low land of rock of hardness 0.8, before a range or volcano, and at most. */
    static final double WIDE = 850, STEEP = 140, MOST = 1000;
    /** Depth of the shelf's edge, and how deep the slope beyond it goes on. */
    static final double EDGE = 38, FOOT = 210;
    /** Width of that slope as a share of the shelf's. */
    static final double SLOPE = 0.9;
    /** Blocks looked at beyond the region's own grid for the coast before erosion. */
    static final int BEYOND = 2048;
    /** The finished coast shapes the shelf up to the first distance and not at all from the second: so far both regions at a border know it. */
    private static final double NEAR_LO = 160, NEAR_HI = 416;
    /** The glaciers that cut a fjord cut on through the shelf: none this close to one (blocks), all of it from the second number on. */
    private static final double TROUGH_LO = 50, TROUGH_HI = 290;

    /** A trough reaches this many cells in from the coast before erosion; land that sank nearer to it only slid off into deep water. 0: all counts. */
    static int INLAND = 2;

    /** Debug switch for comparisons; always true in game. */
    public static volatile boolean NOTCHES = true;
    /** A cell beside land this far (blocks) below the sea floor {@link #RING} cells round it begins to be a notch; twice as far, it is evened out whole. */
    private static final double NOTCH = 20;
    private static final int RING = 3;

    /** Depth at {@code t} shelf widths from the shore. */
    static double depth(double t) {
        return t <= 1 ? 2 + (EDGE - 2) * Math.cbrt(t * t) : EDGE + (FOOT - EDGE) * Grid.smoothstep(1, 1 + 2 * SLOPE, t);
    }

    /** Width before a coast of this hardness; {@code foothill} is how far into a range's belt it lies (0..1). */
    static double width(double hardness, double foothill) {
        double plain = Math.min(MOST, WIDE * Math.pow(0.8 / hardness, 1.2));
        return Grid.lerp(plain, Math.min(plain, STEEP), Grid.smoothstep(0.1, 0.6, foothill));
    }

    static void apply(RegionMaps m, WorldNoise wn, RockField rf) {
        if (!ENABLED) return;
        int cs = m.cellSize, n = m.n, out = BEYOND / cs, e = n + 2 * out;
        boolean sea = false;
        for (int c = 0; c < m.height.length && !sea; c++) sea = floor(m, c);
        if (!sea) return;
        float[] g = before(m, wn, out, e);
        List<Volcanoes.Volcano> islands = wn.volcanoes.in(m.originX - BEYOND, m.originZ - BEYOND, m.originX + n * cs + BEYOND, m.originZ + n * cs + BEYOND)
                .stream().filter(Volcanoes.Volcano::sea).toList();
        // The coast before erosion, the same for every region that sees it, and the finished one, which neighbours only share close by.
        int[] old = new int[e * e], shore = new int[n * n], trough = troughs(m, islands);
        double[] oldWidth = new double[e * e], width = new double[n * n];
        Arrays.fill(old, -1);
        Arrays.fill(shore, -1);
        Helpers.rows(e, j -> {
            RockField own = null; // most rows of an inland region need none
            for (int i = 0, c = j * e; i < e; i++, c++) if (coast(g, e, i, j)) {
                if (own == null && rf != null) own = new RockField(wn);
                old[c] = c;
                oldWidth[c] = widthAt(wn, own, islands, m.originX + (i - out) * cs + cs / 2, m.originZ + (j - out) * cs + cs / 2, false);
            }
        });
        Helpers.rows(n, j -> {
            RockField own = null;
            for (int i = 0, c = j * n; i < n; i++, c++) {
                int x = m.originX + i * cs + cs / 2, z = m.originZ + j * cs + cs / 2;
                if (!coast(m.height, n, i, j)) continue;
                if (own == null && rf != null) own = new RockField(wn);
                shore[c] = c;
                width[c] = widthAt(wn, own, islands, x, z, m.delta != null && m.delta[c] != 0);
            }
        });
        int[] land = shore.clone(); // the shore that is nearest in blocks
        nearest(old, oldWidth, e);
        nearest(land, null, n);
        nearest(shore, width, n);
        nearest(trough, null, n);
        float[] bare = m.height.clone();
        Helpers.rows(n, j -> {
            for (int i = 0; i < n; i++) {
                int c = j * n + i, q = (j + out) * e + i + out;
                float raw = bare[c];
                if (!floor(m, c)) continue; // (its own height is still the bare one)
                double off = land[c] < 0 ? 1e9 : far(c, land[c], n) * cs;
                double w = Grid.smoothstep(1.45 * cs, 2 * cs, off); // the cells beside land keep their height: the shoreline is drawn from them
                if (trough[c] >= 0) w *= Grid.smoothstep(TROUGH_LO, TROUGH_HI, far(c, trough[c], n) * cs);
                if (w <= 0) continue;
                double bx = m.originX + (i + 0.5) * cs, bz = m.originZ + (j + 0.5) * cs;
                double bend = 1 + 0.2 * wn.detail.fbm(bx / 900 + 71.3, bz / 900 - 18.9, 2), up = 0;
                // Where the sea has worn the old coast back, the distance to the finished one counts.
                if (old[q] >= 0) up = raise(raw, Math.max(far(q, old[q], e) * cs, Math.min(off, NEAR_HI)) / oldWidth[old[q]] * bend);
                double near = 1 - Grid.smoothstep(NEAR_LO, NEAR_HI, off);
                if (near > 0) up = Math.max(up, near * raise(raw, far(c, shore[c], n) * cs / width[shore[c]] * bend));
                if (up > 0) m.height[c] = (float) (raw + w * up);
            }
        });
        if (NOTCHES) notches(m, land, trough);
        m.bare = bare; // the slope stays that of the bare floor too: cliffs at the shore are drawn from it
    }

    /**
     * Evens out narrow notches right at the shore (G1.9.42): cells beside land, which the shelf leaves alone, that lie far below the floor round them.
     * The shoreline stays: it is drawn from the bare floor, and a lift only counts under water. Fjords, deltas and river mouths keep their depth.
     */
    private static void notches(RegionMaps m, int[] land, int[] trough) {
        int n = m.n, cs = m.cellSize;
        float[] h = m.height.clone();
        Helpers.rows(n, j -> {
            if (j < RING || j >= n - RING) return;
            for (int i = RING; i < n - RING; i++) {
                int c = j * n + i;
                if (h[c] > -NOTCH || land[c] < 0 || !floor(m, c) || far(c, land[c], n) > 1.5) continue;
                double w = trough[c] < 0 ? 1 : Grid.smoothstep(TROUGH_LO, TROUGH_HI, far(c, trough[c], n) * cs);
                if (w <= 0) continue;
                double round = 0;
                int wet = 0;
                boolean mouth = false;
                for (int v = -RING; v <= RING && !mouth; v++) for (int u = -RING; u <= RING; u++) {
                    int q = c + v * n + u;
                    int off = Math.max(Math.abs(u), Math.abs(v));
                    if (m.delta != null && m.delta[q] != 0 || off <= 2 && m.river[q] != 0) { mouth = true; break; }
                    if (off < RING || h[q] > -3 || m.isLake(q)) continue;
                    round += h[q];
                    wet++;
                }
                if (mouth || wet < 5) continue;
                double under = round / wet - h[c];
                if (under > NOTCH) m.height[c] = (float) (h[c] + w * under * Grid.smoothstep(NOTCH, 2 * NOTCH, under));
            }
        });
    }

    /** The cells (each its own index, else -1) of troughs that glaciers cut below the sea: sunk land that reaches in from the old coast, down to its mouth. */
    static int[] troughs(RegionMaps m, List<Volcanoes.Volcano> islands) {
        int n = m.n, cs = m.cellSize, top = 0;
        int[] of = new int[n * n], from = new int[n * n];
        Arrays.fill(of, -1);
        for (int c = 0; c < of.length; c++) {
            if (!sunk(m, c) || !inland(m, c)) continue;
            if (onIsland(islands, m.originX + c % n * cs + cs / 2, m.originZ + c / n * cs + cs / 2)) continue; // an island's valleys sank instead
            of[c] = c;
            from[top++] = c;
        }
        // On to the mouth, no further than that can be: so neighbour regions find the same.
        for (int step = 0, a = 0; step < INLAND + 1; step++) for (int end = top; a < end; a++) {
            int c = from[a], i = c % n, j = c / n;
            for (int v = Math.max(0, j - 1); v <= Math.min(n - 1, j + 1); v++) for (int u = Math.max(0, i - 1); u <= Math.min(n - 1, i + 1); u++) {
                int q = v * n + u;
                if (of[q] >= 0 || !sunk(m, q)) continue;
                of[q] = q;
                from[top++] = q;
            }
        }
        return of;
    }

    /** Land before erosion, deep under water now. */
    private static boolean sunk(RegionMaps m, int c) {
        return m.height[c] < -10 && m.preHeight[c] > 2;
    }

    /** No sea before erosion within {@link #INLAND} cells. */
    private static boolean inland(RegionMaps m, int c) {
        int n = m.n, i = c % n, j = c / n, r = INLAND - 1;
        for (int v = Math.max(0, j - r); v <= Math.min(n - 1, j + r); v++) for (int u = Math.max(0, i - r); u <= Math.min(n - 1, i + r); u++)
            if (m.preHeight[v * n + u] <= 0) return false;
        return true;
    }

    /** Sea floor deep enough for the shelf to lift. */
    private static boolean floor(RegionMaps m, int c) {
        return m.height[c] <= -3 && !m.isLake(c);
    }

    /** How far the shelf lifts a floor at height {@code raw}, {@code t} widths from the shore. */
    private static double raise(double raw, double t) {
        return Math.max(0, Math.min(softMax(raw, -depth(t), 8), -2.5) - raw);
    }

    /** The ground before erosion on the region's cells and {@code out} more to each side, between points 128 blocks apart that all regions share. */
    private static float[] before(RegionMaps m, WorldNoise wn, int out, int e) {
        int cs = m.cellSize, step = AirTiles.POINT, x0 = Math.floorDiv(m.originX - out * cs, step) - 1, z0 = Math.floorDiv(m.originZ - out * cs, step) - 1, k = e * cs / step + 4;
        float[] p = wn.air.points(x0, z0, k), g = new float[e * e];
        Helpers.rows(e, j -> {
            double v = (m.originZ + (j - out + 0.5) * cs) / step - z0;
            for (int i = 0; i < e; i++) {
                double u = (m.originX + (i - out + 0.5) * cs) / step - x0;
                int a = (int) u, b = (int) v, c = b * k + a;
                g[j * e + i] = (float) Grid.lerp(Grid.lerp(p[c], p[c + 1], u - a), Grid.lerp(p[c + k], p[c + k + 1], u - a), v - b);
            }
        });
        return g;
    }

    /** Land with sea beside it. */
    private static boolean coast(float[] g, int e, int i, int j) {
        int c = j * e + i;
        return g[c] > 0 && (i > 0 && g[c - 1] <= 0 || i < e - 1 && g[c + 1] <= 0 || j > 0 && g[c - e] <= 0 || j < e - 1 && g[c + e] <= 0);
    }

    private static double widthAt(WorldNoise wn, RockField rocks, List<Volcanoes.Volcano> islands, int x, int z, boolean mud) {
        double hard = 1, foothill;
        if (!mud && rocks != null) { // the column's own foothill is the same number
            foothill = rocks.cellColumn(x, z);
            hard = rocks.hardness(2);
        } else {
            if (mud) hard = 0.5; // mud and sand of the river
            foothill = RockField.setting(wn, x, z).foothill();
        }
        double w = width(hard, foothill);
        return onIsland(islands, x, z) ? Math.min(w, STEEP) : w;
    }

    private static boolean onIsland(List<Volcanoes.Volcano> islands, int x, int z) {
        for (Volcanoes.Volcano v : islands) if (Math.hypot(v.x() - x, v.z() - z) < v.radius()) return true;
        return false;
    }

    /** The higher of two, rounded where they meet within {@code k}. */
    private static double softMax(double a, double b, double k) {
        double u = Math.max(0, k - Math.abs(a - b)) / k;
        return Math.max(a, b) + u * u * k / 4;
    }

    private static double far(int a, int b, int e) {
        return Math.hypot(a % e - b % e, a / e - b / e);
    }

    /** Hands every cell the marked cell that is nearest, in widths of that cell if given (so the result has no steps); -1 if there is none. */
    static void nearest(int[] of, double[] width, int e) {
        boolean any = false;
        for (int c = 0; c < of.length && !any; c++) any = of[c] >= 0;
        if (!any) return;
        for (int round = 0; round < 2; round++) for (int way = 0; way < 2; way++) {
            int s = way == 0 ? 1 : -1;
            for (int b = 0; b < e; b++) {
                int j = way == 0 ? b : e - 1 - b, before = j - s;
                for (int turn = 0; turn < 2; turn++) for (int a = 0; a < e; a++) {
                    int i = turn == way ? a : e - 1 - a, c = j * e + i, back = turn == way ? -1 : 1;
                    if (turn == 0 && before >= 0 && before < e) for (int di = -1; di <= 1; di++) {
                        if (i + di >= 0 && i + di < e) take(of, width, e, c, i, j, of[before * e + i + di]);
                    }
                    if (i + back >= 0 && i + back < e) take(of, width, e, c, i, j, of[c + back]);
                }
            }
        }
    }

    /** Gives cell c = (i, j) the marked cell o if that is nearer than its own. */
    private static void take(int[] of, double[] width, int e, int c, int i, int j, int o) {
        int own = of[c];
        if (o < 0 || o == own) return;
        if (own < 0 || nearer(i, j, o, own, width, e)) of[c] = o;
    }

    /** Whether o is nearer to (i, j) than p: by the squares, and only where they are too close to call by the distances themselves (slow). */
    private static boolean nearer(int i, int j, int o, int p, double[] width, int e) {
        int ox = i - o % e, oz = j - o / e, px = i - p % e, pz = j - p / e;
        double a = ox * ox + oz * oz, b = px * px + pz * pz;
        if (width != null) {
            a *= width[p] * width[p];
            b *= width[o] * width[o];
        }
        if (Math.abs(a - b) > 1e-9 * (a + b)) return a < b;
        double d = Math.hypot(ox, oz), q = Math.hypot(px, pz);
        return width == null ? d < q : d / width[o] < q / width[p];
    }
}
