package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Finds lakes that guard the rim rule of G1.9.31 well (for {@link LakeBankTest}): places where a river runs 5+ blocks below a lake close
 * by, scanned with {@link LakeBankDiag} without the rule and, where that leaves dry faces, with it. Goes through the regions a cache folder
 * already has, so it makes few new ones. Args: seed, cache folder of the seed ({@code .../region-cache/<seed>}), most seconds, threads,
 * then optionally rx rz per region to look at instead.
 */
public final class LakeWallSearch {
    private static final int HALF = 64;

    record Spot(int x, int z, double below, int bad, int good, int lake) {}

    public static void main(String[] a) throws Exception {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), new File(a[1]).toPath());
        long end = System.nanoTime() + Long.parseLong(a[2]) * 1_000_000_000L;
        int threads = Integer.parseInt(a[3]);
        List<int[]> regions = new ArrayList<>();
        for (int q = 4; q + 1 < a.length; q += 2) regions.add(new int[]{Integer.parseInt(a[q]), Integer.parseInt(a[q + 1])});
        if (regions.isEmpty()) {
            File[] files = RegionCache.folder(new File(a[1]).toPath()).toFile().listFiles((d, n) -> n.matches("r\\.-?\\d+\\.-?\\d+\\.bin"));
            java.util.Set<String> have = new java.util.HashSet<>();
            for (File f : files) have.add(f.getName());
            // Only regions whose neighbours are there too: anything else would be generated first.
            for (File f : files) {
                String[] p = f.getName().split("\\.");
                int rx = Integer.parseInt(p[1]), rz = Integer.parseInt(p[2]);
                boolean all = true;
                for (int d = 0; d < 9; d++) all &= have.contains("r." + (rx + d % 3 - 1) + "." + (rz + d / 3 - 1) + ".bin");
                if (all) regions.add(new int[]{rx, rz});
            }
        }
        System.out.println(regions.size() + " regions");
        List<Spot> found = java.util.Collections.synchronizedList(new ArrayList<>());
        int[] done = new int[3];
        java.util.concurrent.ForkJoinPool pool = new java.util.concurrent.ForkJoinPool(threads);
        pool.submit(() -> IntStream.range(0, regions.size()).parallel().forEach(q -> {
            if (System.nanoTime() > end) return;
            for (double[] c : candidates(src, regions.get(q)[0], regions.get(q)[1])) {
                if (System.nanoTime() > end) return;
                int x = (int) c[0], z = (int) c[1];
                synchronized (done) { done[1]++; }
                if (!acts(src, x, z)) continue;
                int[] bad = faces(src, x, z, false);
                synchronized (done) { done[2]++; }
                if (bad[0] >= 5) found.add(new Spot(x, z, c[2], bad[0], faces(src, x, z, true)[0], bad[1]));
            }
            synchronized (done) { done[0]++; }
        })).get();
        found.sort((p, q) -> q.bad - q.good - p.bad + p.good);
        System.out.println(done[0] + " regions finished, " + done[1] + " places, the rule acts at " + done[2]);
        for (Spot s : found.subList(0, Math.min(25, found.size())))
            System.out.printf("(%d,%d) river %.1f below: %d faces without the rule, %d with it, %d lake columns%n", s.x, s.z, s.below, s.bad, s.good, s.lake);
    }

    /** Places in the region's own cells with a river 4+ below a lake within 3 cells, 60 blocks apart. */
    private static List<double[]> candidates(RiverScan.Source src, int rx, int rz) {
        RegionMaps m = src.region(rx, rz);
        RiverNetwork net = new ColumnSampler(src).network(m);
        int kp = RiverNetwork.PIECES + 1, lo = m.margin, hi = m.n - m.margin;
        List<double[]> all = new ArrayList<>(), out = new ArrayList<>();
        for (int e = 0; e < net.edges(); e++) {
            int c = net.cellOfEdge[e], i = c % m.n, j = c / m.n;
            if (i < lo || j < lo || i >= hi || j >= hi || m.isLake(c)) continue;
            double below = 0;
            for (int dj = -3; dj <= 3; dj++) for (int di = -3; di <= 3; di++) {
                int o = (j + dj) * m.n + i + di;
                if (m.isLake(o)) below = Math.max(below, m.lakeSurface[o] - net.level[e * kp]);
            }
            if (below >= 4) all.add(new double[]{m.originX + (i + 0.5) * m.cellSize, m.originZ + (j + 0.5) * m.cellSize, below});
        }
        all.sort((p, q) -> Double.compare(q[2], p[2]));
        for (double[] p : all) if (out.stream().noneMatch(o -> Math.hypot(o[0] - p[0], o[1] - p[1]) < 60)) out.add(p);
        return out;
    }

    /** Whether the rule moves the ground by 4+ blocks anywhere near a place: every third column, so most places cost little. */
    private static boolean acts(RiverScan.Source src, int x, int z) {
        ColumnSampler cs = new ColumnSampler(src);
        cs.smallRelief = false;
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int bz = z - 48; bz < z + 48; bz += 16) for (int bx = x - 48; bx < x + 48; bx += 16) {
            cs.prepareRivers(bx, bz, bx + 15, bz + 15);
            for (int dz = 1; dz < 16; dz += 3) for (int dx = 1; dx < 16; dx += 3) {
                cs.rimBank = true;
                cs.sample(bx + dx, bz + dz, c);
                int with = c.surfaceY;
                cs.rimBank = false;
                cs.sample(bx + dx, bz + dz, c);
                if (Math.abs(c.surfaceY - with) >= 4) return true;
            }
        }
        return false;
    }

    /** Dry faces of 5+ within 12 blocks of lake water in a window round a place, and its lake columns. */
    private static int[] faces(RiverScan.Source src, int x, int z, boolean rule) {
        ColumnSampler cs = new ColumnSampler(src);
        cs.smallRelief = false;
        cs.rimBank = rule;
        int w = 2 * HALF, lakes = 0, faces = 0;
        int[] top = new int[w * w];
        byte[] kind = new byte[w * w];
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int bz = 0; bz < w; bz += 16) for (int bx = 0; bx < w; bx += 16) {
            cs.prepareRivers(x - HALF + bx, z - HALF + bz, x - HALF + bx + 15, z - HALF + bz + 15);
            for (int dz = bz; dz < bz + 16; dz++) for (int dx = bx; dx < bx + 16; dx++) {
                cs.sample(x - HALF + dx, z - HALF + dz, c);
                boolean wet = c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY;
                top[dz * w + dx] = wet ? c.waterTop : c.surfaceY;
                kind[dz * w + dx] = (byte) (wet ? c.lake ? 2 : 1 : 0);
                if (wet && c.lake) lakes++;
            }
        }
        for (int dz = 0; dz < w - 1; dz++) for (int dx = 0; dx < w - 1; dx++) for (int s : new int[]{1, w}) {
            int i = dz * w + dx;
            if (kind[i] != 0 || kind[i + s] != 0 || Math.abs(top[i] - top[i + s]) < 5) continue;
            boolean near = false;
            for (int b = Math.max(0, dz - 12); b <= Math.min(w - 1, dz + 12) && !near; b++)
                for (int q = Math.max(0, dx - 12); q <= Math.min(w - 1, dx + 12) && !near; q++) near = kind[b * w + q] == 2;
            if (near) faces++;
        }
        return new int[]{faces, lakes};
    }
}
