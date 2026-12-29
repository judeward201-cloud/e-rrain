package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Oxbow lakes (G1.7.1): loops a big slow river cut off. Nothing is placed: each region runs the wandering of its own big rivers
 * from their bends of today. The current wears the outer bank, most a little below the bend's sharpest place (Howard and Knutson's
 * rule: the pull of the bends upstream counts), so bends grow into loops until the river breaks through a loop's neck. The loop left
 * behind is the lake. Only soft floodplain wears: where the ground stands higher over the river, the loop stops.
 *
 * <p>Worked out once per region from its own cells, and only loops that lie wholly inside the region count, so no border cuts one.
 */
final class Oxbows {
    /** Distance of the points along the river, steps of wandering, and how far a sharp bend moves in one. */
    private static final double SPACING = 9, SPEED = 2.6;
    static final int STEPS = 240;
    /** Half-width of the wandering channel: a flood channel in the plain, narrower than a very wide river. */
    private static final double HALF_LO = 7, HALF_HI = 11;
    /** Ground up to this high over the river wears, less up to the second. */
    private static final double SOFT = 4, FIRM = 8;
    /** How far upstream a bend's pull reaches, in half-widths: at 1.5 rivers knot themselves up (130 lakes in 16 x 16 km), at 4 they cut nothing off, here about 20. */
    private static final double LAG = 2.5;
    /** Shortest lake, and least distance between two. */
    private static final double SHORTEST = 85, APART = 24;
    /** Blocks a lake keeps from the region's edge. */
    private static final int INSIDE = 96;

    /** A lake: its middle line, half-width at each point, and the height of its water (as a river level: whole blocks over the sea). */
    record Lake(double[] x, double[] z, double[] half, double top, double minX, double minZ, double maxX, double maxZ) {
        /** Blocks outside the lake's edge, negative inside. */
        double outside(double px, double pz, Simplex noise) {
            double away = Math.max(Math.max(minX - px, px - maxX), Math.max(minZ - pz, pz - maxZ));
            if (away > 60) return 1e9;
            double best = 1e9;
            for (int k = 0; k + 1 < x.length; k++) {
                double dx = x[k + 1] - x[k], dz = z[k + 1] - z[k], t = Grid.clamp(((px - x[k]) * dx + (pz - z[k]) * dz) / Math.max(1e-6, dx * dx + dz * dz), 0, 1);
                double d = Math.hypot(x[k] + t * dx - px, z[k] + t * dz - pz) - half[k] - t * (half[k + 1] - half[k]);
                if (d < best) best = d;
            }
            return best + 1.6 * noise.noise(px / 19 + 61, pz / 19 - 17) + 0.5 * noise.noise(px / 7, pz / 7 + 300);
        }

        double length() {
            double l = 0;
            for (int k = 0; k + 1 < x.length; k++) l += Math.hypot(x[k + 1] - x[k], z[k + 1] - z[k]);
            return l;
        }
    }

    /** What a region's big rivers left: loops they cut off, and fans behind broken levees ({@link Splays}). */
    record Found(List<Lake> lakes, List<Splays.Splay> splays) {}

    private static final Map<RegionMaps, Found> FOUND = Collections.synchronizedMap(new WeakHashMap<>());

    /** The lakes and fans that may touch the blocks the sampler has prepared. */
    static Found near(ColumnSampler cs) {
        int[] r = cs.prepared();
        int rb = cs.rm.settings().regionSize(), around = 72;
        List<Lake> out = new ArrayList<>();
        List<Splays.Splay> fans = new ArrayList<>();
        for (int rz = Math.floorDiv(r[1], rb); rz <= Math.floorDiv(r[3], rb); rz++) for (int rx = Math.floorDiv(r[0], rb); rx <= Math.floorDiv(r[2], rb); rx++) {
            Found f = found(cs, rx, rz);
            for (Lake l : f.lakes) if (l.maxX > r[0] - around && l.minX < r[2] + around && l.maxZ > r[1] - around && l.minZ < r[3] + around) out.add(l);
            for (Splays.Splay s : f.splays) if (s.touches(r[0], r[1], r[2], r[3])) fans.add(s);
        }
        return new Found(out, fans);
    }

    static List<Lake> of(ColumnSampler cs, int rx, int rz) {
        return found(cs, rx, rz).lakes;
    }

    static Found found(ColumnSampler cs, int rx, int rz) {
        RegionMaps m = cs.region(rx, rz);
        Found l = FOUND.get(m);
        if (l == null) {
            synchronized (cs.network(m)) {
                l = FOUND.get(m);
                if (l == null) FOUND.put(m, l = new Oxbows(cs, m).find());
            }
        }
        return l;
    }

    /** For tools: works a region out anew. */
    static Found again(ColumnSampler cs, int rx, int rz) {
        return new Oxbows(cs, cs.region(rx, rz)).find();
    }

    private final com.earthterrain.gen.core.WorldNoise world;
    private final RegionMaps m;
    private final RiverNetwork net;
    private final long seed;
    private final List<Lake> lakes = new ArrayList<>();
    private final List<Splays.Splay> splays = new ArrayList<>();
    /** Every river piece of the region by its 64-block square: x, z, half-width, level. */
    private final Map<Long, List<double[]>> rivers = new java.util.HashMap<>();

    private Oxbows(ColumnSampler cs, RegionMaps m) {
        this.world = cs.rm.noise();
        this.seed = cs.rm.seed();
        this.m = m;
        this.net = cs.network(m);
    }

    private Found find() {
        long began = System.nanoTime();
        int kp = RiverNetwork.PIECES + 1, edges = net.edges();
        for (int e = 0; e < edges; e++) for (int k = 0; k < kp; k++) {
            double x = net.path[e * 2 * kp + 2 * k], z = net.path[e * 2 * kp + 2 * k + 1];
            rivers.computeIfAbsent(square(x, z), q -> new ArrayList<>()).add(new double[] {x, z, net.drawWidth[e * kp + k], net.level[e * kp + k]});
        }
        int[] main = new int[edges]; // the biggest river flowing into each edge
        java.util.Arrays.fill(main, -1);
        for (int e = 0; e < edges; e++) {
            int j = net.next[e];
            if (j >= 0 && big(e) && (main[j] < 0 || m.flow[net.cellOfEdge[e]] > m.flow[net.cellOfEdge[main[j]]])) main[j] = e;
        }
        List<List<double[]>> stems = new ArrayList<>();
        for (int s = 0; s < edges; s++) {
            if (!big(s) || main[s] >= 0) continue;
            List<double[]> stem = new ArrayList<>();
            for (int e = s, prev = -1; e >= 0 && big(e) && (prev < 0 || main[e] == prev); prev = e, e = net.next[e]) {
                for (int k = 0; k < RiverNetwork.PIECES; k++) stem.add(new double[] {net.path[e * 2 * kp + 2 * k], net.path[e * 2 * kp + 2 * k + 1], net.drawWidth[e * kp + k], net.level[e * kp + k]});
            }
            if (stem.size() > 24) { why.merge("stems", 1, Integer::sum); wander(stem); stems.add(stem); }
        }
        // Fans last: they keep off the lakes.
        for (List<double[]> stem : stems) splays.addAll(Splays.along(even(stem), SPACING, seed, this::open, why));
        if (WHY != null) WHY.accept("region " + m.rx + "," + m.rz + ": " + why + " " + (System.nanoTime() - began) / 1_000_000 + " ms");
        return new Found(List.copyOf(lakes), List.copyOf(splays));
    }

    /**
     * The ground of this region's own map, also in its margin. Not blended with the neighbours' maps as {@link ColumnSampler#smoothGround} is: that
     * built up to three neighbour regions only to find these loops, and near the border no loop is kept anyway.
     */
    private double ground(double x, double z) {
        double gx = (Math.floor(x) + 0.5) / m.cellSize - 0.5, gz = (Math.floor(z) + 0.5) / m.cellSize - 0.5;
        int i = (int) Math.floor(gx), j = (int) Math.floor(gz), n = m.n, c = m.index(i, j);
        double fx = gx - i, fz = gz - j;
        float[] a = m.height;
        double top = a[c] + (a[c + 1] - a[c]) * fx, bot = a[c + n] + (a[c + n + 1] - a[c + n]) * fx;
        return top + (bot - top) * fz;
    }

    /** Whether a point lies in the region or its margin, where {@link #ground} knows it. */
    private boolean known(double x, double z) {
        double rb = m.inner * m.cellSize, by = (m.margin - 2) * m.cellSize;
        return x > m.rx * rb - by && x < (m.rx + 1) * rb + by && z > m.rz * rb - by && z < (m.rz + 1) * rb + by;
    }

    /** Whether a fan can lie on a point: well inside the region, low plain, clear of rivers, lakes and deltas. */
    private boolean open(double x, double z, double level) {
        double rb = m.inner * m.cellSize;
        if (x < m.rx * rb + INSIDE || x > (m.rx + 1) * rb - INSIDE || z < m.rz * rb + INSIDE || z > (m.rz + 1) * rb - INSIDE) return false;
        double over = ground(x, z) - level;
        if (over < -5 || over > 6) { no(over > 0 ? "splay: high ground" : "splay: deep ground"); return false; }
        if (!clear(x, z, 4 - 0.75 * HALF_HI)) { no("splay: beside a river"); return false; }
        if (lakeNear(x, z)) return false;
        for (com.earthterrain.gen.core.Deltas.Delta d : world.deltas.near(x - 60, z - 60, x + 60, z + 60)) if (d.sediment(x, z) > 0) return false;
        for (Lake l : lakes) if (x > l.minX - 12 && x < l.maxX + 12 && z > l.minZ - 12 && z < l.maxZ + 12) return false;
        return true;
    }

    private boolean big(int e) {
        int c = net.cellOfEdge[e], kp = RiverNetwork.PIECES + 1;
        return Math.floorDiv(m.globalI(c), m.inner) == m.rx && Math.floorDiv(m.globalJ(c), m.inner) == m.rz && net.drawWidth[e * kp] > Floodplains.WIDE_LO + 2 && net.level[e * kp] > 1.5;
    }

    /** For tools: told what became of each region's loops. */
    static volatile java.util.function.Consumer<String> WHY;
    private final Map<String, Integer> why = new java.util.TreeMap<>();

    /** Lets a river wander from its course of today; adds the loops it cuts off, the last ones first. */
    private void wander(List<double[]> stem) {
        double hw = 0;
        for (double[] p : stem) hw += p[2] / stem.size();
        double half = Grid.clamp(0.6 * hw, HALF_LO, HALF_HI), keep = Math.exp(-SPACING / (LAG * half));
        List<double[]> loops = new ArrayList<>();
        // The line as plain arrays (x, z, level): this is by far the longest loop here, some 1000 points x STEPS per river.
        Line p = new Line(even(stem));
        double[] pull = {}, nx = {}, nz = {};
        for (int step = 0; step < STEPS && p.n > 12; step++) {
            int n = p.n;
            if (pull.length < n) { pull = new double[2 * n]; nx = new double[2 * n]; nz = new double[2 * n]; }
            double sum = 0, weight = 0;
            pull[1] = pull[n - 2] = 0;
            for (int i = 2; i < n - 2; i++) {
                double ux = p.x[i] - p.x[i - 2], uz = p.z[i] - p.z[i - 2], vx = p.x[i + 2] - p.x[i], vz = p.z[i + 2] - p.z[i];
                double lu = Math.sqrt(ux * ux + uz * uz), lv = Math.sqrt(vx * vx + vz * vz), turn = Math.atan2(ux * vz - uz * vx, ux * vx + uz * vz);
                double bend = Grid.clamp(2 * half * turn / Math.max(1, (lu + lv) / 2), -1, 1); // width over radius
                sum = sum * keep + bend;
                weight = weight * keep + 1;
                pull[i] = -bend + 2.5 * sum / weight;
                double tx = ux + vx, tz = uz + vz, l = Math.max(1e-6, Math.sqrt(tx * tx + tz * tz));
                nx[i] = tz / l; // away from the inside of a bend that turns this way
                nz[i] = -tx / l;
            }
            for (int i = 3; i <= n - 4; i++) {
                double by = Grid.clamp(SPEED * (pull[i - 1] + 2 * pull[i] + pull[i + 1]) / 4, -2.5, 2.5);
                if (by == 0) continue;
                double to = Math.signum(by) * half, tx = p.x[i] + to * nx[i], tz = p.z[i] + to * nz[i];
                by *= known(tx, tz) ? 1 - Grid.smoothstep(SOFT, FIRM, ground(tx, tz) - p.level[i]) : 0;
                p.x[i] += by * nx[i];
                p.z[i] += by * nz[i];
            }
            p.even();
            p.cut(half, loops);
        }
        if (WHY != null) { why.merge("blocks before", (int) (even(stem).size() * SPACING), Integer::sum); why.merge("blocks after", (int) (p.n * SPACING), Integer::sum); why.merge("loops", loops.size(), Integer::sum); }
        for (int i = loops.size() - 1; i >= 0; i--) keep(loops.get(i), half);
    }

    /** A river's middle line while it wanders. */
    private static final class Line {
        /** Squares of 32 blocks, wider than any neck; the grid repeats every 128 of them (4096 blocks), which only adds points that are too far. */
        private static final int MASK = 127;
        int n;
        double[] x, z, level, x2, z2, level2;
        /** Per square the point added last, and per point the one before it in its square; -1 for none. */
        private final int[] head = new int[(MASK + 1) * (MASK + 1)];
        private int[] before;

        Line(List<double[]> p) {
            n = p.size();
            int room = 4 * n + 64;
            x = new double[room]; z = new double[room]; level = new double[room];
            x2 = new double[room]; z2 = new double[room]; level2 = new double[room];
            before = new int[room];
            java.util.Arrays.fill(head, -1);
            for (int i = 0; i < n; i++) { x[i] = p.get(i)[0]; z[i] = p.get(i)[1]; level[i] = p.get(i)[3]; }
        }

        /** The same line with points {@link #SPACING} apart. */
        void even() {
            int m = 0;
            x2[m] = x[0]; z2[m] = z[0]; level2[m++] = level[0];
            double left = SPACING;
            for (int i = 0; i + 1 < n; i++) {
                double dx = x[i + 1] - x[i], dz = z[i + 1] - z[i], l = Math.sqrt(dx * dx + dz * dz), at = left;
                for (; l > 0 && at <= l; at += SPACING) {
                    if (m == x2.length) {
                        x2 = java.util.Arrays.copyOf(x2, 2 * m);
                        z2 = java.util.Arrays.copyOf(z2, 2 * m);
                        level2 = java.util.Arrays.copyOf(level2, 2 * m);
                    }
                    double t = at / l;
                    x2[m] = x[i] + t * dx; z2[m] = z[i] + t * dz; level2[m++] = level[i] + t * (level[i + 1] - level[i]);
                }
                left = at - l;
            }
            swap(m);
        }

        private void swap(int m) {
            double[] a = x, b = z, c = level;
            x = x2; z = z2; level = level2;
            x2 = a; z2 = b; level2 = c;
            n = m;
            if (x2.length < x.length) { x2 = new double[x.length]; z2 = new double[x.length]; level2 = new double[x.length]; }
            if (before.length < x.length) before = new int[x.length];
        }

        private static int square(int i, int j) {
            return (j & MASK) * (MASK + 1) + (i & MASK);
        }

        /** Breaks through every neck narrower than the channel; the loops go to {@code loops} as x, z, x, z ... */
        void cut(double half, List<double[]> loops) {
            double neck = 2.3 * half * 2.3 * half;
            int least = (int) Math.ceil(7 * half / SPACING), m = 0;
            for (int k = 0; k < n; k++) {
                double vx = x[k], vz = z[k];
                int gi = (int) Math.floor(vx / 32), gj = (int) Math.floor(vz / 32), found = m;
                for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                    for (int i = head[square(gi + di, gj + dj)]; i >= 0; i = before[i]) {
                        if (i >= m - least || i >= found) continue;
                        double dx = x2[i] - vx, dz = z2[i] - vz;
                        if (dx * dx + dz * dz < neck) found = i;
                    }
                }
                if (found < m) {
                    double[] loop = new double[2 * (m - found)];
                    for (int i = found; i < m; i++) { loop[2 * (i - found)] = x2[i]; loop[2 * (i - found) + 1] = z2[i]; }
                    loops.add(loop);
                    // The points added last come first in their squares.
                    while (m > found + 1) remove(--m);
                }
                int q = square(gi, gj);
                before[m] = head[q];
                head[q] = m;
                x2[m] = vx; z2[m] = vz; level2[m++] = level[k];
            }
            for (int i = m - 1; i >= 0; i--) remove(i);
            swap(m);
        }

        private void remove(int i) {
            head[square((int) Math.floor(x2[i] / 32), (int) Math.floor(z2[i] / 32))] = before[i];
        }
    }

    /** The same line with points {@link #SPACING} apart. */
    private static List<double[]> even(List<double[]> p) {
        List<double[]> out = new ArrayList<>();
        out.add(p.get(0));
        double left = SPACING;
        for (int i = 0; i + 1 < p.size(); i++) {
            double[] a = p.get(i), b = p.get(i + 1);
            double l = Math.hypot(b[0] - a[0], b[1] - a[1]), at = left;
            for (; l > 0 && at <= l; at += SPACING) {
                double t = at / l;
                out.add(new double[] {a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1]), a[2] + t * (b[2] - a[2]), a[3] + t * (b[3] - a[3])});
            }
            left = at - l;
        }
        return out;
    }

    /** Keeps the part of a loop that lies clear of today's rivers, on low even ground. */
    private void keep(double[] loop, double half) {
        int n = loop.length / 2, from = -1, best = 0, start = 0;
        for (int i = 0; i <= n; i++) {
            boolean ok = i < n && clear(loop[2 * i], loop[2 * i + 1], 9);
            if (ok && from < 0) from = i;
            if (!ok && from >= 0) {
                if (i - from > best) { best = i - from; start = from; }
                from = -1;
            }
        }
        if ((best - 1) * SPACING < SHORTEST) { no("beside today's river"); return; }
        double[] x = new double[best], z = new double[best], w = new double[best];
        double level = Double.NaN, minX = 1e18, minZ = 1e18, maxX = -1e18, maxZ = -1e18;
        for (int i = 0; i < best; i++) {
            x[i] = loop[2 * (start + i)];
            z[i] = loop[2 * (start + i) + 1];
            double s = (double) i / (best - 1);
            // Silted up toward both ends.
            w[i] = Math.max(1.5, 0.75 * half * Math.sqrt(Math.sin(Math.PI * Grid.clamp(s, 0.03, 0.97))));
            minX = Math.min(minX, x[i] - half); maxX = Math.max(maxX, x[i] + half);
            minZ = Math.min(minZ, z[i] - half); maxZ = Math.max(maxZ, z[i] + half);
        }
        int rb = m.inner * m.cellSize;
        if (minX < m.rx * rb + INSIDE || maxX > (m.rx + 1) * rb - INSIDE || minZ < m.rz * rb + INSIDE || maxZ > (m.rz + 1) * rb - INSIDE) { no("at the border"); return; }
        List<com.earthterrain.gen.core.Deltas.Delta> deltas = world.deltas.near(minX, minZ, maxX, maxZ);
        // One water level: that of the river round it, which must not change by a block here.
        double lo = 1e9, hi = -1e9;
        for (int i = 0; i < best; i += 2) {
            double[] r = riverNear(x[i], z[i]);
            if (r == null) { no("far from the river"); return; }
            lo = Math.min(lo, r[3]);
            hi = Math.max(hi, r[3]);
        }
        level = Math.floor(lo);
        if (Math.floor(hi) != level || level < 1) { no("river steps"); return; }
        for (int i = 0; i < best; i++) {
            for (int q = 0; q < 9; q++) {
                double r = q == 0 ? 0 : q < 5 ? 14 : 24, a = q * Math.PI / 2 + (q < 5 ? 0 : Math.PI / 4);
                double g = ground(x[i] + r * Math.cos(a), z[i] + r * Math.sin(a)) - level;
                if (g < -2 || g > (q == 0 ? 6 : 10)) { no("ground"); return; }
            }
            for (com.earthterrain.gen.core.Deltas.Delta d : deltas) for (int q = 0; q < 5; q++) {
                if (d.sediment(x[i] + (q == 1 ? 60 : q == 2 ? -60 : 0), z[i] + (q == 3 ? 60 : q == 4 ? -60 : 0)) > 0) { no("delta"); return; }
            }
            if (lakeNear(x[i], z[i])) { no("lake"); return; }
        }
        for (Lake l : lakes) {
            if (l.minX > maxX + APART || l.maxX < minX - APART || l.minZ > maxZ + APART || l.maxZ < minZ - APART) continue;
            for (int i = 0; i < best; i++) for (int k = 0; k < l.x.length; k++) if (Math.hypot(l.x[k] - x[i], l.z[k] - z[i]) < APART + 2 * half) { no("beside another"); return; }
        }
        lakes.add(new Lake(x, z, w, level, minX, minZ, maxX, maxZ));
    }

    private void no(String reason) {
        why.merge(reason, 1, Integer::sum);
    }

    /** No river's edge within {@code gap} blocks. */
    private boolean clear(double x, double z, double gap) {
        for (int dj = -2; dj <= 2; dj++) for (int di = -2; di <= 2; di++) {
            for (double[] r : rivers.getOrDefault(square(x + 64 * di, z + 64 * dj), List.of())) if (Math.hypot(r[0] - x, r[1] - z) < r[2] + HALF_HI * 0.75 + gap) return false;
        }
        return true;
    }

    /** The nearest wide river piece within 128 blocks or more, or null. */
    private double[] riverNear(double x, double z) {
        double[] best = null;
        double least = 1e9;
        for (int dj = -3; dj <= 3; dj++) for (int di = -3; di <= 3; di++) for (double[] r : rivers.getOrDefault(square(x + 64 * di, z + 64 * dj), List.of())) {
            double d = Math.hypot(r[0] - x, r[1] - z) - r[2];
            if (r[2] > Floodplains.WIDE_LO && d < least) { least = d; best = r; }
        }
        return best;
    }

    private boolean lakeNear(double x, double z) {
        int gi = (int) Math.floor(x / m.cellSize), gj = (int) Math.floor(z / m.cellSize);
        for (int dj = -2; dj <= 2; dj++) for (int di = -2; di <= 2; di++) if (m.isLake(m.index(gi + di, gj + dj))) return true;
        return false;
    }

    private static long square(double x, double z) {
        return ((long) Math.floor(x / 64) << 32) ^ ((long) Math.floor(z / 64) & 0xffffffffL);
    }
}
