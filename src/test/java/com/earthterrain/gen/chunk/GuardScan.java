package com.earthterrain.gen.chunk;

import com.earthterrain.gen.underground.WaterGuard;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Headless check of {@link WaterGuard} over many areas (G1.6.1.10): where caves may come closer than 8 blocks to the
 * bed of water within 7 blocks to the side. Arguments: an area file as tools/riverscan-areas.txt.
 */
public final class GuardScan {
    /** Found in one area: pairs of columns too close, the fewest blocks left under a bed, and where (the bed). */
    record Result(int wet, int close, int fewest, int x, int z, long guardNanos) {}

    /** Checks n x n blocks (a multiple of 16) from (x0, z0), which must be divisible by 16. */
    static Result check(RiverScan.Source src, int x0, int z0, int n, boolean ground) {
        int m = 16, w = n + 2 * m;
        int[] top = new int[w * w];
        boolean[] wet = new boolean[w * w];
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int wets = 0;
        for (int bz = 0; bz < w; bz += 16) for (int bx = 0; bx < w; bx += 16) {
            cs.prepareRivers(x0 - m + bx, z0 - m + bz, x0 - m + bx + 15, z0 - m + bz + 15);
            for (int z = bz; z < bz + 16; z++) for (int x = bx; x < bx + 16; x++) {
                cs.sample(x0 - m + x, z0 - m + z, c);
                top[z * w + x] = c.surfaceY;
                if (wet[z * w + x] = c.waterTop > c.surfaceY) wets++;
            }
        }
        int close = 0, fewest = Integer.MAX_VALUE, fx = 0, fz = 0;
        long nanos = 0;
        int[] ownTop = new int[256];
        boolean[] ownWet = new boolean[256];
        for (int bz = 0; bz < n; bz += 16) for (int bx = 0; bx < n; bx += 16) {
            for (int i = 0; i < 256; i++) {
                int q = (m + bz + (i >> 4)) * w + m + bx + (i & 15);
                ownTop[i] = top[q];
                ownWet[i] = wet[q];
            }
            long t0 = System.nanoTime();
            int[] water = WaterGuard.ceilings(cs, x0 + bx, z0 + bz, ownTop, ownWet, ground);
            nanos += System.nanoTime() - t0;
            for (int i = 0; i < 256; i++) {
                int gx = m + bx + (i & 15), gz = m + bz + (i >> 4);
                // Nothing is dug above the column's own ground.
                int lim = Math.min(water[i], top[gz * w + gx]);
                for (int oz = -7; oz <= 7; oz++) for (int ox = -7; ox <= 7; ox++) {
                    int q = (gz + oz) * w + gx + ox;
                    if (!wet[q]) continue;
                    int left = top[q] - lim;
                    if (left < 8) close++;
                    if (left < fewest) {
                        fewest = left;
                        fx = x0 - m + gx + ox;
                        fz = z0 - m + gz + oz;
                    }
                }
            }
        }
        return new Result(wets, close, fewest, fx, fz, nanos);
    }

    public static void main(String[] args) throws Exception {
        Map<Long, RiverScan.Source> sources = new HashMap<>();
        List<String> lines = Files.readAllLines(Path.of(args[0]));
        lines.parallelStream().map(String::trim).filter(l -> !l.isEmpty() && !l.startsWith("#")).forEach(l -> {
            String[] p = l.split("\\s+");
            RiverScan.Source src;
            synchronized (sources) {
                src = sources.computeIfAbsent(Long.parseLong(p[1]), s -> new RiverScan.Source(s, Path.of("build/guardscan-" + s)));
            }
            int x0 = Math.floorDiv(Integer.parseInt(p[2]), 16) * 16, z0 = Math.floorDiv(Integer.parseInt(p[3]), 16) * 16;
            System.out.println("GUARD " + p[0] + " " + p[1] + " " + x0 + "," + z0 + " " + check(src, x0, z0, 496, true) + " water rule only " + check(src, x0, z0, 496, false));
        });
    }
}
