package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * River deltas (G1.9.15.3): a big plan river drops its sediment where it meets the sea. Flood after flood takes the
 * cheapest way to open water and leaves a lobe there; raised lobes make that way longer, so the river moves to another
 * side. In deep water the sediment is swallowed before any land shows, and waves carry a share of it away.
 * The branches need no solved water levels: everything here stands at sea level, so a branch is ground cut below the sea
 * and the river network still ends at the head. Worked out once per mouth from the plan and the ground before erosion,
 * so every region and chunk gets the same delta.
 */
public final class Deltas {
    /** Debug switch (GenTool --deltas 0). */
    public static volatile boolean ENABLED = true;
    /** Grid of one delta: cell size and cells to each side of the head. */
    static final int CELL = 64, HALF = 44, N = 2 * HALF + 1;
    /** Farthest a delta reaches from its head, in blocks. */
    static final int REACH = (HALF + 1) * CELL;
    /** Plan flow (256-block cells) from which a river can build one. */
    static final double MIN_FLOW = 120;
    /** Blocks of ground worn off the river's whole basin that reach the mouth, at full relief in rock of hardness 1. */
    static volatile double YIELD = 1.3;
    /** Share of open sea round the mouth ({@link Coast#exposure}, 1,280 blocks) up to which waves take nothing, and from which they take all. */
    static final double CALM = 0.5, STORMY = 0.85;
    static final int FLOODS = 90;
    /** No sediment lies higher. Between new land and the hill behind it the mean of both stood as a dam across the hill's own valleys. */
    private static final double HIGHEST = 1.8;
    /** Height of new land, the slope of its front under water, and the least new land (blocks²) that counts. */
    static final double TOP = 1.5, FRONT = 0.07, LEAST_LAND = 300_000;
    /** Sea joined to the mouth within the grid, in cells (1 km²): less is a pond in the land, not the sea. */
    static final int LEAST_SEA = 256, SEA_LEFT = 80;
    /** How far onto the old coast the new land reaches, in cells. */
    private static final int JOIN = 5;
    /** Cells between two river mouths of one delta. */
    static final int MOUTH_GAP = 6;
    /** The least it comes down to where a delta would have a single mouth. */
    static final int LEAST_GAP = 3;
    /** Water beside the new land smaller than this many cells (0.1 km2) silts up with it. */
    static final int POND = 25;

    /** One branch: points (x, z, ...), and the half-width at each. */
    record Branch(double[] path, double[] halfWidth) {}

    /** A finished delta. {@code height} is the ground with the sediment, {@code thick} the sediment alone. */
    public static final class Delta {
        public final double x, z, flow, exposure, volume;
        public double land;
        final double ox, oz;
        final float[] height = new float[N * N], thick = new float[N * N];
        final List<Branch> branches = new ArrayList<>();
        /** Channels of the river itself; the rest of {@link #branches} are other rivers' ways through the new land. */
        public int mouths;
        /** Pieces {ax, az, ha, bx, bz, hb} that can matter in each cell. */
        private double[][][] near;

        Delta(double x, double z, double flow, double exposure, double volume) {
            this.x = x; this.z = z; this.flow = flow; this.exposure = exposure; this.volume = volume;
            ox = x - HALF * CELL; oz = z - HALF * CELL;
        }

        private double at(float[] a, double bx, double bz) {
            double gx = (bx - ox) / CELL, gz = (bz - oz) / CELL;
            if (!(gx >= 0 && gz >= 0 && gx < N - 1 && gz < N - 1)) return 0;
            int i = (int) gx, j = (int) gz, c = j * N + i;
            double fx = gx - i, fz = gz - j;
            double t = a[c] + (a[c + 1] - a[c]) * fx, b = a[c + N] + (a[c + N + 1] - a[c + N]) * fx;
            return t + (b - t) * fz;
        }

        /** Thickness of the sediment at a point. */
        public double sediment(double bx, double bz) {
            return at(thick, bx, bz);
        }

        /** Where the river stands at sea level and the delta's main channel begins: x, z. */
        public double[] start() {
            return Arrays.copyOf(branches.get(0).path, 2);
        }

        private double[][] pieces(double bx, double bz) {
            int i = (int) Math.round((bx - ox) / CELL), j = (int) Math.round((bz - oz) / CELL);
            return i < 0 || j < 0 || i >= N || j >= N ? NONE : near[j * N + i];
        }

        private void index() {
            List<List<double[]>> bins = new ArrayList<>();
            for (int c = 0; c < N * N; c++) bins.add(null);
            for (Branch b : branches) for (int k = 0; k + 1 < b.halfWidth.length; k++) {
                double[] p = {b.path[2 * k], b.path[2 * k + 1], b.halfWidth[k], b.path[2 * k + 2], b.path[2 * k + 3], b.halfWidth[k + 1]};
                double pad = Math.max(p[2], p[5]) * 1.5 + BANK + CELL;
                int i0 = cell(Math.min(p[0], p[3]) - pad - ox), i1 = cell(Math.max(p[0], p[3]) + pad - ox);
                int j0 = cell(Math.min(p[1], p[4]) - pad - oz), j1 = cell(Math.max(p[1], p[4]) + pad - oz);
                for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
                    if (bins.get(j * N + i) == null) bins.set(j * N + i, new ArrayList<>());
                    bins.get(j * N + i).add(p);
                }
            }
            near = new double[N * N][][];
            for (int c = 0; c < N * N; c++) near[c] = bins.get(c) == null ? NONE : bins.get(c).toArray(NONE);
        }

        private static int cell(double d) {
            return Math.max(0, Math.min(N - 1, (int) Math.round(d / CELL)));
        }
    }

    private static final double[][] NONE = {};
    /** Farthest a lobe reaches, in cells, and the blocks to each cell of a quarter of it. */
    private static final int LOBE = 34;
    private static final double[] FAR = new double[(LOBE + 1) * (LOBE + 1)];
    /** Length of a step to each neighbour, in cells. */
    private static final double[] STEP = new double[8];
    static {
        for (int c = 0; c < FAR.length; c++) FAR[c] = Math.hypot(c % (LOBE + 1), c / (LOBE + 1)) * CELL;
        for (int q = 0; q < 8; q++) STEP[q] = Math.hypot(Grid.DX8[q], Grid.DZ8[q]);
    }
    /** Farthest a branch bends off its cells. */
    private static final double BEND = 58;
    /** Blocks beside a branch over which its low bank rises. */
    private static final double BANK = 40;

    private final WorldNoise wn;
    private final ConcurrentHashMap<Long, Mouths> tiles = new ConcurrentHashMap<>();

    Deltas(WorldNoise wn) {
        this.wn = wn;
    }

    /** Every delta that can touch the rectangle. Only the mouths that near are looked at (G5.2.7). */
    public List<Delta> near(double x0, double z0, double x1, double z1) {
        if (!ENABLED || !RegionPipeline.planEnabled) return List.of();
        int t = ContinentalPlan.TILE_BLOCKS, pad = REACH + ContinentalPlan.CELL;
        List<Delta> out = new ArrayList<>();
        for (int tz = Math.floorDiv((int) z0 - pad, t); tz <= Math.floorDiv((int) z1 + pad, t); tz++)
            for (int tx = Math.floorDiv((int) x0 - pad, t); tx <= Math.floorDiv((int) x1 + pad, t); tx++)
                for (Mouth m : mouths(tx, tz).big) {
                    double x = m.s.bx(), z = m.s.bz();
                    if (x + REACH < x0 || x - REACH > x1 || z + REACH < z0 || z - REACH > z1) continue;
                    Delta d = m.delta();
                    if (d != null) out.add(d);
                }
        return out;
    }

    /** The deltas of the rivers that reach the sea in this plan tile. */
    public List<Delta> tile(int tx, int tz) {
        List<Delta> out = new ArrayList<>();
        for (Mouth m : mouths(tx, tz).big) if (m.delta() != null) out.add(m.delta());
        return List.copyOf(out);
    }

    /** Where a plan tile's rivers reach the sea, the biggest first: all of them, and those big enough for a delta. */
    private record Mouths(List<ContinentalPlan.Segment> ends, List<Mouth> big) {}

    private Mouths mouths(int tx, int tz) {
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        Mouths l = tiles.get(key);
        if (l != null) return l;
        List<ContinentalPlan.Segment> segs = wn.plan(tx, tz).segments, ends = new ArrayList<>(); // outside the map: the plan has a cache of its own
        for (ContinentalPlan.Segment s : segs)
            if (s.next() < 0 && !s.fjord(ContinentalPlan.CARVE_PIECES - 1) && ground(s.bx(), s.bz()) <= 0) ends.add(s);
        ends.sort(BIGGEST);
        List<Mouth> out = new ArrayList<>();
        for (ContinentalPlan.Segment s : ends) if (s.flow() >= MIN_FLOW) out.add(new Mouth(s, segs));
        l = new Mouths(ends, out);
        Mouths old = tiles.putIfAbsent(key, l);
        return old == null ? l : old;
    }

    /** Which of two rivers may build its delta first; one order for all tiles, so both sides of a tile border agree. */
    static final Comparator<ContinentalPlan.Segment> BIGGEST = Comparator.comparingDouble((ContinentalPlan.Segment s) -> -s.flow())
            .thenComparingInt(ContinentalPlan.Segment::tx).thenComparingInt(ContinentalPlan.Segment::tz).thenComparingInt(ContinentalPlan.Segment::id);

    /** The plan tiles with mouths within {@link #REACH} of a point, its own first (a mouth can lie in the ring round its tile). */
    static List<int[]> tilesNear(ContinentalPlan.Segment s) {
        int t = ContinentalPlan.TILE_BLOCKS, r = REACH + ContinentalPlan.CELL;
        List<int[]> out = new ArrayList<>(List.of(new int[]{s.tx(), s.tz()}));
        for (int tz = (int) Math.floor((s.bz() - r) / t); tz <= (int) Math.floor((s.bz() + r) / t); tz++)
            for (int tx = (int) Math.floor((s.bx() - r) / t); tx <= (int) Math.floor((s.bx() + r) / t); tx++)
                if (tx != s.tx() || tz != s.tz()) out.add(new int[]{tx, tz});
        return out;
    }

    /** One big river's mouth; its delta is worked out when a region first comes near it. */
    private final class Mouth {
        final ContinentalPlan.Segment s;
        private List<ContinentalPlan.Segment> segs;
        private Delta delta;
        private volatile boolean known;

        Mouth(ContinentalPlan.Segment s, List<ContinentalPlan.Segment> segs) {
            this.s = s; this.segs = segs;
        }

        /** Null if there is none. Locks only ever go on to bigger rivers, so two threads can't wait for each other. */
        Delta delta() {
            if (!known) synchronized (this) {
                if (!known) {
                    delta = find();
                    segs = null;
                    known = true;
                }
            }
            return delta;
        }

        private Delta find() {
            double e = exposure(s.bx(), s.bz());
            // What carried() can give at most is 1.68: the waves alone can settle it.
            if (kept(s, e) * 1.7 < LEAST_LAND || pond(s)) return null;
            double v = volume(segs, s, e);
            if (v < LEAST_LAND) return null;
            Mouths here = mouths(s.tx(), s.tz());
            if (taken(here)) return null;
            Delta d = grow(Deltas.this::ground, wn.surface, s, here.ends, e, v);
            if (d == null) return null;
            // The next plan tile's rivers count too (G1.9.15.3.2). Asked last: most rivers build no delta, and a plan takes 0.1 s.
            List<ContinentalPlan.Segment> ends = new ArrayList<>(here.ends);
            for (int[] t : tilesNear(s)) {
                if (t[0] == s.tx() && t[1] == s.tz()) continue;
                Mouths l = mouths(t[0], t[1]);
                if (taken(l)) return null;
                for (ContinentalPlan.Segment o : l.ends) if (d.sediment(o.bx(), o.bz()) > 0) ends.add(o);
            }
            return ends.size() == here.ends.size() ? d : grow(Deltas.this::ground, wn.surface, s, ends, e, v);
        }

        /** Whether a bigger river's delta is there already. */
        private boolean taken(Mouths l) {
            for (Mouth m : l.big)
                if (BIGGEST.compare(m.s, s) < 0 && Math.hypot(m.s.bx() - s.bx(), m.s.bz() - s.bz()) < REACH && m.delta() != null) return true;
            return false;
        }
    }

    private static double kept(ContinentalPlan.Segment mouth, double exposure) {
        return mouth.flow() * ContinentalPlan.CELL * ContinentalPlan.CELL * YIELD * (1 - Grid.smoothstep(CALM, STORMY, exposure));
    }

    /** Whether {@link #ownSea} finds too little sea here, without the ground of the whole grid. */
    private boolean pond(ContinentalPlan.Segment s) {
        double ox = s.bx() - HALF * CELL, oz = s.bz() - HALF * CELL;
        boolean[] seen = new boolean[N * N];
        int[] queue = new int[LEAST_SEA + 8];
        int at = 0, tail = 0;
        queue[tail++] = HALF * N + HALF;
        seen[queue[0]] = true;
        while (at < tail) {
            int c = queue[at++], i = c % N, j = c / N;
            for (int q = 0; q < 8; q++) {
                int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], o = nj * N + ni;
                if (ni < 0 || nj < 0 || ni >= N || nj >= N || seen[o]) continue;
                seen[o] = true;
                if ((float) ground(ox + ni * CELL, oz + nj * CELL) > 0) continue;
                queue[tail++] = o;
                if (tail >= LEAST_SEA) return false;
            }
        }
        return true;
    }

    /** Blocks of sediment that stay at a mouth with this exposure. */
    double volume(List<ContinentalPlan.Segment> segs, ContinentalPlan.Segment mouth, double exposure) {
        return mouth.flow() * ContinentalPlan.CELL * ContinentalPlan.CELL * YIELD * carried(segs, mouth) * (1 - Grid.smoothstep(CALM, STORMY, exposure));
    }

    double ground(double x, double z) {
        return Terrain.heightAt(wn, wn.settings, x, z, 0);
    }

    double exposure(double x, double z) {
        int r = Coast.REACH, n = 2 * r + 1;
        float[] h = new float[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) if ((i - r) * (i - r) + (j - r) * (j - r) <= r * r) h[j * n + i] = (float) ground(x + (i - r) * 256, z + (j - r) * 256);
        return Coast.exposure(h, n, r, r);
    }

    /** What the river carries for its size: more from high ground and soft rock (about 0.3 to 1.5). */
    private double carried(List<ContinentalPlan.Segment> segs, ContinentalPlan.Segment mouth) {
        byte[] into = new byte[segs.size()]; // 1: flows to this mouth, 2: not
        into[mouth.id()] = 1;
        RockField rf = RockField.ENABLED ? new RockField(wn) : null;
        double top = 0, soft = 0, all = 0;
        int[] way = new int[segs.size()];
        for (ContinentalPlan.Segment s : segs) {
            int k = 0, q = s.id();
            while (q >= 0 && into[q] == 0) { way[k++] = q; q = segs.get(q).next(); }
            byte is = q >= 0 && into[q] == 1 ? (byte) 1 : 2;
            while (k > 0) into[way[--k]] = is;
            if (is != 1) continue;
            top = Math.max(top, s.ha());
            double w = Math.sqrt(s.flow()) * (0.5 + Math.max(0, s.ha() - s.hb()));
            all += w;
            if (rf == null) { soft += w; continue; }
            rf.column((int) s.ax(), (int) s.az());
            soft += w / rf.hardness(s.ha());
        }
        return Grid.clamp(top / 300, 0.4, 1.2) * Grid.clamp(all > 0 ? soft / all : 1, 0.6, 1.4);
    }

    private static double hash(int a, int b, int c) {
        return (Simplex.mix(a * 73856093L ^ b * 19349663L * 31 ^ c * 83492791L * 131) >>> 40) / (double) (1 << 24);
    }

    /** Lets the river at the end of {@code s} drop {@code volume} blocks of sediment; null if that makes no delta. */
    static Delta grow(Rivers.Ground ground, Simplex noise, ContinentalPlan.Segment s, List<ContinentalPlan.Segment> ends, double exposure, double volume) {
        Delta d = new Delta(s.bx(), s.bz(), s.flow(), exposure, volume);
        float[] h = d.height, base = new float[N * N];
        Helpers.rows(N, j -> {
            for (int i = 0, c = j * N; i < N; i++, c++) base[c] = h[c] = (float) ground.at(d.ox + i * CELL, d.oz + j * CELL);
        });
        int head = HALF * N + HALF;
        boolean[] own = ownSea(base, head);
        if (own == null) return null;
        double hw = s.channelHalfWidth(), dx = s.bx() - s.ax(), dz = s.bz() - s.az(), dl = Math.max(1, Math.hypot(dx, dz));
        double[] forward = {dx / dl, dz / dl};
        float[] worn = new float[N * N]; // how much of a channel a cell still is
        List<Integer> lobes = new ArrayList<>();
        double[] ragged = new double[N * N], ahead = new double[N * N]; // the same for every flood
        Arrays.fill(ragged, Double.NaN);
        for (int c = 0; c < ahead.length; c++) {
            double ox = c % N - HALF, oz = c / N - HALF, l = Math.hypot(ox, oz);
            ahead[c] = l > 0 ? 1.6 - 0.6 * (ox * forward[0] + oz * forward[1]) / l : 1;
        }
        Drainage.MinHeap heap = new Drainage.MinHeap(N * N * 8 + 8);
        double lobe = 60 + hw + Math.cbrt(volume) * 0.15;
        for (int f = 0; f < FLOODS; f++) {
            int[] from = new int[N * N];
            int end = way(heap, h, own, worn, head, ahead, f, from, null, true);
            if (end < 0) break;
            int ei = end % N, ej = end / N;
            if (Math.max(Math.abs(ei - HALF), Math.abs(ej - HALF)) > HALF - 6) break; // as far as the grid goes
            drop(h, own, noise, ragged, d, ei, ej, lobe * (0.75 + 0.5 * hash(f, 7, head)), volume / FLOODS);
            for (int c = 0; c < worn.length; c++) worn[c] *= 0.93f;
            for (int c = end; c != head && c >= 0; c = from[c]) {
                worn[c] = 1;
                if (base[c] <= 0 && h[c] > 0 && h[c] < 1.75) h[c] += 0.04f; // a little stays beside the channel
            }
            lobes.add(end);
        }
        // Shoals right at the water line broke up into ponds and islets: they end up as land or as shallow sea.
        for (int c = 0; c < h.length; c++) if (own[c] && h[c] > base[c] + 0.3 && h[c] > -1.8 && h[c] < 0.4) h[c] = h[c] > -0.8 ? 0.4f : -1.8f;
        boolean[] sea = openSea(h);
        int cells = 0, left = 0;
        for (int c = 0; c < h.length; c++) {
            if (own[c] && sea[c]) left++;
            if (h[c] <= 0 && !sea[c] && own[c]) h[c] = 0.6f; // a lagoon cut off from the sea silts up
            d.thick[c] = h[c] - base[c];
            if (h[c] > 0 && base[c] <= 0) cells++;
        }
        // The new land joins the old coast: waves have worn that back in the regions, which left a moat along it.
        boolean[] coast = new boolean[N * N], pond = ponds(base, own);
        for (int c = 0; c < h.length; c++) {
            if (own[c] || base[c] <= 0 && !pond[c]) continue; // not another sea behind a spit
            int i = c % N, j = c / N;
            for (int j2 = Math.max(0, j - JOIN); j2 <= Math.min(N - 1, j + JOIN); j2++)
                for (int i2 = Math.max(0, i - JOIN); i2 <= Math.min(N - 1, i + JOIN); i2++) coast[c] |= own[j2 * N + i2] && h[j2 * N + i2] > 0.3;
        }
        for (int c = 0; c < h.length; c++) if (coast[c]) { h[c] = Math.min(Math.max(h[c], 0.6f), 1.2f); d.thick[c] = 1.5f; }
        d.land = (double) cells * CELL * CELL;
        if (d.land < LEAST_LAND || left < SEA_LEFT) return null;

        // The branches run to the youngest lobes, all on one tree of cheapest ways, so none crosses another.
        int want = (int) Grid.clamp(2 + d.land / 400_000, 2, 7);
        int[] tree = new int[N * N];
        way(heap, h, own, worn, head, ahead, FLOODS, tree, null, false);
        List<Integer> mouths = new ArrayList<>();
        // Whether the last lobes lie just far enough apart is chance: a big delta doesn't fail on that, its mouths then lie closer (G1.9.15.3.1).
        for (int gap = MOUTH_GAP; gap >= LEAST_GAP && mouths.size() < 2; gap--) {
            mouths.clear();
            for (int k = lobes.size() - 1; k >= 0 && mouths.size() < want; k--) {
                int m = nearestSea(h, sea, tree, lobes.get(k));
                boolean apart = m >= 0;
                for (int o : mouths) apart &= Math.hypot(m % N - o % N, m / N - o / N) >= gap;
                if (apart) mouths.add(m);
            }
        }
        if (mouths.size() < 2) return null;
        d.mouths = mouths.size();
        double[] load = new double[N * N];
        double sum = 0;
        for (int k = 0; k < mouths.size(); k++) sum += share(k);
        for (int k = 0; k < mouths.size(); k++)
            for (int c = mouths.get(k); c >= 0; c = c == head ? -1 : tree[c]) load[c] += share(k) / sum;
        for (int m : mouths) d.branches.add(branch(d, noise, tree, head, m, load, s, hw));
        // Smaller rivers whose mouths now lie in the new land go on through it to the sea.
        for (ContinentalPlan.Segment o : ends) {
            if (o == s) continue;
            int i = (int) Math.round((o.bx() - d.ox) / CELL), j = (int) Math.round((o.bz() - d.oz) / CELL);
            if (i < 2 || j < 2 || i > N - 3 || j > N - 3 || d.thick[j * N + i] < 0.3 || !own[j * N + i]) continue;
            int start = j * N + i;
            int[] t = new int[N * N];
            int m = way(heap, h, own, worn, start, null, FLOODS, t, sea, false);
            if (m < 0) continue;
            double[] full = new double[N * N];
            Arrays.fill(full, 1);
            d.branches.add(branch(d, noise, t, start, m, full, o, o.channelHalfWidth()));
        }
        d.index();
        return d;
    }

    private static double share(int k) {
        return k == 0 ? 1.6 : 1 / (1 + 0.3 * k);
    }

    /**
     * Cheapest ways from a cell over the river's own sea and what it has laid down there: {@code from} gets the cell before each (-1 none). Returns the first cell reached that is open
     * water (or in {@code sea} and deep enough); with neither asked for ({@code stop} false, no sea) it covers the whole grid.
     */
    private static int way(Drainage.MinHeap heap, float[] h, boolean[] own, float[] worn, int start, double[] ahead, int flood, int[] from, boolean[] sea, boolean stop) {
        float[] cost = new float[N * N];
        Arrays.fill(cost, Float.MAX_VALUE);
        Arrays.fill(from, -1);
        heap.clear();
        cost[start] = 0;
        heap.push(0, start);
        boolean[] done = new boolean[N * N];
        while (!heap.isEmpty()) {
            int c = heap.pop();
            if (done[c]) continue;
            done[c] = true;
            if (stop && h[c] < -0.6 || sea != null && sea[c] && h[c] < -2.5) return c;
            int i = c % N, j = c / N;
            for (int q = 0; q < 8; q++) {
                int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], o = nj * N + ni;
                if (ni < 1 || nj < 1 || ni > N - 2 || nj > N - 2 || done[o] || !own[o]) continue;
                double step = (0.5 + hash(ni, nj, flood)) * (1 + 0.5 * Math.max(0, h[o])) * (1 - 0.6 * worn[o]);
                if (ahead != null) step *= ahead[o];
                float nc = (float) (cost[c] + step * STEP[q]);
                if (nc < cost[o]) { cost[o] = nc; from[o] = c; heap.push(nc, o); }
            }
        }
        return -1;
    }

    /** One flood's sediment: a flat lobe with a gentle front, built up as far as the volume goes. */
    private static void drop(float[] h, boolean[] own, Simplex noise, double[] ragged, Delta d, int ei, int ej, double lobe, double volume) {
        int r = LOBE;
        double need = 0;
        float[] add = new float[(2 * r + 1) * (2 * r + 1)];
        for (int dj = -r; dj <= r; dj++) for (int di = -r; di <= r; di++) {
            int i = ei + di, j = ej + dj;
            if (i < 0 || j < 0 || i >= N || j >= N || !own[j * N + i]) continue;
            int c = j * N + i;
            if (Double.isNaN(ragged[c])) ragged[c] = 1 + 0.35 * noise.noise((d.ox + i * CELL) / 330 + 60, (d.oz + j * CELL) / 330 - 60);
            double dist = FAR[Math.abs(dj) * (LOBE + 1) + Math.abs(di)] * ragged[c];
            double up = TOP - Math.max(0, dist - lobe) * FRONT - h[j * N + i];
            if (up <= 0) continue;
            // Fades out toward the grid's edge, or the fan would end in a straight step on the sea floor.
            up *= Grid.smoothstep(0, 12, Math.min(Math.min(i, N - 1 - i), Math.min(j, N - 1 - j)));
            if (up <= 0) continue;
            add[(dj + r) * (2 * r + 1) + di + r] = (float) up;
            need += up * CELL * CELL;
        }
        if (need <= 0) return;
        float f = (float) Math.min(1, volume / need);
        for (int dj = -r; dj <= r; dj++) for (int di = -r; di <= r; di++) {
            float up = add[(dj + r) * (2 * r + 1) + di + r];
            if (up > 0) h[(ej + dj) * N + ei + di] += f * up;
        }
    }

    /** The sea the river runs into; null if it is only a pond. */
    private static boolean[] ownSea(float[] base, int head) {
        boolean[] own = new boolean[N * N];
        int[] queue = new int[N * N];
        int at = 0, tail = 0;
        own[head] = true;
        queue[tail++] = head;
        while (at < tail) {
            int c = queue[at++], i = c % N, j = c / N;
            for (int q = 0; q < 8; q++) {
                int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], o = nj * N + ni;
                if (ni < 0 || nj < 0 || ni >= N || nj >= N || own[o] || base[o] > 0) continue;
                own[o] = true;
                queue[tail++] = o;
            }
        }
        return tail < LEAST_SEA ? null : own;
    }

    /** Water of under {@link #POND} cells that isn't the river's own sea: left open in the new land, a stream took it for the sea and ended there. */
    private static boolean[] ponds(float[] base, boolean[] own) {
        boolean[] seen = own.clone(), pond = new boolean[N * N];
        int[] queue = new int[N * N];
        for (int s = 0; s < base.length; s++) {
            if (seen[s] || base[s] > 0) continue;
            int at = 0, tail = 0;
            boolean edge = false;
            seen[s] = true;
            queue[tail++] = s;
            while (at < tail) {
                int c = queue[at++], i = c % N, j = c / N;
                edge |= i == 0 || j == 0 || i == N - 1 || j == N - 1;
                for (int q = 0; q < 8; q++) {
                    int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], o = nj * N + ni;
                    if (ni < 0 || nj < 0 || ni >= N || nj >= N || seen[o] || base[o] > 0) continue;
                    seen[o] = true;
                    queue[tail++] = o;
                }
            }
            if (!edge && tail < POND) for (int k = 0; k < tail; k++) pond[queue[k]] = true;
        }
        return pond;
    }

    /** Cells at or under sea level joined to the edge of the grid. */
    private static boolean[] openSea(float[] h) {
        boolean[] sea = new boolean[N * N];
        int[] queue = new int[N * N];
        int head = 0, tail = 0;
        for (int c = 0; c < h.length; c++) {
            int i = c % N, j = c / N;
            if ((i == 0 || j == 0 || i == N - 1 || j == N - 1) && h[c] <= 0) { sea[c] = true; queue[tail++] = c; }
        }
        while (head < tail) {
            int c = queue[head++], i = c % N, j = c / N;
            for (int q = 0; q < 4; q++) {
                int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], o = nj * N + ni;
                if (ni < 0 || nj < 0 || ni >= N || nj >= N || sea[o] || h[o] > 0) continue;
                sea[o] = true;
                queue[tail++] = o;
            }
        }
        return sea;
    }

    /** The open, deep enough sea cell nearest to a lobe that the ways reach; -1: none close by. */
    private static int nearestSea(float[] h, boolean[] sea, int[] tree, int lobe) {
        int best = -1, r = 14;
        double bd = Double.MAX_VALUE;
        for (int dj = -r; dj <= r; dj++) for (int di = -r; di <= r; di++) {
            int i = lobe % N + di, j = lobe / N + dj, c = j * N + i;
            if (i < 2 || j < 2 || i > N - 3 || j > N - 3 || !sea[c] || h[c] > -2.5 || tree[c] < 0) continue;
            double dd = di * di + dj * dj;
            if (dd < bd) { bd = dd; best = c; }
        }
        return best;
    }

    /** The drawn channel from a river's own end to a mouth: cell centres, rounded off, with the rivers' own meander. */
    private static Branch branch(Delta d, Simplex noise, int[] tree, int start, int mouth, double[] load, ContinentalPlan.Segment s, double hw) {
        List<double[]> p = new ArrayList<>();
        for (int c = mouth; c != start && c >= 0; c = tree[c]) p.add(0, new double[]{d.ox + c % N * CELL, d.oz + c / N * CELL, Math.max(8, hw * Math.sqrt(load[c]))});
        int k = ContinentalPlan.PIECES;
        p.add(0, new double[]{s.path()[2 * k], s.path()[2 * k + 1], hw});
        for (int pass = 0; pass < 3; pass++) {
            List<double[]> o = new ArrayList<>();
            o.add(p.get(0));
            for (int q = 0; q + 1 < p.size(); q++) {
                double[] a = p.get(q), b = p.get(q + 1);
                for (double t : new double[]{0.25, 0.75}) o.add(new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t});
            }
            o.add(p.get(p.size() - 1));
            p = o;
        }
        // The plan river's own last stretch comes first: it crosses the new land too.
        // The same bends at the same place for every branch, so shared stretches stay together.
        // They end before the mouth: bent aside there it could run up on the land beside it.
        double[] end = p.get(p.size() - 1).clone();
        for (int q = 1; q < p.size(); q++) {
            double[] a = p.get(q);
            double in = Grid.smoothstep(0, 200, Math.hypot(a[0] - p.get(0)[0], a[1] - p.get(0)[1])) * Grid.smoothstep(0, 200, Math.hypot(a[0] - end[0], a[1] - end[1])), x = a[0], z = a[1];
            a[0] += in * (BEND * noise.noise(x / 240 + 31, z / 240) + BEND / 4 * noise.noise(x / 80, z / 80 + 77));
            a[1] += in * (BEND * noise.noise(x / 240, z / 240 - 53) + BEND / 4 * noise.noise(x / 80 - 19, z / 80));
        }
        // From where it stands at sea level: further up the river network draws it, at its own level.
        int first = 0;
        for (int q = 0; q <= k; q++) if (s.waterLevelAt(q) >= 1) first = Math.min(k, q + 1);
        int own = k + 1 - first, n = own + p.size() - 1;
        double[] path = new double[2 * n], w = new double[n];
        for (int q = 0; q < own; q++) { path[2 * q] = s.path()[2 * (first + q)]; path[2 * q + 1] = s.path()[2 * (first + q) + 1]; w[q] = Math.min(hw, s.halfWidth()[first + q]); }
        for (int q = 1; q < p.size(); q++) { path[2 * (own + q - 1)] = p.get(q)[0]; path[2 * (own + q - 1) + 1] = p.get(q)[1]; w[own + q - 1] = p.get(q)[2]; }
        return new Branch(path, w);
    }

    /** Raises the sea floor and cuts the branches in a region, before its drainage is worked out; marks the delta's cells (1 land, 2 branch, 3 sandy outer rim). */
    static void apply(RegionMaps m, WorldNoise wn) {
        double ext = (double) m.n * m.cellSize;
        List<Delta> all = wn.deltas.near(m.originX, m.originZ, m.originX + ext, m.originZ + ext);
        if (all.isEmpty()) return;
        byte[] mark = new byte[m.n * m.n];
        double cs = m.cellSize;
        for (int c = 0; c < mark.length; c++) {
            double x = m.originX + (c % m.n + 0.5) * cs, z = m.originZ + (c / m.n + 0.5) * cs;
            for (Delta d : all) {
                double t = d.at(d.thick, x, z), top = Math.min(HIGHEST, d.at(d.height, x, z));
                if (t <= 0.05 || top <= m.height[c]) continue;
                m.height[c] += (float) ((top - m.height[c]) * Grid.smoothstep(0, 1, t));
                if (m.height[c] > 0) mark[c] = 1;
            }
        }
        for (Delta d : all) for (Branch b : d.branches) for (int k = 0; k + 1 < b.halfWidth.length; k++) {
            double ax = b.path[2 * k], az = b.path[2 * k + 1], bx = b.path[2 * k + 2] - ax, bz = b.path[2 * k + 3] - az;
            int steps = 1 + (int) (Math.hypot(bx, bz) / 8);
            for (int q = 0; q <= steps; q++) {
                double x = ax + bx * q / steps, z = az + bz * q / steps, w = b.halfWidth[k];
                int r = (int) Math.ceil(w / cs), ci = (int) Math.floor((x - m.originX) / cs), cj = (int) Math.floor((z - m.originZ) / cs);
                for (int j = Math.max(0, cj - r); j <= Math.min(m.n - 1, cj + r); j++) for (int i = Math.max(0, ci - r); i <= Math.min(m.n - 1, ci + r); i++) {
                    int c = j * m.n + i;
                    boolean on = i == ci && j == cj || Math.hypot(m.originX + (i + 0.5) * cs - x, m.originZ + (j + 0.5) * cs - z) < w;
                    if (!on || mark[c] == 0) continue; // only in the new land: the old coast keeps its river
                    m.height[c] = Math.min(m.height[c], -2);
                    mark[c] = 2;
                }
            }
        }
        for (int c = 0; c < mark.length; c++) { // waves wash the mud out of the rim where the sea is open
            if (mark[c] != 1) continue;
            int i = c % m.n, j = c / m.n;
            if (i == 0 || j == 0 || i == m.n - 1 || j == m.n - 1) continue;
            boolean rim = false;
            for (int q = 0; q < 8; q++) {
                int o = c + Grid.DZ8[q] * m.n + Grid.DX8[q];
                rim |= m.height[o] <= 0 && mark[o] != 2;
            }
            if (rim && Coast.exposure(m.height, m.n, i, j) > 0.4) mark[c] = 3;
        }
        m.delta = mark;
    }

    /** A hollow behind a delta silts up if it is at most this many cells and its water would stand at most this deep. */
    static final int SILT_CELLS = 64;
    static final double SILT_DEPTH = 6;

    /**
     * A small hollow the new land shut in silts up with the delta (G1.9.15.3.2): a low valley behind the old coast, at sea level before, stood
     * as a lake up to its rim (seed 777 (59000,44400)). {@code filled}: the ground with every hollow filled to its rim ({@link Drainage}).
     * {@code river}: cells of plan rivers (0 or more) or null; hollows with one stay.
     */
    static void silt(float[] h, float[] filled, byte[] mark, int[] river, int n) {
        boolean[] seen = new boolean[h.length];
        int[] cells = new int[h.length];
        for (int s = 0; s < h.length; s++) {
            if (mark[s] != 1 || seen[s] || filled[s] - h[s] < 0.3) continue;
            int at = 0, tail = 0;
            boolean stays = false;
            seen[s] = true;
            cells[tail++] = s;
            while (at < tail) {
                int c = cells[at++], i = c % n, j = c / n;
                stays |= filled[c] - h[c] > SILT_DEPTH || h[c] <= 0 || river != null && river[c] >= 0 || i == 0 || j == 0 || i == n - 1 || j == n - 1;
                for (int q = 0; q < 8; q++) {
                    int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], o = nj * n + ni;
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n || seen[o] || filled[o] - h[o] < 0.3) continue; // flat land counts as filled by hundredths
                    seen[o] = true;
                    cells[tail++] = o;
                }
            }
            if (stays || tail > SILT_CELLS) continue;
            for (int k = 0; k < tail; k++) {
                h[cells[k]] = filled[cells[k]];
                if (mark[cells[k]] == 0) mark[cells[k]] = 1;
            }
        }
    }

    /** The ground at one block: branches cut below the sea, low banks beside them, no ponds in the new land. {@code low} and {@code fine} (-1..1) make the edge ragged. */
    public static double shape(List<Delta> all, double x, double z, double h, double low, double fine) {
        double out = Double.MAX_VALUE, in = 1, half = 1, land = Double.NEGATIVE_INFINITY, thick = 0;
        for (Delta d : all) {
            if (Math.abs(x - d.x) > REACH || Math.abs(z - d.z) > REACH) continue;
            double t0 = d.at(d.thick, x, z);
            if (t0 < 0.3) continue;
            thick = Math.max(thick, t0);
            land = Math.max(land, d.at(d.height, x, z));
            for (double[] p : d.pieces(x, z)) {
                double dx = p[3] - p[0], dz = p[4] - p[1], l2 = dx * dx + dz * dz;
                double t = l2 > 0 ? Grid.clamp(((x - p[0]) * dx + (z - p[1]) * dz) / l2, 0, 1) : 0;
                double w = p[2] + (p[5] - p[2]) * t;
                w = w + Math.min(0.25 * w, 8) * low + fine;
                double dist = Math.hypot(p[0] + dx * t - x, p[1] + dz * t - z);
                if (dist - w < out) { out = dist - w; in = dist / w; half = w; }
            }
        }
        if (out < 0) return cut(h, -1.2 - Grid.clamp(half * 0.14, 2, 6) * (1 - in * in));
        // One ragged shoreline: fine detail on ground this flat left a fringe of islets and ponds.
        double shore = land + 0.6 * low + 0.25 * fine;
        if (shore > -0.9) return Math.max(h, Math.min(Math.max(land, -0.9), -0.7 + Math.min(out, BANK) * 0.06));
        return thick > 1 && land > -6 ? cut(h, -1.2) : h;
    }

    /** Low ground is cut down to {@code to}; the higher it stands, the less: a hill cut to the sea was a wall of up to 30 blocks. */
    private static double cut(double h, double to) {
        return h <= to ? h : to + (h - to) * Grid.smoothstep(2, 12, h);
    }
}
