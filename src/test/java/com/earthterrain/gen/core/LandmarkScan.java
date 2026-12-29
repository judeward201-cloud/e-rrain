package com.earthterrain.gen.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.IntStream;

/**
 * How often the simulation makes each landmark by itself (G1.9.15), measured on the region maps (32-block cells) of a
 * square of regions per seed. The definitions are on the methods and in the vault note "Landmarks".
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.LandmarkScan --args="label regionsPerSide seed..."
 * Maps are kept in build/landmarks/label-seed.bin: use a new label after a change to the terrain.
 */
public final class LandmarkScan {
    static final int CS = 32;

    /** The inner areas of K x K regions side by side. Receivers are indices in this grid (-1: none or outside). */
    static final class World {
        int n, per, originX, originZ;
        float[] h, temp, rain, flow, lake;
        byte[] river;
        int[] recv;

        World(int n, int per, int originX, int originZ) {
            this.n = n; this.per = per; this.originX = originX; this.originZ = originZ;
            int c = n * n;
            h = new float[c]; temp = new float[c]; rain = new float[c]; flow = new float[c]; lake = new float[c];
            river = new byte[c]; recv = new int[c];
            Arrays.fill(recv, -1);
            Arrays.fill(lake, Float.NaN);
        }

        int x(int c) { return originX + (c % n) * CS + CS / 2; }
        int z(int c) { return originZ + (c / n) * CS + CS / 2; }
        boolean in(int i, int j) { return i >= 0 && j >= 0 && i < n && j < n; }
        double at(int i, int j) { return h[Math.max(0, Math.min(n - 1, j)) * n + Math.max(0, Math.min(n - 1, i))]; }
        boolean water(int c) { return river[c] != 0 || !Float.isNaN(lake[c]); }
        double level(int c) { return Float.isNaN(lake[c]) ? h[c] : lake[c]; }
    }

    /** One landmark: where, how big (sorted by it), and what the numbers say. */
    record Spot(int x, int z, double size, String text) {}

    public static void main(String[] a) throws Exception {
        String label = a[0];
        if (label.startsWith("noskip")) Erosion.SPARE_RIVERS = false;
        if (label.startsWith("old")) Fjords.ENABLED = false;
        if (label.contains("noplan")) RegionPipeline.planEnabled = false;
        int k = Integer.parseInt(a[1]);
        Map<String, Integer> total = new LinkedHashMap<>();
        for (int s = 2; s < a.length; s++) {
            long seed = Long.parseLong(a[s]);
            World w = load(Path.of("build/landmarks", label + "-" + k + "-" + seed + ".bin"), seed, k);
            int land = 0, coldCoast = 0, coast = 0;
            for (int c = 0; c < w.h.length; c++) if (w.h[c] > 0) {
                land++;
                if (Coast.touchesSea(w.h, w.n, c % w.n, c / w.n)) { coast++; if (w.temp[c] < 0.32) coldCoast++; }
            }
            iceCut(seed, w);
            System.out.printf("== seed %d: %d km2 land, coast cells %d, cold (below 1 C) %d%n", seed, Math.round(land * 1.024e-3), coast, coldCoast);
            Map<String, List<Spot>> all = find(w, new WorldNoise(seed, GenSettings.DEFAULT));
            for (var e : all.entrySet()) {
                List<Spot> l = e.getValue();
                l.sort(Comparator.comparingDouble((Spot q) -> -q.size));
                total.merge(e.getKey(), l.size(), Integer::sum);
                StringBuilder sb = new StringBuilder();
                for (int q = 0; q < Math.min(3, l.size()); q++) sb.append(String.format(" | %d,%d %s", l.get(q).x, l.get(q).z, l.get(q).text));
                System.out.printf("%-15s %4d%s%n", e.getKey(), l.size(), sb);
            }
        }
        System.out.println("TOTAL " + total);
        System.out.println("cut by ice, mouth below 1.5 C / to 5.5 / to 8 / warmer: " + java.util.Arrays.toString(BY_TEMP));
    }

    /** The fjords the plan's ice streams cut ({@link Fjords}), 600 blocks or longer along the valley, branches not counted. */
    private static final int[] BY_TEMP = new int[4];

    static void iceCut(long seed, World w) {
        WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
        List<ContinentalPlan.Segment> segs = ContinentalPlan.segmentsNear(wn::plan, w.originX, w.originZ, w.originX + w.n * CS, w.originZ + w.n * CS);
        int all = 0, big = 0;
        StringBuilder sb = new StringBuilder();
        for (ContinentalPlan.Segment sg : segs) {
            if (sg.next() >= 0 || sg.bx() < w.originX || sg.bz() < w.originZ || sg.bx() > w.originX + w.n * CS || sg.bz() > w.originZ + w.n * CS) continue;
            double[] f = cutAbove(segs, sg);
            if (f[0] < 600) continue;
            all++;
            if (f[0] >= 1000) big++;
            int ci = Math.min(w.n - 1, (int) ((sg.bx() - w.originX) / CS)), cj = Math.min(w.n - 1, (int) ((sg.bz() - w.originZ) / CS));
            double t = w.temp[cj * w.n + ci] * 50 - 15;
            BY_TEMP[t < 1.5 ? 0 : t < 5.5 ? 1 : t < 8 ? 2 : 3]++;
            sb.append(String.format(" | %.0f,%.0f %.0f long %.0f deep %.1f C", sg.bx(), sg.bz(), f[0], -f[1], t));
        }
        System.out.printf("cut by ice: %d of 600+ long, %d of 1000+%s%n", all, big, sb);
    }

    /** {length, floor} of the fjord from a segment's end up its longest branch. */
    private static double[] cutAbove(List<ContinentalPlan.Segment> segs, ContinentalPlan.Segment sg) {
        double len = 0, low = 0;
        int k = ContinentalPlan.CARVE_PIECES;
        for (; k > 0; k--) {
            low = Math.min(low, sg.bed()[k]);
            if (sg.fjord(k - 1)) len += sg.length() / ContinentalPlan.CARVE_PIECES;
            else if (len > 0) return new double[]{len, low};
        }
        double[] best = {0, 0};
        for (ContinentalPlan.Segment o : segs) if (o.tx() == sg.tx() && o.tz() == sg.tz() && o.next() == sg.id()) {
            double[] f = o.fjord(ContinentalPlan.CARVE_PIECES - 1) || len == 0 ? cutAbove(segs, o) : new double[2];
            if (f[0] > best[0]) best = f;
        }
        return new double[]{len + best[0], Math.min(low, best[1])};
    }

    static Map<String, List<Spot>> find(World w, WorldNoise wn) {
        Map<String, List<Spot>> m = new LinkedHashMap<>();
        canyons(w, m);
        m.put("mesa", mesas(w, 0.8));
        m.put("mesa-like spur", mesas(w, 0.55));
        fjords(w, m);
        cones(w, wn, m);
        m.put("waterfall", falls(w, 10));
        m.put("sea cliff", seaCliffs(w));
        m.put("delta", deltas(w));
        return m;
    }

    static World load(Path f, long seed, int k) throws Exception {
        int per = GenSettings.DEFAULT.cellsPerRegion(), n = per * k, r0 = -k / 2;
        World w = new World(n, per, r0 * per * CS, r0 * per * CS);
        if (Files.exists(f)) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(f), 1 << 20))) {
                for (int c = 0; c < n * n; c++) {
                    w.h[c] = in.readFloat(); w.temp[c] = in.readFloat(); w.rain[c] = in.readFloat(); w.flow[c] = in.readFloat();
                    w.lake[c] = in.readFloat(); w.river[c] = in.readByte(); w.recv[c] = in.readInt();
                }
            }
            return w;
        }
        // A label starting with "noice" switches glacial carving off: which fjords do glaciers make?
        GenSettings gs = f.getFileName().toString().startsWith("noice") ? GenSettings.fromMap(Map.of("glacierCarving", 0.0)) : GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(seed, gs);
        IntStream.range(0, k * k).parallel().forEach(q -> {
            int ri = q % k, rj = q / k;
            RegionMaps m = RegionPipeline.generate(wn, gs, r0 + ri, r0 + rj);
            for (int j = 0; j < per; j++) for (int i = 0; i < per; i++) {
                int c = (j + m.margin) * m.n + i + m.margin, o = (rj * per + j) * n + ri * per + i;
                w.h[o] = m.height[c]; w.temp[o] = m.temp[c]; w.rain[o] = m.rain[c]; w.flow[o] = m.flow[c];
                w.lake[o] = m.lakeSurface[c]; w.river[o] = m.river[c];
                int r = m.receiver[c];
                if (r < 0) continue;
                int gi = ri * per + r % m.n - m.margin, gj = rj * per + r / m.n - m.margin;
                if (w.in(gi, gj)) w.recv[o] = gj * n + gi;
            }
        });
        Files.createDirectories(f.getParent());
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(f), 1 << 20))) {
            for (int c = 0; c < n * n; c++) {
                out.writeFloat(w.h[c]); out.writeFloat(w.temp[c]); out.writeFloat(w.rain[c]); out.writeFloat(w.flow[c]);
                out.writeFloat(w.lake[c]); out.writeByte(w.river[c]); out.writeInt(w.recv[c]);
            }
        }
        return w;
    }

    /** Groups of marked cells, joined over gaps of up to {@code gap} cells. */
    static List<int[]> groups(boolean[] on, int n, int gap) {
        List<int[]> out = new ArrayList<>();
        boolean[] seen = new boolean[on.length];
        for (int s = 0; s < on.length; s++) {
            if (!on[s] || seen[s]) continue;
            int[] q = new int[64];
            int tail = 0;
            q[tail++] = s;
            seen[s] = true;
            for (int hd = 0; hd < tail; hd++) {
                int i = q[hd] % n, j = q[hd] / n;
                for (int dj = -gap; dj <= gap; dj++) for (int di = -gap; di <= gap; di++) {
                    int ni = i + di, nj = j + dj;
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int c = nj * n + ni;
                    if (!on[c] || seen[c]) continue;
                    seen[c] = true;
                    if (tail == q.length) q = Arrays.copyOf(q, tail * 2);
                    q[tail++] = c;
                }
            }
            out.add(Arrays.copyOf(q, tail));
        }
        return out;
    }

    static double extent(World w, int[] g) {
        int x0 = 1 << 30, x1 = -x0, z0 = x0, z1 = -x0;
        for (int c : g) { x0 = Math.min(x0, w.x(c)); x1 = Math.max(x1, w.x(c)); z0 = Math.min(z0, w.z(c)); z1 = Math.max(z1, w.z(c)); }
        return Math.hypot(x1 - x0, z1 - z0);
    }

    /**
     * Canyon: a river (13+ blocks wide) at least 80 blocks below ground within 320 blocks on both sides, each
     * wall rising at 0.7 or steeper over 64 blocks, for 1,000 blocks or more (gaps of one cell allowed). "Canyon" when the land behind the rims is level (tableland) on most of it, else a "gorge"
     * between mountains.
     */
    static void canyons(World w, Map<String, List<Spot>> m) {
        List<Spot> canyon = new ArrayList<>(), gorge = new ArrayList<>();
        int n = w.n;
        boolean[] on = new boolean[n * n];
        boolean[] level = new boolean[n * n];
        float[] deep = new float[n * n];
        for (int c = 0; c < n * n; c++) {
            if (w.h[c] <= 0 || !w.water(c) || w.flow[c] < 10) continue;
            int d = c;
            for (int q = 0; q < 4 && w.recv[d] >= 0; q++) d = w.recv[d];
            double dx = d % n - c % n, dz = d / n - c / n, len = Math.hypot(dx, dz);
            if (len < 1) continue;
            double[] a = wall(w, c, -dz / len, dx / len), b = wall(w, c, dz / len, -dx / len);
            if (a == null || b == null) continue;
            on[c] = true;
            deep[c] = (float) Math.min(a[0], b[0]);
            level[c] = a[1] > 0 && b[1] > 0;
        }
        for (int[] g : groups(on, n, 2)) {
            double len = extent(w, g);
            if (len < 1000) continue;
            int lv = 0, best = g[0];
            for (int c : g) { if (level[c]) lv++; if (deep[c] > deep[best]) best = c; }
            boolean flat = lv * 2 > g.length;
            (flat ? canyon : gorge).add(new Spot(w.x(best), w.z(best), len * deep[best], String.format("%.0f long, %.0f deep", len, deep[best])));
        }
        m.put("canyon", canyon);
        m.put("gorge", gorge);
    }

    /** {height of the rim over the river, 1 if the land behind it is level} in a direction, or null without a wall. */
    private static double[] wall(World w, int c, double ux, double uz) {
        int n = w.n;
        double lv = w.level(c), x = c % n, z = c / n;
        double[] r = new double[17];
        for (int t = 1; t <= 16; t++) r[t] = w.at((int) Math.round(x + ux * t), (int) Math.round(z + uz * t)) - lv;
        int rim = -1;
        double steep = 0;
        for (int t = 1; t <= 14 && rim < 0; t++) {
            if (t >= 2) steep = Math.max(steep, (r[t] - r[t - 2]) / (2 * CS));
            if (r[t] >= 80 && (t <= 10 || r[10] >= 80) && (r[t + 2] - r[t]) / (2 * CS) < 0.35) rim = t;
        }
        if (rim < 0 && r[10] >= 80) rim = 14;
        if (rim < 0 || steep < 0.7) return null;
        double top = w.at((int) Math.round(x + ux * rim), (int) Math.round(z + uz * rim)), far = w.at((int) Math.round(x + ux * (rim + 8)), (int) Math.round(z + uz * (rim + 8)));
        return new double[]{top - lv, Math.abs(far - top) <= 0.25 * 8 * CS ? 1 : 0};
    }

    /**
     * Mesa: a top of at least 40 cells (200 x 200 blocks) within 12 blocks of its highest point, that drops 45 blocks
     * or more within 96 blocks of its edge on {@code around} of its outline. A rounded hill drops ~35 there at most.
     */
    static List<Spot> mesas(World w, double around) {
        List<Spot> out = new ArrayList<>();
        int n = w.n;
        int[] mark = new int[n * n];
        boolean[] used = new boolean[n * n];
        int id = 0;
        for (int c = 0; c < n * n; c++) {
            int i = c % n, j = c / n;
            if (w.h[c] < 45 || used[c] || i < 5 || j < 5 || i >= n - 5 || j >= n - 5) continue;
            boolean top = true;
            for (int q = 0; q < 8 && top; q++) if (w.h[(j + Grid.DZ8[q]) * n + i + Grid.DX8[q]] > w.h[c]) top = false;
            if (!top) continue;
            id++;
            int[] q = new int[2001];
            int tail = 0;
            q[tail++] = c;
            mark[c] = id;
            for (int hd = 0; hd < tail && tail < 1990; hd++) for (int k = 0; k < 8; k++) {
                int ni = q[hd] % n + Grid.DX8[k], nj = q[hd] / n + Grid.DZ8[k];
                if (!w.in(ni, nj)) continue;
                int o = nj * n + ni;
                if (mark[o] == id || w.h[o] < w.h[c] - 12) continue;
                mark[o] = id;
                q[tail++] = o;
            }
            if (tail < 40 || tail >= 1990) continue;
            boolean highest = true;
            for (int k = 0; k < tail; k++) if (w.h[q[k]] > w.h[c]) highest = false;
            if (!highest) continue;
            // Outline: cells exactly 3 cells from the top.
            Set<Integer> ring = new HashSet<>();
            int all = 0, low = 0;
            double drop = 0;
            for (int k = 0; k < tail; k++) for (int dj = -3; dj <= 3; dj++) for (int di = -3; di <= 3; di++) {
                int ni = q[k] % n + di, nj = q[k] / n + dj;
                if (di * di + dj * dj > 10 || !w.in(ni, nj)) continue;
                int o = nj * n + ni;
                if (mark[o] == id || !ring.add(o)) continue;
            }
            for (int o : ring) {
                int oi = o % n, oj = o / n;
                boolean near = false;
                for (int dj = -2; dj <= 2 && !near; dj++) for (int di = -2; di <= 2; di++) if (w.in(oi + di, oj + dj) && mark[(oj + dj) * n + oi + di] == id) near = true;
                if (near) continue;
                all++;
                drop += w.h[c] - w.h[o];
                if (w.h[c] - w.h[o] >= 45) low++;
            }
            if (all == 0 || low < around * all) continue;
            for (int k = 0; k < tail; k++) used[q[k]] = true;
            out.add(new Spot(w.x(c), w.z(c), tail * drop / all, String.format("top %.0f, %d blocks across, %.0f over its foot", w.h[c], (int) (Math.sqrt(tail) * CS), drop / all)));
        }
        return out;
    }

    /**
     * Fjord: an arm of the sea at most 640 blocks wide, with land 60 blocks or higher within 320 blocks of both shores,
     * running 1,000 blocks or more inland and at least twice as long as wide, at least 10 blocks deep, open to the sea at one end only (else it is a strait). Cold land
     * around it (mean below 2 C): a fjord; warmer: a "steep inlet" (a drowned valley).
     */
    static void fjords(World w, Map<String, List<Spot>> m) {
        int n = w.n;
        boolean[] on = new boolean[n * n];
        float[] wide = new float[n * n];
        boolean[] sea = new boolean[n * n];
        for (int c = 0; c < n * n; c++) sea[c] = w.h[c] <= 0;
        boolean[] open = new boolean[n * n];
        for (int[] g : groups(sea, n, 1)) if (g.length > 2000) for (int c : g) open[c] = true;
        int[][] ax = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        for (int c = 0; c < n * n; c++) {
            if (!open[c]) continue;
            double best = 1e9;
            for (int[] d : ax) {
                double a = shore(w, c, d[0], d[1]), b = shore(w, c, -d[0], -d[1]);
                if (a > 0 && b > 0) best = Math.min(best, a + b - CS);
            }
            if (best <= 640) { on[c] = true; wide[c] = (float) best; }
        }
        List<Spot> cold = new ArrayList<>(), warm = new ArrayList<>();
        for (int[] g : groups(on, n, 1)) {
            double len = extent(w, g), wd = 0, t = 0, deep = 0;
            for (int c : g) { wd += wide[c]; t += w.temp[c]; deep = Math.max(deep, -w.h[c]); }
            wd /= g.length; t /= g.length;
            if (len < 1000 || len < 2 * wd || deep < 10 || mouths(g, open, n) != 1) continue;
            int mid = g[g.length / 2];
            (t < 0.34 ? cold : warm).add(new Spot(w.x(mid), w.z(mid), len, String.format("%.0f long, %.0f wide, %.0f deep, %.0f C", len, wd, deep, t * 50 - 15)));
        }
        m.put("fjord", cold);
        m.put("steep inlet", warm);
    }

    /** Separate places where a sea arm meets wider water (over 300 cells of it, so a basin at its head doesn't count). */
    private static int mouths(int[] g, boolean[] open, int n) {
        Set<Integer> arm = new HashSet<>(), edge = new HashSet<>();
        for (int c : g) arm.add(c);
        for (int c : g) for (int q = 0; q < 8; q++) {
            int i = c % n + Grid.DX8[q], j = c / n + Grid.DZ8[q];
            if (i >= 0 && j >= 0 && i < n && j < n && open[j * n + i] && !arm.contains(j * n + i)) edge.add(j * n + i);
        }
        int out = 0;
        while (!edge.isEmpty()) {
            // One contact: edge cells joined over gaps of up to 3 cells.
            ArrayDeque<Integer> q = new ArrayDeque<>();
            int s = edge.iterator().next();
            edge.remove(s);
            q.add(s);
            while (!q.isEmpty()) {
                int c = q.poll();
                for (int dj = -3; dj <= 3; dj++) for (int di = -3; di <= 3; di++) if (edge.remove(c + dj * n + di)) q.add(c + dj * n + di);
            }
            Set<Integer> seen = new HashSet<>(List.of(s));
            q.add(s);
            while (!q.isEmpty() && seen.size() <= 300) {
                int c = q.poll();
                for (int k = 0; k < 4; k++) {
                    int i = c % n + Grid.DX8[k], j = c / n + Grid.DZ8[k], o = j * n + i;
                    if (i >= 0 && j >= 0 && i < n && j < n && open[o] && !arm.contains(o) && seen.add(o)) q.add(o);
                }
            }
            if (seen.size() > 300) out++;
        }
        return out;
    }

    /** Distance to the shore in a direction if the land behind it reaches 60 blocks within 320 blocks, else -1. */
    private static double shore(World w, int c, int dx, int dz) {
        double step = Math.hypot(dx, dz) * CS;
        int i = c % w.n, j = c / w.n, at = -1;
        for (int t = 1; t * step <= 1000; t++) {
            if (!w.in(i + dx * t, j + dz * t)) return -1;
            double v = w.at(i + dx * t, j + dz * t);
            if (at < 0 && v > 0) at = t;
            if (at < 0 && t * step > 640) return -1;
            if (at >= 0 && v >= 60) return at * step;
            if (at >= 0 && (t - at) * step > 320) return -1;
        }
        return -1;
    }

    /**
     * Cone: the highest point within 480 blocks, 100 blocks or more over the ring 400 blocks out on average, falling
     * on every side and nearly alike (spread of the 16 drops at 400 blocks at most 30% of their mean, at 200 blocks 40%).
     * "volcanic cone" when the summit stands in volcanic rock.
     */
    static void cones(World w, WorldNoise wn, Map<String, List<Spot>> m) {
        List<Spot> volc = new ArrayList<>(), other = new ArrayList<>();
        RockField rf = new RockField(wn);
        int n = w.n;
        for (int c = 0; c < n * n; c++) {
            int i = c % n, j = c / n;
            if (w.h[c] < 30 || i < 16 || j < 16 || i >= n - 16 || j >= n - 16) continue;
            boolean top = true;
            for (int dj = -15; dj <= 15 && top; dj++) for (int di = -15; di <= 15; di++) if (w.h[c + dj * n + di] > w.h[c]) { top = false; break; }
            if (!top) continue;
            double[] near = ring(w, c, 200), far = ring(w, c, 400);
            if (far[0] < 100 || far[1] > 0.3 * far[0] || near[1] > 0.4 * near[0] || far[2] < 50) continue;
            rf.column(w.x(c), w.z(c));
            boolean v = rf.rock(Math.round(w.h[c]) - 4) == RockField.VOLCANIC;
            (v ? volc : other).add(new Spot(w.x(c), w.z(c), far[0] / (0.1 + far[1] / far[0]), String.format("top %.0f, %.0f over the ring, spread %.0f%%", w.h[c], far[0], 100 * far[1] / far[0])));
        }
        m.put("volcanic cone", volc);
        m.put("other cone", other);
    }

    /** Drops from a summit to the ring at radius r blocks: {mean, standard deviation, smallest}. */
    private static double[] ring(World w, int c, double r) {
        double s = 0, s2 = 0, min = 1e9;
        for (int k = 0; k < 16; k++) {
            double a = Math.PI * k / 8, d = w.h[c] - Grid.sample(w.h, w.n, c % w.n + r / CS * Math.cos(a), c / w.n + r / CS * Math.sin(a));
            s += d; s2 += d * d; min = Math.min(min, d);
        }
        s /= 16;
        return new double[]{s, Math.sqrt(Math.max(0, s2 / 16 - s * s)), min};
    }

    /**
     * Waterfall: a river (13+ blocks wide at flow 10) whose bed drops 25 blocks or more from one cell to the next, at least
     * twice as steep as the 6 cells above and the 6 below it. Steps across a region border are left out.
     */
    static List<Spot> falls(World w, double minFlow) {
        List<Spot> out = new ArrayList<>();
        int n = w.n;
        int[] up = new int[n * n];
        Arrays.fill(up, -1);
        for (int c = 0; c < n * n; c++) if (w.water(c) && w.recv[c] >= 0 && (up[w.recv[c]] < 0 || w.flow[c] > w.flow[up[w.recv[c]]])) up[w.recv[c]] = c;
        for (int c = 0; c < n * n; c++) {
            int r = w.recv[c];
            if (r < 0 || w.river[c] == 0 || w.flow[c] < minFlow || c % n / w.per != r % n / w.per || c / n / w.per != r / n / w.per) continue;
            double d = dist(n, c, r), drop = w.level(c) - Math.max(0, w.level(r));
            if (drop < 25) continue;
            double s = drop / d, a = reach(w, c, up), b = reach(w, r, w.recv);
            if (a > s / 2 || b > s / 2) continue;
            out.add(new Spot(w.x(c), w.z(c), drop * Math.sqrt(w.flow[c]), String.format("%.0f high, river %.0f wide", drop, Hydrology.riverWidth(w.flow[c]))));
        }
        return out;
    }

    private static double dist(int n, int a, int b) {
        return CS * Math.hypot(a % n - b % n, a / n - b / n);
    }

    private static double reach(World w, int c, int[] next) {
        int o = c;
        double len = 0;
        for (int k = 0; k < 6 && next[o] >= 0 && w.h[o] > 0; k++) { len += dist(w.n, o, next[o]); o = next[o]; }
        return len == 0 ? 0 : Math.abs(w.level(c) - Math.max(0, w.level(o))) / len;
    }

    /** Sea cliff: shore cells 40 blocks or higher right beside the open sea, over 500 blocks or more of coast. */
    static List<Spot> seaCliffs(World w) {
        int n = w.n;
        boolean[] on = new boolean[n * n];
        for (int c = 0; c < n * n; c++) on[c] = w.h[c] >= 40 && Coast.touchesSea(w.h, n, c % n, c / n);
        List<Spot> out = new ArrayList<>();
        for (int[] g : groups(on, n, 2)) {
            double len = extent(w, g);
            if (len < 500) continue;
            int best = g[0];
            for (int c : g) if (w.h[c] > w.h[best]) best = c;
            out.add(new Spot(w.x(best), w.z(best), len * w.h[best], String.format("%.0f long, up to %.0f high", len, w.h[best])));
        }
        return out;
    }

    /**
     * Delta: the mouth of a big river (30+ blocks wide) on land that stands out into the sea: within 384 blocks of the
     * mouth at least 55% is sea, and at least 70% of the land there lies 10 blocks or less over it.
     */
    static List<Spot> deltas(World w) {
        List<Spot> out = new ArrayList<>();
        int n = w.n, R = 12;
        for (int c = 0; c < n * n; c++) {
            int r = w.recv[c];
            if (w.river[c] == 0 || w.h[c] <= 0 || w.flow[c] < 75 || r < 0 || w.h[r] > 0) continue;
            int i = c % n, j = c / n, sea = 0, land = 0, low = 0;
            for (int dj = -R; dj <= R; dj++) for (int di = -R; di <= R; di++) {
                if (di * di + dj * dj > R * R || !w.in(i + di, j + dj)) continue;
                double v = w.at(i + di, j + dj);
                if (v <= 0) sea++; else { land++; if (v <= 10) low++; }
            }
            double share = (double) sea / (sea + land);
            if (share < 0.55 || low < 0.7 * land) continue;
            out.add(new Spot(w.x(c), w.z(c), w.flow[c], String.format("river %.0f wide, %.0f%% sea around, %.0f%% of the land low", Hydrology.riverWidth(w.flow[c]), 100 * share, 100.0 * low / land)));
        }
        return out;
    }
}
