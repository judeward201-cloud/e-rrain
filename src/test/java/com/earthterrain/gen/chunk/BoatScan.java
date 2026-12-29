package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.ContinentalPlan;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;

/**
 * Can a boat follow the main rivers from the sea to their heads (G1.9.15.2.4)? Follows each plan river up from its mouth on the
 * columns chunk filling draws, along the way with the fewest obstacles, and prints what is in the way with coordinates:
 * 1-block water steps, which our boats climb (G1.9.15.2.3), and what they can't pass: falls (2 or more at once), steep water (three steps right
 * behind each other), places under 2 blocks wide, dry gaps.
 * A boat is 1.375 wide, so it is a square of 2x2 water columns here; its level is the highest of the four (as in {@code Boat.checkInWater}).
 * gradlew runBoatScan --args="--seed 42 [--tile 0,0] [--rivers 4] [--regions DIR] [--list] [--threads 8] [--split 2000 (blocks per thread; 0: each river in one go)] [--near x,z ...]"
 */
public final class BoatScan {
    /** GIANT: a giant fall of the plan (G1.9.15.2.5), which has a path round it, so it doesn't end a boat's way. */
    enum Kind { STEP, STEEP, FALL, NARROW, DRY, GIANT }

    /** One obstacle: blocks up the river from the sea, where, what, and how high the water step is (or how long the narrow, dry or steep stretch). */
    record Stop(double up, int x, int z, Kind kind, int size) {}

    /**
     * One river. {@code steps} counts 1-block steps, {@code rapids} the groups of them less than {@link #RAPID} blocks apart. {@code vanilla} is how
     * far a boat gets that climbs nothing, {@code climbing} one that climbs 1-block steps, {@code flat} the longest water without
     * any obstacle and {@code typical} the flat stretch an average block of the river lies in.
     */
    record Result(double length, double reached, int mouthX, int mouthZ, int headX, int headZ, int headTop, List<Stop> stops,
                  int steps, int rapids, double vanilla, double climbing, double flat, double typical) {
        long count(Kind k) { return stops.stream().filter(s -> s.kind == k).count(); }
    }

    /** Steps closer together than this along the river are one rapid. */
    static final double RAPID = 48;
    /** The boat stays within this many blocks of the river's planned path. */
    static final int CORRIDOR = 144;
    private static final int STEP_COST = 1, FALL_COST = 10, GAP_COST = 100;
    private static final int T = 16, UNSEEN = Integer.MAX_VALUE;
    static final int DRY = Integer.MIN_VALUE;
    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};

    private static final class Tile {
        final int[] top = new int[T * T], cost = new int[T * T];
        final byte[] from = new byte[T * T];
        final boolean[] done = new boolean[T * T];
        double up, off;
    }

    /** The main stem of a river, sea first: x, z and blocks from the sea. */
    record Stem(double[] x, double[] z, double[] up) {
        double length() { return up[up.length - 1]; }

        /** The stretch from {@code a} to {@code b} blocks up the river (its {@code up} still counts from the sea). */
        Stem part(double a, double b) {
            int i = 0, j = up.length;
            while (up[i] < a) i++;
            while (up[j - 1] > b) j--;
            return new Stem(Arrays.copyOfRange(x, i, j), Arrays.copyOfRange(z, i, j), Arrays.copyOfRange(up, i, j));
        }

        /** Only the lowest {@code blocks} of the river. */
        Stem lowest(double blocks) {
            int n = 0;
            while (n < up.length && up[n] <= blocks) n++;
            return new Stem(Arrays.copyOf(x, n), Arrays.copyOf(z, n), Arrays.copyOf(up, n));
        }
    }

    private final ColumnSampler cs;
    private final Stem stem;
    private final Map<Long, Tile> tiles = new HashMap<>();
    private final Map<Long, double[]> near = new HashMap<>();
    private final ColumnSampler.Column col = new ColumnSampler.Column();

    private BoatScan(ColumnSampler cs, Stem stem) {
        this.cs = cs;
        this.stem = stem;
        int r = CORRIDOR / T + 1;
        for (int i = 0; i < stem.x.length; i++) {
            int ti = Math.floorDiv((int) Math.floor(stem.x[i]), T), tj = Math.floorDiv((int) Math.floor(stem.z[i]), T);
            for (int j = tj - r; j <= tj + r; j++) for (int k = ti - r; k <= ti + r; k++) {
                double d = Math.hypot((k + 0.5) * T - stem.x[i], (j + 0.5) * T - stem.z[i]);
                if (d > CORRIDOR) continue;
                double[] had = near.get(key(k, j));
                if (had == null || d < had[0]) near.put(key(k, j), new double[]{d, stem.up[i]});
            }
        }
    }

    private static long key(int a, int b) { return ((long) a << 32) ^ (b & 0xFFFFFFFFL); }

    /** The tile of a column, sampled when first asked for; null outside the corridor. */
    private Tile tile(int x, int z) {
        int ti = Math.floorDiv(x, T), tj = Math.floorDiv(z, T);
        long k = key(ti, tj);
        Tile t = tiles.get(k);
        if (t != null) return t;
        double[] n = near.get(k);
        if (n == null) return null;
        t = new Tile();
        t.off = n[0];
        t.up = n[1];
        Arrays.fill(t.cost, UNSEEN);
        int x0 = ti * T, z0 = tj * T;
        cs.prepareRivers(x0, z0, x0 + T - 1, z0 + T - 1);
        for (int j = 0; j < T; j++) for (int i = 0; i < T; i++) {
            cs.sample(x0 + i, z0 + j, col);
            t.top[j * T + i] = col.waterTop > col.surfaceY ? col.waterTop : DRY;
        }
        tiles.put(k, t);
        return t;
    }

    private static int at(int x, int z) { return Math.floorMod(z, T) * T + Math.floorMod(x, T); }

    private int top(int x, int z) {
        Tile t = tile(x, z);
        return t == null ? DRY : t.top[at(x, z)];
    }

    private int wet(int x, int z) {
        int n = 0;
        for (int q = 0; q < 4; q++) if (top(x + (q & 1), z + (q >> 1)) != DRY) n++;
        return n;
    }

    /** Water level of a boat whose lowest corner is at (x, z), or DRY if it doesn't fit. */
    private int level(int x, int z) {
        int best = DRY;
        for (int q = 0; q < 4; q++) {
            int t = top(x + (q & 1), z + (q >> 1));
            if (t == DRY) return DRY;
            best = Math.max(best, t);
        }
        return best;
    }

    /** A fall never costs more than one block of dry ground: else the way up a giant fall went over its rim ("narrow") instead of up its face. */
    static int cost(int a, int b) {
        if (b == DRY) return GAP_COST;
        if (a == DRY || b <= a) return 0;
        return b - a == 1 ? STEP_COST : Math.min(GAP_COST, FALL_COST * (b - a));
    }

    Result run() {
        // Start on sea-level water nearest to the river's end.
        int sx = 0, sz = 0;
        double bd = Double.MAX_VALUE;
        int ex = (int) Math.floor(stem.x[0]), ez = (int) Math.floor(stem.z[0]);
        for (int z = ez - 96; z <= ez + 96; z++) for (int x = ex - 96; x <= ex + 96; x++) {
            double d = Math.hypot(x - ex, z - ez);
            if (d < bd && (stem.up[0] > 0 ? level(x, z) != DRY : level(x, z) == ColumnSampler.SEA_TOP)) { bd = d; sx = x; sz = z; }
        }
        if (bd == Double.MAX_VALUE) return null;
        TreeMap<Integer, ArrayDeque<long[]>> open = new TreeMap<>();
        tile(sx, sz).cost[at(sx, sz)] = 0;
        tile(sx, sz).from[at(sx, sz)] = -1;
        open.computeIfAbsent(0, q -> new ArrayDeque<>()).add(new long[]{sx, sz});
        double reached = -1;
        int hx = sx, hz = sz;
        while (!open.isEmpty()) {
            var first = open.firstEntry();
            long[] p = first.getValue().poll();
            if (p == null) { open.pollFirstEntry(); continue; }
            int x = (int) p[0], z = (int) p[1], c = first.getKey(), i = at(x, z);
            Tile t = tile(x, z);
            if (t.done[i]) continue;
            t.done[i] = true;
            int lv = level(x, z);
            if (lv != DRY && t.off < 64 && t.up > reached) {
                reached = t.up; hx = x; hz = z;
                if (reached >= stem.length() - 2 * T) break;
            }
            for (int q = 0; q < 4; q++) {
                int nx = x + DX[q], nz = z + DZ[q];
                Tile o = tile(nx, nz);
                if (o == null || o.done[at(nx, nz)]) continue;
                int nc = c + cost(lv, level(nx, nz));
                if (nc >= o.cost[at(nx, nz)]) continue;
                o.cost[at(nx, nz)] = nc;
                o.from[at(nx, nz)] = (byte) q;
                open.computeIfAbsent(nc, k -> new ArrayDeque<>()).add(new long[]{nx, nz});
            }
        }
        List<Stop> stops = new ArrayList<>();
        int headTop = level(hx, hz);
        List<Integer> moves = new ArrayList<>(); // per stop: how many moves from the head
        for (int x = hx, z = hz, n = 0; ; n++) {
            Tile t = tile(x, z);
            int q = t.from[at(x, z)];
            if (q < 0) break;
            int px = x - DX[q], pz = z - DZ[q], a = level(px, pz), b = level(x, z);
            if (b == DRY) stops.add(new Stop(t.up, x, z, wet(x, z) > 0 ? Kind.NARROW : Kind.DRY, 1));
            else if (a != DRY && b > a) stops.add(new Stop(t.up, x, z, b - a == 1 ? Kind.STEP : giant(x, z, b - a) ? Kind.GIANT : Kind.FALL, b - a));
            while (moves.size() < stops.size()) moves.add(n);
            x = px; z = pz;
        }
        Collections.reverse(stops);
        Collections.reverse(moves);
        return summary(stem.length(), reached, sx, sz, hx, hz, headTop, join(stops, moves));
    }

    private boolean giant(int x, int z, int step) {
        if (step < com.earthterrain.gen.core.GiantFalls.LEAST - 6) return false;
        int size = ContinentalPlan.TILE_BLOCKS;
        for (var f : GiantFallCheck.faces(cs.rm.noise().plan(Math.floorDiv(x, size), Math.floorDiv(z, size)))) if (Math.hypot(x - f.x(), z - f.z()) < 2 * f.halfWidth() + 40) return true;
        return false;
    }

    /** Narrow or dry blocks in a row become one stop, and so do three or more steps with a single move between them: they stop a boat like a fall. */
    static List<Stop> join(List<Stop> stops, List<Integer> moves) {
        List<Stop> out = new ArrayList<>();
        for (int i = 0; i < stops.size(); ) {
            Stop s = stops.get(i);
            boolean gap = s.kind == Kind.NARROW || s.kind == Kind.DRY;
            int j = i + 1;
            for (; j < stops.size() && Math.abs(moves.get(j) - moves.get(j - 1)) <= 1; j++) {
                Kind k = stops.get(j).kind;
                if (gap ? k != Kind.NARROW && k != Kind.DRY : s.kind != Kind.STEP || k != Kind.STEP) break;
            }
            int n = j - i;
            if (gap) out.add(new Stop(s.up, s.x, s.z, stops.subList(i, j).stream().anyMatch(q -> q.kind == Kind.DRY) ? Kind.DRY : Kind.NARROW, n));
            else if (s.kind == Kind.STEP && n >= 3) out.add(new Stop(s.up, s.x, s.z, Kind.STEEP, n));
            else out.addAll(stops.subList(i, j));
            i = j;
        }
        return out;
    }

    static Result summary(double length, double reached, int sx, int sz, int hx, int hz, int headTop, List<Stop> stops) {
        double vanilla = reached, climbing = reached, flat = 0, squares = 0, last = 0, lastStep = Double.NEGATIVE_INFINITY;
        int steps = 0, rapids = 0;
        for (Stop s : stops) {
            vanilla = Math.min(vanilla, s.up);
            if (s.kind != Kind.STEP && s.kind != Kind.GIANT) climbing = Math.min(climbing, s.up);
            else if (s.kind == Kind.STEP) {
                steps++;
                if (Math.abs(s.up - lastStep) > RAPID) rapids++;
                lastStep = s.up;
            }
            double f = Math.max(0, s.up - last);
            flat = Math.max(flat, f);
            squares += f * f;
            last = Math.max(last, s.up);
        }
        double f = Math.max(0, reached - last);
        return new Result(length, reached, sx, sz, hx, hz, headTop, stops, steps, rapids, vanilla, climbing, Math.max(flat, f), reached > 0 ? (squares + f * f) / reached : 0);
    }

    /** The main stems of a plan tile's rivers that reach the sea, longest first: from the mouth always up the branch with the most water. */
    static List<Stem> stems(ContinentalPlan p, java.util.function.Predicate<ContinentalPlan.Segment> atSea) {
        List<ContinentalPlan.Segment> segs = p.segments;
        int[] up = new int[segs.size()];
        Arrays.fill(up, -1);
        for (int e = 0; e < up.length; e++) {
            int n = segs.get(e).next();
            if (n >= 0 && (up[n] < 0 || segs.get(e).flow() > segs.get(up[n]).flow())) up[n] = e;
        }
        List<Stem> out = new ArrayList<>();
        for (int e = 0; e < up.length; e++) {
            if (segs.get(e).next() >= 0 || !atSea.test(segs.get(e))) continue;
            List<double[]> pts = new ArrayList<>();
            double l = 0;
            for (int s = e; s >= 0; s = up[s]) {
                double[] q = segs.get(s).path();
                for (int k = ContinentalPlan.PIECES; k >= (up[s] >= 0 ? 1 : 0); k--) {
                    if (!pts.isEmpty()) l += Math.hypot(q[2 * k] - pts.getLast()[0], q[2 * k + 1] - pts.getLast()[1]);
                    pts.add(new double[]{q[2 * k], q[2 * k + 1], l});
                }
            }
            out.add(new Stem(pts.stream().mapToDouble(a -> a[0]).toArray(), pts.stream().mapToDouble(a -> a[1]).toArray(), pts.stream().mapToDouble(a -> a[2]).toArray()));
        }
        out.sort((a, b) -> Double.compare(b.length(), a.length()));
        return out;
    }

    /**
     * As one scan, but the river cut into stretches of this many blocks, each on its own thread: minutes instead of a quarter of an hour.
     * They overlap by {@link #OVERLAP}; a stop in an overlap counts once. A boat takes the best way inside each stretch.
     */
    static Result scan(com.earthterrain.gen.core.RegionSource src, Stem s, double piece, java.util.concurrent.Executor pool) {
        record Part(double from, double to, java.util.concurrent.CompletableFuture<Result> r) {}
        List<Part> parts = new ArrayList<>();
        for (double a = 0; a == 0 || a < s.length() - OVERLAP; a += piece) {
            double from = a, to = a + piece >= s.length() - OVERLAP ? s.length() : a + piece;
            Stem part = s.part(a, to + OVERLAP);
            parts.add(new Part(from, to, java.util.concurrent.CompletableFuture.supplyAsync(() -> scan(src, part), pool)));
        }
        List<Stop> stops = new ArrayList<>();
        Result head = null, mouth = null;
        for (Part p : parts) {
            Result r = p.r.join();
            if (r == null) { // no water at all where the stretch starts
                int i = 0;
                while (s.up[i] < p.from) i++;
                stops.add(new Stop(p.from, (int) s.x[i], (int) s.z[i], Kind.DRY, 99));
                continue;
            }
            if (mouth == null) mouth = r;
            head = r;
            for (Stop o : r.stops) if (o.up >= p.from && o.up < p.to || p.to == s.length() && o.up >= p.to) stops.add(o);
        }
        if (head == null) return null;
        stops.sort(java.util.Comparator.comparingDouble(Stop::up));
        return summary(s.length(), head.reached, mouth.mouthX, mouth.mouthZ, head.headX, head.headZ, head.headTop, stops);
    }

    static final double OVERLAP = 300;

    static Result scan(com.earthterrain.gen.core.RegionSource src, Stem s) {
        return new BoatScan(new ColumnSampler(src), s).run();
    }

    /** The regions a river's corridor lies in. */
    static java.util.Set<Long> regions(RiverScan.Source src, Stem s) {
        int size = src.settings().regionSize();
        java.util.Set<Long> out = new java.util.LinkedHashSet<>();
        for (int i = 0; i < s.x.length; i++) for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2) {
            out.add(key((int) Math.floor((s.x[i] + a * CORRIDOR) / size), (int) Math.floor((s.z[i] + b * CORRIDOR) / size)));
        }
        return out;
    }

    /** Quick look at spots on main rivers: only the river's stretch {@code reach} blocks up and down from each, a few seconds each instead of whole rivers. */
    private static void near(RiverScan.Source src, List<int[]> spots, double reach) {
        for (int[] p : spots) {
            int size = ContinentalPlan.TILE_BLOCKS;
            Stem best = null;
            double bd = 200, at = 0;
            for (Stem s : stems(src, Math.floorDiv(p[0], size), Math.floorDiv(p[1], size))) for (int i = 0; i < s.x.length; i++) {
                double d = Math.hypot(s.x[i] - p[0], s.z[i] - p[1]);
                if (d < bd) { bd = d; best = s; at = s.up[i]; }
            }
            if (best == null) { System.out.printf("(%d,%d): no main stem that reaches the sea within 200 blocks%n", p[0], p[1]); continue; }
            Result r = scan(src, best.part(Math.max(0, at - reach), Math.min(best.length(), at + reach)));
            System.out.printf("(%d,%d), %.0f of %.0f blocks up: %s%n", p[0], p[1], at, best.length(), r == null ? "no water" : String.format("steps %d, reached %.0f", r.steps, r.reached));
            if (r != null) for (Stop s : r.stops) if (s.kind != Kind.STEP) System.out.printf("      %.0f up: %s%n", s.up, text(s));
        }
    }

    static List<Stem> stems(RiverScan.Source src, int tx, int tz) {
        return stems(src.noise().plan(tx, tz), s -> com.earthterrain.gen.core.Terrain.heightAt(src.noise(), src.settings(), s.bx(), s.bz(), 0) <= 0);
    }

    public static void main(String[] args) throws Exception {
        long seed = 42;
        int tx = 0, tz = 0, rivers = 4, threads = 8;
        double split = 2000;
        String regions = null;
        boolean list = false;
        List<int[]> spots = new ArrayList<>();
        for (int a = 0; a < args.length; a++) {
            switch (args[a]) {
                case "--seed" -> seed = Long.parseLong(args[++a]);
                case "--tile" -> { String[] q = args[++a].split(","); tx = Integer.parseInt(q[0]); tz = Integer.parseInt(q[1]); }
                case "--rivers" -> rivers = Integer.parseInt(args[++a]);
                case "--threads" -> threads = Integer.parseInt(args[++a]);
                case "--regions" -> regions = args[++a];
                case "--split" -> split = Double.parseDouble(args[++a]);
                case "--oldLevels" -> com.earthterrain.gen.core.ContinentalPlan.UNCROSS = com.earthterrain.gen.core.ContinentalPlan.MEET = false;
                case "--list" -> list = true;
                case "--near" -> { String[] q = args[++a].split(","); spots.add(new int[]{Integer.parseInt(q[0]), Integer.parseInt(q[1])}); }
                case "--nofloodplains" -> Floodplains.ENABLED = false;
                case "--nobars" -> RiverBars.ENABLED = Splays.ENABLED = false;
                case "--nogiants" -> com.earthterrain.gen.core.GiantFalls.ENABLED = false;
                case "--rapid" -> ContinentalPlan.RAPID = Integer.parseInt(args[++a]);
                default -> throw new IllegalArgumentException("unknown option " + args[a]);
            }
        }
        RiverScan.Source src = new RiverScan.Source(seed, regions == null ? null : new File(regions).toPath());
        if (!spots.isEmpty()) { near(src, spots, 400); return; }
        List<Stem> stems = stems(src, tx, tz);
        System.out.printf("seed %d tile %d,%d: %d main rivers reach the sea; the %d longest:%n", seed, tx, tz, stems.size(), Math.min(rivers, stems.size()));
        var pool = Executors.newFixedThreadPool(threads);
        // All regions first, on every thread: one river alone would wait for them one after another.
        long t0 = System.nanoTime();
        java.util.Set<Long> need = new java.util.LinkedHashSet<>();
        for (Stem s : stems.subList(0, Math.min(rivers, stems.size()))) need.addAll(regions(src, s));
        List<java.util.concurrent.Future<?>> made = new ArrayList<>();
        for (long k : need) made.add(pool.submit(() -> src.region((int) (k >> 32), (int) k)));
        for (var f : made) f.get();
        System.out.printf("  %d regions ready after %.0f s%n", need.size(), (System.nanoTime() - t0) / 1e9);
        var waiting = Executors.newCachedThreadPool();
        double piece = split;
        List<java.util.concurrent.Future<Result>> jobs = new ArrayList<>();
        for (Stem s : stems.subList(0, Math.min(rivers, stems.size()))) jobs.add(waiting.submit(() -> piece > 0 ? scan(src, s, piece, pool) : scan(src, s)));
        double len = 0, vanilla = 0, climbing = 0, typical = 0;
        int steps = 0, rapids = 0;
        try {
            for (int j = 0; j < jobs.size(); j++) {
                Result r = jobs.get(j).get();
                if (r == null) { System.out.printf("  no sea at the mouth (%.0f,%.0f)%n", stems.get(j).x[0], stems.get(j).z[0]); continue; }
                Stop first = r.stops.isEmpty() ? null : r.stops.getFirst();
                Stop big = r.stops.stream().filter(s -> s.kind != Kind.STEP && s.kind != Kind.GIANT).findFirst().orElse(null);
                System.out.printf("  sea (%d,%d) -> (%d,%d) y %d: %.0f of %.0f blocks | steps %d in %d rapids, falls %d, steep %d, narrow %d, dry %d | vanilla boat: %.0f%s | boat gets: %.0f%s | flat water: typical %.0f, longest %.0f%n",
                        r.mouthX, r.mouthZ, r.headX, r.headZ, r.headTop, r.reached, r.length, r.steps, r.rapids, r.count(Kind.FALL), r.count(Kind.STEEP), r.count(Kind.NARROW), r.count(Kind.DRY),
                        r.vanilla, first == null ? "" : " " + text(first), r.climbing, big == null ? "" : " " + text(big), r.typical, r.flat);
                if (list) for (Stop s : r.stops) if (s.kind != Kind.STEP) System.out.printf("      %.0f up: %s%n", s.up, text(s));
                len += r.length; vanilla += r.vanilla; climbing += r.climbing; typical += r.typical * r.reached; steps += r.steps; rapids += r.rapids;
            }
        } finally {
            waiting.shutdownNow();
            pool.shutdownNow();
        }
        System.out.printf("seed %d total: %.0f blocks of river, vanilla boat %.1f%%, boat that climbs one block %.1f%%, steps %d in %d rapids, typical flat water %.0f%n",
                seed, len, 100 * vanilla / len, 100 * climbing / len, steps, rapids, typical / len);
    }

    private static String text(Stop s) {
        return String.format("%s%s (%d,%d)", s.kind.name().toLowerCase(), s.kind != Kind.STEP ? " " + s.size : "", s.x, s.z);
    }
}
