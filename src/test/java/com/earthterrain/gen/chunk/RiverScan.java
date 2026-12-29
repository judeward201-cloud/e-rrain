package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionPipeline;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.gen.region.RegionStore;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Headless river check: samples block columns exactly as chunk filling does and counts water walls.
 * gradlew runRiverScan --args="--seed 8675309 --out build/scan x0,z0,x1,z1,name ..."
 * Options: --norelief, --threads N (areas in parallel), --regions DIR (region files; a folder per region code and flags is made inside)
 */
public final class RiverScan {
    /** Region cache for tools and tests (optionally kept on disk). */
    public static final class Source implements RegionSource {
        final long seed;
        final GenSettings s = GenSettings.DEFAULT;
        final WorldNoise wn;
        final RegionStore store;
        final ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<RegionMaps>> cache = new ConcurrentHashMap<>();

        /** Regions on disk go to a folder of this code and these flags inside {@code dir} ({@link RegionCache}), so no run reads stale ones (G5.4.6). */
        /**
         * -Dshore=old: without the foothills at the sea of G1.9.37 (compare on the same code); foot,peakFrom,peak,walls,cold: other sizes.
         * For every scan tool, before a source is made: the region folder goes by the settings.
         */
        static {
            String set = System.getProperty("shore", "");
            if (set.equals("old")) com.earthterrain.gen.core.Terrain.SHORE_WALLS = -9;
            else if (!set.isEmpty()) {
                double[] p = java.util.Arrays.stream(set.split(",")).mapToDouble(Double::parseDouble).toArray();
                com.earthterrain.gen.core.Terrain.SHORE_FOOT = p[0]; com.earthterrain.gen.core.Terrain.SHORE_PEAK_FROM = p[1]; com.earthterrain.gen.core.Terrain.SHORE_PEAK = p[2]; com.earthterrain.gen.core.Terrain.SHORE_WALLS = p[3]; com.earthterrain.gen.core.Terrain.SHORE_COLD = p[4];
            }
        }

        /** Volcanoes without their tops (G4.1.1.12). */
        public volatile java.util.List<com.earthterrain.gen.core.LostTop> lost = java.util.List.of();

        @Override
        public java.util.List<com.earthterrain.gen.core.LostTop> lostTops() {
            return lost;
        }

        public Source(long seed, Path dir) {
            this.seed = seed;
            this.wn = new WorldNoise(seed, s);
            this.store = dir == null ? null : new RegionStore(RegionCache.folder(dir), seed, s);
        }

        private static final java.util.Map<String, java.lang.ref.SoftReference<Source>> SHARED = new java.util.HashMap<>();
        /** Finished regions of a shared source, given up when the process runs short of memory; null: this source keeps them all itself. */
        private ConcurrentHashMap<Long, java.lang.ref.SoftReference<RegionMaps>> kept;

        /**
         * The source of a seed that all tests of this process share, so regions, plan tiles, coves and sea caves are worked out
         * once (G5.4.21). Only for tests that leave every switch alone while they use it: one that switches something, compares
         * two orders of building, or changes a map makes its own ({@code new Source(seed, null)}). It goes by the settings of
         * the moment, so a switch another test forgot to put back gives another source.
         */
        public static synchronized Source shared(long seed) {
            String key = seed + " " + RegionCache.switches();
            var ref = SHARED.get(key);
            Source src = ref == null ? null : ref.get();
            if (src == null) {
                src = new Source(seed, null);
                src.kept = new ConcurrentHashMap<>();
                SHARED.put(key, new java.lang.ref.SoftReference<>(src));
            }
            return src;
        }

        @Override public long seed() { return seed; }
        @Override public GenSettings settings() { return s; }
        @Override public WorldNoise noise() { return wn; }

        @Override
        public RegionMaps region(int rx, int rz) {
            if (kept != null) {
                long key = ((long) rx << 32) ^ (rz & 0xFFFFFFFFL);
                RegionMaps[] m = {null}; // holds the maps, so they can't be cleared before they are returned
                kept.compute(key, (k, r) -> {
                    m[0] = r == null ? null : r.get();
                    return m[0] != null ? r : new java.lang.ref.SoftReference<>(m[0] = build(rx, rz));
                });
                return m[0];
            }
            // A future per region: threads asking for different regions never wait on each other's generation.
            var f = new java.util.concurrent.CompletableFuture<RegionMaps>();
            var had = cache.putIfAbsent(((long) rx << 32) ^ (rz & 0xFFFFFFFFL), f);
            if (had != null) return had.join();
            try {
                f.complete(build(rx, rz));
            } catch (RuntimeException | Error e) {
                f.completeExceptionally(e);
                throw e;
            }
            return f.join();
        }

        private RegionMaps build(int rx, int rz) {
            {
                if (store != null) {
                    try {
                        RegionMaps m = store.load(rx, rz);
                        if (m != null) return m;
                    } catch (Exception e) {
                        // regenerate
                    }
                }
                RegionMaps m = RegionPipeline.generate(wn, s, rx, rz);
                if (store != null) {
                    try { RegionCache.save(store, m, seed, s); } catch (Exception e) { /* ignore */ }
                }
                return m;
            }
        }
    }

    public record Stats(int water, int steps2, int steps3, int maxStep, int above1, int above2, int maxAbove, int maxStepX, int maxStepZ,
                        int maxAboveX, int maxAboveZ, int walls, int maxWall, int wetWalls) {
        @Override public String toString() {
            return String.format("water %d, steps>=2 %d, >=3 %d, max step %d at (%d,%d); water above bank >=1 %d, >=2 %d, max %d at (%d,%d); walls>=5 %d, max %d",
                    water, steps2, steps3, maxStep, maxStepX, maxStepZ, above1, above2, maxAbove, maxAboveX, maxAboveZ, walls, maxWall);
        }
    }

    /** Samples the rectangle chunk by chunk (like the generator) and counts water steps between neighbouring columns. */
    public static Stats scan(RegionSource src, int x0, int z0, int x1, int z1, File png) throws Exception {
        return scan(src, x0, z0, x1, z1, png, !NO_RELIEF);
    }

    /** As above; {@code relief} false leaves out the bumps and ledges of G1.9.7 (their risers are intended sheer steps). */
    public static Stats scan(RegionSource src, int x0, int z0, int x1, int z1, File png, boolean relief) throws Exception {
        int w = x1 - x0 + 1, h = z1 - z0 + 1;
        int[] surf = new int[w * h], top = new int[w * h];
        byte[] kind = new byte[w * h];
        boolean[] fall = new boolean[w * h]; // round a waterfall's face: a sheer drop is meant to be there (G1.9.15.2.1)
        int curtain = 0;
        ColumnSampler cs = new ColumnSampler(src);
        cs.smallRelief = relief;
        for (int cz = Math.floorDiv(z0, 16); cz <= Math.floorDiv(z1, 16); cz++) {
            for (int cx = Math.floorDiv(x0, 16); cx <= Math.floorDiv(x1, 16); cx++) {
                cs.prepareRivers(cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15);
                for (int dz = 0; dz < 16; dz++) {
                    for (int dx = 0; dx < 16; dx++) {
                        int x = cx * 16 + dx, z = cz * 16 + dz;
                        if (x < x0 || x > x1 || z < z0 || z > z1) continue;
                        ColumnSampler.Column c = new ColumnSampler.Column();
                        cs.sample(x, z, c);
                        surf[(z - z0) * w + x - x0] = c.surfaceY;
                        fall[(z - z0) * w + x - x0] = c.nearFall;
                        if (c.fallTop != Integer.MIN_VALUE) curtain++;
                        top[(z - z0) * w + x - x0] = c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
                        kind[(z - z0) * w + x - x0] = (byte) (c.river ? (c.debugKind == 2 ? 3 : 1) : c.lake ? 2 : 0);
                    }
                }
            }
        }
        if (curtain > 0) System.out.printf("  waterfalls: %d columns of falling water (drops there are not counted)%n", curtain);
        int water = 0, s2 = 0, s3 = 0, maxS = 0, a1 = 0, a2 = 0, maxA = 0, msx = 0, msz = 0, max = 0, maz = 0;
        int[] kc = new int[4];
        boolean[] bad = new boolean[w * h], badA = new boolean[w * h];
        java.util.TreeMap<String, Integer> pairKinds = new java.util.TreeMap<>();
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                int i = z * w + x;
                if (top[i] == Integer.MIN_VALUE) continue;
                water++; kc[kind[i]]++;
                int[][] nb = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
                for (int[] d : nb) {
                    int nx = x + d[0], nz = z + d[1];
                    if (nx < 0 || nz < 0 || nx >= w || nz >= h) continue;
                    int j = nz * w + nx;
                    if (top[j] != Integer.MIN_VALUE) {
                        if (d[0] + d[1] < 0) continue; // count each pair once
                        int st = Math.abs(top[i] - top[j]);
                        if (fall[i] && fall[j] && st >= 4) continue;
                        if (st >= 2) { s2++; bad[i] = bad[j] = true; if (LIST_ABOVE) OUT.get().printf("    step %d at (%d,%d) %d vs (%d,%d) %d kinds %d-%d hill %.1f%n", st, x0 + x, z0 + z, top[i], x0 + nx, z0 + nz, top[j], kind[i], kind[j], hillside(cs, x0 + x, z0 + z)); pairKinds.merge(Math.min(kind[i], kind[j]) + "-" + Math.max(kind[i], kind[j]), 1, Integer::sum); }
                        if (st >= 3) s3++;
                        if (st > maxS) { maxS = st; msx = x0 + x; msz = z0 + z; }
                    } else {
                        int a = top[i] - surf[j];
                        if (a >= 1) a1++;
                        if (a >= 2) { a2++; badA[i] = true; if (LIST_ABOVE) OUT.get().printf("    above %d at (%d,%d) water %d kind %d beside ground %d at (%d,%d)%n", a, x0 + x, z0 + z, top[i], kind[i], surf[j], x0 + nx, z0 + nz); }
                        if (a > maxA) { maxA = a; max = x0 + x; maz = z0 + z; }
                    }
                }
            }
        }
        OUT.get().printf("  water by kind (sea/region river/lake/plan river): %d / %d / %d / %d%n", kc[0], kc[1], kc[2], kc[3]);
        if (png != null) {
            int sc = SCALE;
            BufferedImage img = new BufferedImage(w * sc, h * sc, BufferedImage.TYPE_INT_RGB);
            for (int z = 0; z < h; z++) {
                for (int x = 0; x < w; x++) {
                    int i = z * w + x;
                    int sl = x > 0 ? surf[i] - surf[i - 1] : 0;
                    int sh = z > 0 ? surf[i] - surf[i - w] : 0;
                    double shade = Math.max(0.3, Math.min(1.4, 0.9 + 0.12 * (sl + sh)));
                    int g = (int) Math.max(0, Math.min(255, (60 + Math.floorMod(surf[i], 64) * 1.5 + Math.min(80, surf[i] / 12.0)) * shade));
                    int rgb = (g << 16) | (g << 8) | (int) (g * 0.85);
                    if (top[i] != Integer.MIN_VALUE) {
                        int b = 110 + Math.floorMod(top[i] * 23, 140);
                        rgb = kind[i] == 3 ? (90 << 16) | ((b / 3) << 8) | b : kind[i] == 1 ? (20 << 16) | ((b / 2) << 8) | b : kind[i] == 2 ? (0 << 16) | (b << 8) | b : 0x102060;
                    }
                    if (bad[i]) rgb = 0xFF2020;
                    if (badA[i]) rgb = 0xFF00FF;
                    for (int a = 0; a < sc; a++) for (int b = 0; b < sc; b++) img.setRGB(x * sc + a, z * sc + b, rgb);
                }
            }
            if (sc > 1) {
                cs.prepareRivers((x0 + x1) / 2, (z0 + z1) / 2, (x0 + x1) / 2, (z0 + z1) / 2);
                java.awt.Graphics2D g2 = img.createGraphics();
                g2.setColor(java.awt.Color.YELLOW);
                for (double[] sg : cs.debugSegments()) {
                    g2.drawLine((int) ((sg[0] - x0) * sc), (int) ((sg[1] - z0) * sc), (int) ((sg[2] - x0) * sc), (int) ((sg[3] - z0) * sc));
                }
                g2.setColor(java.awt.Color.WHITE);
                for (int z = 0; z < h; z += 8) for (int x = 0; x < w; x += 8) {
                    int i = z * w + x;
                    if ((x / 8 + z / 8) % 2 != 0) continue;
                    g2.setColor(top[i] != Integer.MIN_VALUE ? java.awt.Color.WHITE : java.awt.Color.ORANGE);
                    g2.drawString(Integer.toString(top[i] != Integer.MIN_VALUE ? top[i] : surf[i]), x * sc, z * sc + 10);
                }
                g2.dispose();
            }
            png.getParentFile().mkdirs();
            javax.imageio.ImageIO.write(img, "png", png);
        }
        OUT.get().println("  step pairs by kind (0 sea, 1 region river, 2 lake, 3 plan river): " + pairKinds);
        // Sheer visible walls: neighbouring columns whose visible tops (water top, else ground) differ by 5 or more.
        int walls = 0, maxW = 0, mwx = 0, mwz = 0, wetWalls = 0; // wetWalls: with water on one side
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                int i = z * w + x;
                for (int[] d : new int[][]{{1, 0}, {0, 1}}) {
                    int nx = x + d[0], nz = z + d[1];
                    if (nx >= w || nz >= h) continue;
                    int j = nz * w + nx;
                    int vi = top[i] != Integer.MIN_VALUE ? top[i] : surf[i], vj = top[j] != Integer.MIN_VALUE ? top[j] : surf[j];
                    int dd = Math.abs(vi - vj);
                    if (dd >= 5 && fall[i] && fall[j]) continue;
                    if (dd >= 5 && LIST_ABOVE) OUT.get().printf("    wall %d at (%d,%d) %d%s kind %d vs (%d,%d) %d%s kind %d hill %.1f%n", dd, x0 + x, z0 + z, vi, top[i] != Integer.MIN_VALUE ? "w" : "g", kind[i], x0 + nx, z0 + nz, vj, top[j] != Integer.MIN_VALUE ? "w" : "g", kind[j], hillside(cs, x0 + x, z0 + z));
                    if (dd >= 5) { walls++; if (top[i] != Integer.MIN_VALUE || top[j] != Integer.MIN_VALUE) wetWalls++; }
                    if (dd > maxW) { maxW = dd; mwx = x0 + x; mwz = z0 + z; }
                }
            }
        }
        OUT.get().printf("  ground walls >=5: %d, max %d at (%d,%d)%n", walls, maxW, mwx, mwz);
        return new Stats(water, s2, s3, maxS, a1, a2, maxA, msx, msz, max, maz, walls, maxW, wetWalls);
    }

    /** Steepest fall of the map's ground at a spot, over 16 blocks (--list: a step of 2 on a hillside of 1.5 is a cascade, on 0.5 a level mistake). */
    private static double hillside(ColumnSampler cs, int x, int z) {
        return Math.hypot(cs.smoothGround(x + 8, z) - cs.smoothGround(x - 8, z), cs.smoothGround(x, z + 8) - cs.smoothGround(x, z - 8)) / 16;
    }

    /** Where a scan prints: areas scanned in parallel each fill their own text, so lines of two areas never mix. */
    private static final ThreadLocal<java.io.PrintStream> OUT = ThreadLocal.withInitial(() -> System.out);
    static int SCALE = 1;
    static boolean LIST_ABOVE = false;
    static String PNG = null;

    /** One area to scan, "x0,z0,x1,z1[,name]"; the corners may come in any order and be negative. */
    record Area(int x0, int z0, int x1, int z1, String name) {
        static Area parse(String text) {
            String[] p = text.split(",");
            if (p.length < 4 || p.length > 5) throw new IllegalArgumentException("area '" + text + "' is not x0,z0,x1,z1[,name]");
            int[] v = new int[4];
            for (int i = 0; i < 4; i++) {
                try {
                    v[i] = Integer.parseInt(p[i].trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("area '" + text + "': '" + p[i] + "' is not a whole number");
                }
            }
            int x0 = Math.min(v[0], v[2]), z0 = Math.min(v[1], v[3]);
            return new Area(x0, z0, Math.max(v[0], v[2]), Math.max(v[1], v[3]), p.length > 4 ? p[4] : x0 + "_" + z0);
        }
    }

    /** Stops with one clear line instead of a stack trace (or nothing). */
    private static void fail(String why) {
        System.out.println("RiverScan error: " + why + ". Areas look like -500,0,-300,200,mouth");
        System.exit(2);
    }

    /** --norelief: scan without the bumps and ledges of G1.9.7, whose risers count as ground walls. */
    static boolean NO_RELIEF;
    static int THREADS = Math.min(8, Runtime.getRuntime().availableProcessors());

    public static void main(String[] args) throws Exception {
        long seed = 8675309;
        String out = "build/scan", regions = null;
        java.util.List<String> areas = new java.util.ArrayList<>();
        for (int a = 0; a < args.length; a++) {
            switch (args[a]) {
                case "--norocks" -> com.earthterrain.gen.core.RockField.ENABLED = false;
                case "--novolcanoes" -> com.earthterrain.gen.core.Volcanoes.ENABLED = false;
                case "--nolandhotspots" -> com.earthterrain.gen.core.Volcanoes.LAND_HOTSPOTS = false;
                case "--nocanyons" -> com.earthterrain.gen.core.RockField.CANYONS = false;
                case "--nolakebeds" -> com.earthterrain.gen.core.LakeBeds.ENABLED = false;
                case "--nodeltas" -> com.earthterrain.gen.core.Deltas.ENABLED = false;
                case "--nofjords" -> com.earthterrain.gen.core.Fjords.ENABLED = false;
                case "--seed" -> seed = Long.parseLong(args[++a]);
                case "--norelief" -> NO_RELIEF = true;
                case "--threads" -> THREADS = Integer.parseInt(args[++a]);
                case "--scale" -> SCALE = Integer.parseInt(args[++a]);
                case "--png" -> PNG = args[++a];
                case "--slope" -> com.earthterrain.gen.core.Rivers.MAX_SLOPE = Double.parseDouble(args[++a]);
                case "--cut" -> com.earthterrain.gen.core.Rivers.MAX_CUT = Double.parseDouble(args[++a]);
                case "--chain" -> {
                    String[] q = args[++a].split(",");
                    int x = Integer.parseInt(q[0]), z = Integer.parseInt(q[1]);
                    Source src = new Source(seed, new File(regions != null ? regions : out + "/regions").toPath());
                    ColumnSampler cs = new ColumnSampler(src);
                    int gi = Math.floorDiv(x, 32), gj = Math.floorDiv(z, 32);
                    RegionMaps r = cs.ownerOfCell(gi, gj);
                    var net = cs.network(r);
                    int kp0 = com.earthterrain.gen.core.RiverNetwork.PIECES + 1;
                    int e = -1; double bestD = 1e9;
                    for (int g = 0; g < net.edges(); g++) for (int k = 0; k < kp0; k++) {
                        double dd = Math.hypot(net.path[g * 2 * kp0 + 2 * k] - x, net.path[g * 2 * kp0 + 2 * k + 1] - z);
                        if (dd < bestD) { bestD = dd; e = g; }
                    }
                    // walk upstream along the biggest donor, then print downstream
                    java.util.List<Integer> chain = new java.util.ArrayList<>();
                    for (int g = e, steps = 0; g >= 0 && steps < 40; steps++) {
                        chain.add(0, g);
                        int best = -1; double bf = -1;
                        for (int d = 0; d < net.edges(); d++) if (net.next[d] == g && r.flow[net.cellOfEdge[d]] > bf) { bf = r.flow[net.cellOfEdge[d]]; best = d; }
                        g = best;
                    }
                    for (int g = net.next[e], steps = 0; g >= 0 && steps < 10; g = net.next[g], steps++) chain.add(g);
                    int kp = com.earthterrain.gen.core.RiverNetwork.PIECES + 1;
                    for (int g : chain) {
                        StringBuilder sb = new StringBuilder();
                        for (int k = 0; k < kp; k++) sb.append(String.format(" %.0f/%.0f", net.cap[g * kp + k], net.level[g * kp + k]));
                        System.out.printf("%s edge %d cell (%d,%d) flow %.0f at (%.0f,%.0f): cap/level%s%n", g == e ? "*" : " ", g, r.globalI(net.cellOfEdge[g]), r.globalJ(net.cellOfEdge[g]),
                                r.flow[net.cellOfEdge[g]], net.path[g * 2 * kp], net.path[g * 2 * kp + 1], sb);
                    }
                }
                case "--segs" -> {
                    String[] q = args[++a].split(",");
                    int x = Integer.parseInt(q[0]), z = Integer.parseInt(q[1]), r = Integer.parseInt(q[2]);
                    ColumnSampler cs = new ColumnSampler(new Source(seed, new File(regions != null ? regions : out + "/regions").toPath()));
                    cs.prepareRivers(x, z, x, z);
                    for (double[] g : cs.debugSegments()) {
                        double mx = (g[0] + g[2]) / 2, mz = (g[1] + g[3]) / 2;
                        if (Math.hypot(mx - x, mz - z) > r + g[7]) continue;
                        System.out.printf("seg (%.0f,%.0f)->(%.0f,%.0f) level %.1f->%.1f hw %.1f->%.1f%n", g[0], g[1], g[2], g[3], g[4], g[5], g[6], g[7]);
                    }
                }
                case "--probe" -> {
                    // Grid of columns around a block: water top (with kind S sea, R region river, P plan river, L lake) or ground (g).
                    String[] q = args[++a].split(",");
                    int x = Integer.parseInt(q[0]), z = Integer.parseInt(q[1]), r = q.length > 2 ? Integer.parseInt(q[2]) : 4;
                    ColumnSampler cs = new ColumnSampler(new Source(seed, new File(regions != null ? regions : out + "/regions").toPath()));
                    cs.prepareRivers(x - r, z - r, x + r, z + r);
                    System.out.printf("probe around (%d,%d); rows z, columns x from %d%n", x, z, x - r);
                    for (int zz = z - r; zz <= z + r; zz++) {
                        StringBuilder sb = new StringBuilder(String.format("%6d:", zz));
                        for (int xx = x - r; xx <= x + r; xx++) {
                            ColumnSampler.Column c = new ColumnSampler.Column();
                            cs.sample(xx, zz, c);
                            boolean wet = c.waterTop > c.surfaceY;
                            char k = !wet ? 'g' : c.river ? (c.debugKind == 2 ? 'P' : 'R') : c.lake ? 'L' : 'S';
                            sb.append(String.format(" %3d%c", wet ? c.waterTop : c.surfaceY, k));
                        }
                        System.out.println(sb);
                    }
                    System.out.printf("lake surface at centre %.2f%n", cs.lakeSurfaceAt(x + 0.5, z + 0.5));
                    int ci = Math.floorDiv(x, cs.cellSize()), cj = Math.floorDiv(z, cs.cellSize());
                    System.out.println("cells around (height / lake surface, owner region's maps; river flag, receiver dir):");
                    for (int gj = cj - 2; gj <= cj + 2; gj++) {
                        StringBuilder sb = new StringBuilder(String.format("  j%d:", gj));
                        for (int gi = ci - 2; gi <= ci + 2; gi++) {
                            RegionMaps rr = cs.ownerOfCell(gi, gj);
                            int c = rr.index(gi, gj);
                            int rc = rr.receiver[c];
                            String dir = rc < 0 ? "." : String.format("%+d%+d", rr.globalI(rc) - gi, rr.globalJ(rc) - gj);
                            sb.append(String.format("  i%d %6.1f/%6.1f %s%s", gi, rr.height[c], rr.lakeSurface[c], rr.river[c] != 0 ? "r" : "-", dir));
                        }
                        System.out.println(sb);
                    }
                    for (double[] g : cs.debugSegments()) {
                        double dx = g[2] - g[0], dz = g[3] - g[1], len2 = dx * dx + dz * dz;
                        double t = len2 > 0 ? Math.max(0, Math.min(1, ((x - g[0]) * dx + (z - g[1]) * dz) / len2)) : 0;
                        double d = Math.hypot(g[0] + dx * t - x, g[1] + dz * t - z);
                        if (d > 40 + g[7]) continue;
                        System.out.printf("seg (%.0f,%.0f)->(%.0f,%.0f) level %.1f->%.1f hw %.1f->%.1f dist %.1f%n", g[0], g[1], g[2], g[3], g[4], g[5], g[6], g[7], d);
                    }
                }
                case "--profileSlope" -> com.earthterrain.gen.core.ContinentalPlan.PROFILE_SLOPE = Double.parseDouble(args[++a]);
                case "--profileCut" -> com.earthterrain.gen.core.ContinentalPlan.PROFILE_CUT = Double.parseDouble(args[++a]);
                case "--widthDrop" -> com.earthterrain.gen.core.ContinentalPlan.WIDTH_DROP = Double.parseDouble(args[++a]);
                case "--headShare" -> com.earthterrain.gen.core.ContinentalPlan.HEAD_SHARE = Double.parseDouble(args[++a]);
                case "--profile" -> com.earthterrain.gen.core.ContinentalPlan.PROFILE_CARVING = Double.parseDouble(args[++a]);
                case "--out" -> out = args[++a];
                case "--regions" -> regions = args[++a];
                case "--norivers" -> ColumnSampler.DEBUG_RIVERS = false;
                case "--bankStart" -> ColumnSampler.BANK_START = Double.parseDouble(args[++a]);
                case "--planFill" -> ColumnSampler.PLAN_FILL_FALL = Double.parseDouble(args[++a]);
                case "--rapid" -> com.earthterrain.gen.core.ContinentalPlan.RAPID = Integer.parseInt(args[++a]);
                case "--steepMeander" -> com.earthterrain.gen.core.Rivers.STEEP_MEANDER = Double.parseDouble(args[++a]);
                case "--nodeSnap" -> com.earthterrain.gen.core.Rivers.NODE_SNAP = Double.parseDouble(args[++a]);
                case "--sideSnap" -> com.earthterrain.gen.core.Rivers.SIDE_SNAP = Double.parseDouble(args[++a]);
                case "--oldLevels" -> com.earthterrain.gen.core.ContinentalPlan.UNCROSS = com.earthterrain.gen.core.ContinentalPlan.MEET = false;
                case "--list" -> LIST_ABOVE = true;
                case "--nofalls" -> com.earthterrain.gen.core.Falls.ENABLED = false;
                case "--nostairs" -> com.earthterrain.gen.core.Falls.STAIRS = false;
                case "--nofloodplains" -> Floodplains.ENABLED = false;
                case "--nofallrocks" -> FallRocks.ENABLED = false;
                case "--whystairs" -> com.earthterrain.gen.core.Falls.WHY = System.out::println;
                case "--falls" -> { FallScan.main(new Source(seed, new File(regions != null ? regions : out + "/regions").toPath()), args[++a]); return; }
                case "--plandiag" -> {
                    String[] q = args[++a].split(",");
                    Source src = new Source(seed, new File(regions != null ? regions : out + "/regions").toPath());
                    ColumnSampler cs = new ColumnSampler(src);
                    double x0 = Double.parseDouble(q[0]), z0 = Double.parseDouble(q[1]), x1 = Double.parseDouble(q[2]), z1 = Double.parseDouble(q[3]);
                    for (var sg : com.earthterrain.gen.core.ContinentalPlan.segmentsNear(src.noise()::plan, x0, z0, x1, z1)) {
                        if (Math.max(sg.ax(), sg.bx()) < x0 || Math.min(sg.ax(), sg.bx()) > x1) continue;
                        if (Math.max(sg.az(), sg.bz()) < z0 || Math.min(sg.az(), sg.bz()) > z1) continue;
                        System.out.printf("plan (%.0f,%.0f)->(%.0f,%.0f) flow %.0f hw %.1f%n", sg.ax(), sg.az(), sg.bx(), sg.bz(), sg.flow(), sg.channelHalfWidth());
                        double[] p = sg.path();
                        double[] lvl = sg.channel().level();
                        for (int k = 0; k < p.length / 2; k++) {
                            double g = cs.smoothGround(p[2 * k], p[2 * k + 1]);
                            double pre = com.earthterrain.gen.core.Terrain.heightAt(src.noise(), src.settings(), p[2 * k], p[2 * k + 1], 0);
                            System.out.printf("   k%d (%.0f,%.0f) level %.1f carve %.1f  final ground %.1f  pre-erosion %.1f%n", k, p[2 * k], p[2 * k + 1], lvl[k], k % com.earthterrain.gen.core.ContinentalPlan.CARVE_STEP == 0
                                    ? sg.carveLevel()[k / com.earthterrain.gen.core.ContinentalPlan.CARVE_STEP] : Double.NaN, g, pre);
                        }
                    }
                }
                case "--plan" -> {
                    String[] q = args[++a].split(",");
                    WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
                    for (var sg : com.earthterrain.gen.core.ContinentalPlan.segmentsNear(wn::plan, Double.parseDouble(q[0]), Double.parseDouble(q[1]),
                            Double.parseDouble(q[2]), Double.parseDouble(q[3]))) {
                        if (Math.max(sg.ax(), sg.bx()) < Double.parseDouble(q[0]) || Math.min(sg.ax(), sg.bx()) > Double.parseDouble(q[2])) continue;
                        if (Math.max(sg.az(), sg.bz()) < Double.parseDouble(q[1]) || Math.min(sg.az(), sg.bz()) > Double.parseDouble(q[3])) continue;
                        System.out.printf("plan (%.0f,%.0f)->(%.0f,%.0f) h %.1f->%.1f flow %.0f raw %.1f%n", sg.ax(), sg.az(), sg.bx(), sg.bz(), sg.ha(), sg.hb(), sg.flow(),
                                com.earthterrain.gen.core.Terrain.heightAt(wn, GenSettings.DEFAULT, sg.ax(), sg.az(), 0));
                    }
                }
                default -> {
                    if (args[a].startsWith("--")) fail("unknown option '" + args[a] + "'");
                    areas.add(args[a]);
                }
            }
        }
        Source src = new Source(seed, new File(regions != null ? regions : out + "/regions").toPath());
        java.util.List<Area> todo = new java.util.ArrayList<>();
        try {
            for (String ar : areas) todo.add(Area.parse(ar));
        } catch (IllegalArgumentException e) {
            fail(e.getMessage());
        }
        boolean other = java.util.Arrays.stream(args).anyMatch(s -> s.equals("--chain") || s.startsWith("--plan") || s.equals("--segs") || s.equals("--probe"));
        if (todo.isEmpty() && !other) fail("no area given");
        // Areas run in parallel (--threads, default: cores, at most 8) on one shared region cache; lines print in the given order.
        final String outDir = out;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(Math.max(1, Math.min(THREADS, todo.size())));
        java.util.List<java.util.concurrent.Future<String>> lines = new java.util.ArrayList<>();
        for (Area ar : todo) lines.add(pool.submit(() -> {
            long t = System.nanoTime();
            var text = new java.io.ByteArrayOutputStream();
            OUT.set(new java.io.PrintStream(text, true));
            Stats st = scan(src, ar.x0, ar.z0, ar.x1, ar.z1, new File(PNG != null ? PNG : outDir, ar.name + ".png"));
            return text + String.format("%-10s %s  (%d ms)", ar.name, st, (System.nanoTime() - t) / 1_000_000);
        }));
        try {
            for (var l : lines) System.out.println(l.get());
        } finally {
            pool.shutdownNow();
        }
    }
}
