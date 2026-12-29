package com.earthterrain.gen.underground;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where the caves are (G1.6.1.1). Plain Java, thread-safe, and a function of the seed and world coordinates only, so
 * chunks line up whatever order they are made in. It knows nothing about the ground or water: {@link WaterGuard} says
 * how high caves may reach.
 *
 * <p>Caves gather around storeys, one per {@link #STOREY} blocks of height, whose level drifts slowly. Each storey has
 * tunnels (where two noises are both near zero), chambers and cracks. Shafts join a tunnel of one storey to a tunnel
 * of the next. Noise is sampled on a 4-block lattice in world coordinates and interpolated, and only where a storey
 * has caves.
 */
public final class CaveField {
    /** Blocks between cave storeys, and how far from a storey's level its caves are full size and gone. */
    static final int STOREY = 150, FULL = 12, REACH = 36;
    /** How far a storey's level drifts up and down. */
    static final double DRIFT = 35;
    /** Amount of caves under which tunnels would be too thin to walk. */
    private static final double THIN = 0.12;
    private static final int STEP = 4;
    private static final int SHAFT_CELL = 224;
    private static final double SHAFT_CHANCE = 0.5;
    /** Furthest a shaft can stick out of its cell. */
    private static final int SHAFT_OUT = 48;

    private record Shaft(double ax, double ay, double az, double bx, double by, double bz, double r) {}
    private static final Shaft NO_SHAFT = new Shaft(0, 0, 0, 0, 0, 0, 0);

    public final long seed;
    private final Simplex flat;
    private final Noise3 na, nb, nc, nd, nr;
    private final ConcurrentHashMap<Long, Shaft> shafts = new ConcurrentHashMap<>();

    public CaveField(long seed) {
        this.seed = seed;
        flat = new Simplex(seed ^ 0xCA7E01L);
        na = new Noise3(seed ^ 0xCA7E02L);
        nb = new Noise3(seed ^ 0xCA7E03L);
        nc = new Noise3(seed ^ 0xCA7E04L);
        nd = new Noise3(seed ^ 0xCA7E05L);
        nr = new Noise3(seed ^ 0xCA7E06L);
    }

    /** A box of blocks marked as cave: {@code size} x {@code size} columns from (x0, z0), heights minY up to topY. */
    public static final class Mask {
        public final int x0, z0, size, minY, topY;
        public final long[] bits;
        public boolean any;

        Mask(int x0, int z0, int size, int minY, int topY) {
            this.x0 = x0; this.z0 = z0; this.size = size; this.minY = minY; this.topY = topY;
            bits = new long[(Math.max(0, topY - minY + 1) * size * size + 63) >> 6];
        }

        /** Offsets from the box's corner. */
        public boolean get(int dx, int y, int dz) {
            if (y < minY || y > topY) return false;
            int i = ((y - minY) * size + dz) * size + dx;
            return (bits[i >> 6] >>> (i & 63) & 1) != 0;
        }

        void set(int dx, int y, int dz) {
            int i = ((y - minY) * size + dz) * size + dx;
            bits[i >> 6] |= 1L << (i & 63);
            any = true;
        }
    }

    double drift(double x, double z) {
        return DRIFT * flat.noise(x / 420, z / 420);
    }

    /** Cave provinces: areas with many, few or no caves, the same for every storey. */
    private double province(double x, double z) {
        return flat.noise(x / 1500 + 511.3, z / 1500 - 77.7);
    }

    /** How many caves storey k has here: 0 none, 1 full. */
    private double presence(int k, double province, double x, double z) {
        double p = 0.36 + 0.9 * province + 0.5 * flat.noise(x / 480 + 37.13 * k, z / 480 - 91.7 * k);
        return Math.max(0, Math.min(1, p * 1.8));
    }

    /** Full size near the storey's level, shrinking to nothing at {@link #REACH}. */
    private static double gate(double above) {
        return 1 - Grid.smoothstep(FULL, REACH, Math.abs(above));
    }

    private static double tunnelWidth(double amount) {
        return amount <= THIN ? -0.06 : 0.028 + 0.038 * Math.sqrt(amount); // below zero ends a tunnel bluntly, not in crumbs
    }

    // The noises are zero all over their own grid planes, so each is turned and tilted: no cave follows an axis.
    private double tunnelA(double x, double y, double z) {
        return na.at((0.83 * x + 0.56 * z) / 93, (y + 0.17 * x) / 56 + 0.37, (0.83 * z - 0.56 * x) / 93);
    }

    private double tunnelB(double x, double y, double z) {
        return nb.at((0.94 * x - 0.34 * z) / 81, (y - 0.21 * z) / 51 - 0.21, (0.94 * z + 0.34 * x) / 81);
    }

    /** Marks the cave blocks of a box. x0, z0 and size must be multiples of 4. */
    public Mask fill(int x0, int z0, int size, int minY, int topY) {
        Mask m = new Mask(x0, z0, size, minY, topY);
        if (topY < minY) return m;
        int n = size / STEP + 1, nn = n * n;
        double[] drift = new double[nn], prov = new double[nn];
        double best = -1;
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                double x = x0 + i * STEP, z = z0 + j * STEP;
                drift[j * n + i] = drift(x, z);
                best = Math.max(best, prov[j * n + i] = province(x, z));
            }
        }
        if (0.36 + 0.9 * best + 0.5 <= 0) return m; // no storey can have caves here
        Level lo = new Level(nn), hi = new Level(nn);
        int y0 = Math.floorDiv(minY, STEP) * STEP;
        level(lo, x0, z0, n, y0, drift, prov);
        for (int y = y0; y <= topY; y += STEP) {
            level(hi, x0, z0, n, y + STEP, drift, prov);
            if (lo.live || hi.live) {
                noise(lo, x0, z0, n);
                noise(hi, x0, z0, n);
                for (int j = 0; j < n - 1; j++) for (int i = 0; i < n - 1; i++) cell(m, lo, hi, i, j, n, y);
            }
            Level t = lo; lo = hi; hi = t;
        }
        shafts(m);
        return m;
    }

    /** Lattice values at one height: w tunnel width, a and b the tunnel noises, c chamber density, d crack noise, e crack width. */
    private static final class Level {
        int y;
        boolean live, ready;
        final double[][] v;

        Level(int nn) {
            v = new double[6][nn];
        }
    }

    private static final int W = 0, A = 1, B = 2, C = 3, D = 4, E = 5;

    private void level(Level l, int x0, int z0, int n, int y, double[] drift, double[] prov) {
        l.y = y;
        l.live = l.ready = false;
        double[] w = l.v[W];
        for (int q = 0; q < n * n; q++) {
            double s = y - drift[q];
            int k = (int) Math.floor(s / STOREY + 0.5);
            double g = gate(s - k * (double) STOREY);
            w[q] = g <= 0 ? 0 : g * presence(k, prov[q], x0 + q % n * STEP, z0 + q / n * STEP);
            if (w[q] > 0) l.live = true;
        }
    }

    /** The noises of a level; on entry w holds the amount of caves (0 to 1). */
    private void noise(Level l, int x0, int z0, int n) {
        if (l.ready) return;
        l.ready = true;
        double y = l.y;
        double deep = Grid.smoothstep(60, -250, y);
        for (int q = 0; q < n * n; q++) {
            double x = x0 + q % n * STEP, z = z0 + q / n * STEP, amount = l.v[W][q];
            double rough = nr.at(x / 13, y / 11, z / 13);
            l.v[W][q] = tunnelWidth(amount) * (1 + 0.4 * rough);
            l.v[A][q] = tunnelA(x, y, z);
            l.v[B][q] = tunnelB(x, y, z);
            l.v[C][q] = nc.at(x / 78, y / 42, z / 78) + 0.05 * rough - (0.60 - 0.15 * deep) - 0.6 * (1 - amount);
            l.v[D][q] = nd.at((0.71 * x + 0.71 * z + 0.2 * y) / 64, y / 210, (0.71 * z - 0.71 * x + 0.13 * y) / 64);
            double e = Math.min(amount * 1.5 - 0.3, 4 * nd.at(x / 120 + 40.5, y / 90, z / 120 - 17.5) - 1.1);
            l.v[E][q] = e <= 0 ? -0.06 : 0.018 + 0.02 * e;
        }
    }

    private static void cell(Mask m, Level lo, Level hi, int i, int j, int n, int y) {
        int q = j * n + i;
        double[][] c = new double[6][];
        boolean tunnel = false, chamber, crack = false;
        double wMax = max(lo.v[W], hi.v[W], q, n);
        if (wMax > 0) tunnel = near(lo.v[A], hi.v[A], q, n, wMax) && near(lo.v[B], hi.v[B], q, n, wMax);
        chamber = max(lo.v[C], hi.v[C], q, n) > 0;
        double eMax = max(lo.v[E], hi.v[E], q, n);
        if (eMax > 0) crack = near(lo.v[D], hi.v[D], q, n, eMax);
        if (!tunnel && !chamber && !crack) return;
        for (int f = 0; f < 6; f++) {
            double[] a = lo.v[f], b = hi.v[f];
            c[f] = new double[]{a[q], a[q + 1], a[q + n], a[q + n + 1], b[q], b[q + 1], b[q + n], b[q + n + 1]};
        }
        for (int dy = 0; dy < STEP; dy++) {
            int by = y + dy;
            if (by < m.minY || by > m.topY) continue;
            for (int dz = 0; dz < STEP; dz++) {
                for (int dx = 0; dx < STEP; dx++) {
                    boolean open = false;
                    if (tunnel) {
                        double w = at(c[W], dx, dy, dz);
                        if (w > 0) {
                            double a = at(c[A], dx, dy, dz), b = at(c[B], dx, dy, dz);
                            open = a * a + b * b < w * w;
                        }
                    }
                    if (!open && chamber) open = at(c[C], dx, dy, dz) > 0;
                    if (!open && crack) open = Math.abs(at(c[D], dx, dy, dz)) < at(c[E], dx, dy, dz);
                    if (open) m.set(i * STEP + dx, by, j * STEP + dz);
                }
            }
        }
    }

    private static double at(double[] c, int dx, int dy, int dz) {
        double x = dx * 0.25, y = dy * 0.25, z = dz * 0.25;
        double l0 = c[0] + (c[1] - c[0]) * x, l1 = c[2] + (c[3] - c[2]) * x;
        double h0 = c[4] + (c[5] - c[4]) * x, h1 = c[6] + (c[7] - c[6]) * x;
        double l = l0 + (l1 - l0) * z, h = h0 + (h1 - h0) * z;
        return l + (h - l) * y;
    }

    private static double max(double[] a, double[] b, int q, int n) {
        return Math.max(Math.max(Math.max(a[q], a[q + 1]), Math.max(a[q + n], a[q + n + 1])),
                Math.max(Math.max(b[q], b[q + 1]), Math.max(b[q + n], b[q + n + 1])));
    }

    private static double min(double[] a, double[] b, int q, int n) {
        return Math.min(Math.min(Math.min(a[q], a[q + 1]), Math.min(a[q + n], a[q + n + 1])),
                Math.min(Math.min(b[q], b[q + 1]), Math.min(b[q + n], b[q + n + 1])));
    }

    /** Whether a value interpolated in the cell can come within w of zero. */
    private static boolean near(double[] a, double[] b, int q, int n, double w) {
        return min(a, b, q, n) < w && max(a, b, q, n) > -w;
    }

    private void shafts(Mask m) {
        int x1 = m.x0 + m.size - 1, z1 = m.z0 + m.size - 1;
        int k0 = Math.floorDiv(m.minY - (int) DRIFT, STOREY), k1 = Math.floorDiv(m.topY + (int) DRIFT, STOREY);
        for (int cz = Math.floorDiv(m.z0 - SHAFT_OUT, SHAFT_CELL); cz <= Math.floorDiv(z1 + SHAFT_OUT, SHAFT_CELL); cz++) {
            for (int cx = Math.floorDiv(m.x0 - SHAFT_OUT, SHAFT_CELL); cx <= Math.floorDiv(x1 + SHAFT_OUT, SHAFT_CELL); cx++) {
                for (int k = k0; k <= k1; k++) {
                    if (Simplex.hash01(seed ^ 0x5AF7 ^ (long) k << 32, cx, cz) >= SHAFT_CHANCE) continue;
                    Shaft s = shaft(cx, cz, k);
                    if (s != NO_SHAFT) dig(m, s);
                }
            }
        }
    }

    private void dig(Mask m, Shaft s) {
        double out = s.r + 8;
        if (Math.max(s.ax, s.bx) + out < m.x0 || Math.min(s.ax, s.bx) - out > m.x0 + m.size
                || Math.max(s.az, s.bz) + out < m.z0 || Math.min(s.az, s.bz) - out > m.z0 + m.size) return;
        for (int y = Math.max(m.minY, (int) Math.ceil(s.by)); y <= Math.min(m.topY, (int) s.ay); y++) {
            double t = (y - s.by) / (s.ay - s.by), bend = 7 * Math.min(1, 6 * t * (1 - t));
            double px = s.bx + (s.ax - s.bx) * t + bend * flat.noise(y / 34.0, s.ax);
            double pz = s.bz + (s.az - s.bz) * t + bend * flat.noise(y / 34.0, s.az + 9.5);
            double r = s.r * (1 + 0.25 * flat.noise(y / 11.0, s.bx - 3.5));
            for (int dz = Math.max(0, (int) Math.ceil(pz - r) - m.z0); dz <= Math.min(m.size - 1, (int) Math.floor(pz + r) - m.z0); dz++) {
                for (int dx = Math.max(0, (int) Math.ceil(px - r) - m.x0); dx <= Math.min(m.size - 1, (int) Math.floor(px + r) - m.x0); dx++) {
                    double ex = m.x0 + dx - px, ez = m.z0 + dz - pz;
                    if (ex * ex + ez * ez < r * r) m.set(dx, y, dz);
                }
            }
        }
    }

    /** The shaft of a cell from storey k + 1 down to storey k, between real tunnels, or {@link #NO_SHAFT}. Cached: it never changes. */
    private Shaft shaft(int cx, int cz, int k) {
        long key = (cx & 0x1FFFFFFL) << 32 | (cz & 0x1FFFFFFL) << 7 | (k + 8 & 127);
        Shaft s = shafts.get(key);
        if (s != null) return s;
        if (shafts.size() > 20000) shafts.clear();
        long h = seed ^ 0xB07704L ^ (long) k << 32;
        double px = cx * (double) SHAFT_CELL + 48 + Simplex.hash01(h, cx, cz) * (SHAFT_CELL - 96);
        double pz = cz * (double) SHAFT_CELL + 48 + Simplex.hash01(~h, cx, cz) * (SHAFT_CELL - 96);
        double[] top = tunnelNear(px, pz, k + 1);
        double[] bot = top == null ? null : tunnelNear(top[0], top[2], k);
        s = bot == null ? NO_SHAFT : new Shaft(top[0], top[1], top[2], bot[0], bot[1], bot[2], 2.3 + 1.7 * Simplex.hash01(h ^ 77, cx, cz));
        shafts.put(key, s);
        return s;
    }

    /** The middle of a tunnel on storey k's level within 32 blocks, or null. */
    private double[] tunnelNear(double px, double pz, int k) {
        double best = 0.6;
        double[] at = null;
        for (int j = -8; j <= 8; j++) {
            for (int i = -8; i <= 8; i++) {
                double x = px + i * 4, z = pz + j * 4, y = k * (double) STOREY + drift(x, z);
                double w = tunnelWidth(presence(k, province(x, z), x, z));
                if (w < 0.03) continue;
                double a = tunnelA(x, y, z), d = Math.abs(a) / w;
                if (d >= best) continue;
                d = Math.hypot(a, tunnelB(x, y, z)) / w;
                if (d < best) {
                    best = d;
                    at = new double[]{x, y, z};
                }
            }
        }
        return at;
    }
}
