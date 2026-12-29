package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.RockField;
import java.nio.file.Path;

/**
 * Shelves on slopes (G1.9.21) and snow cover (G1.4.9), measured on real block heights.
 * Shelf share: columns on map slopes over 0.5 whose ground over +-2 blocks is near level (a tread). Printed with the
 * G1.9.7 ledges and the G1.9.9 rock benches on and off, so each layer's part shows.
 * Snow share: land columns (sampled every 32 blocks over 12 km) whose surface gets snow blocks at generation.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.ShelfScan --args="seed [old]" (old: snow as before G1.4.9)
 */
public final class ShelfScan {
    static final int N = 192;

    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        boolean old = a.length > 1 && a[1].equals("old");
        Biomes.SNOW_LINE_ON = !old;
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/shelf-regions-" + seed + (old ? "-old" : ""))));
        snow(cs, seed);
        double[][] bins = {{0.5, 0.8}, {0.8, 1.2}};
        for (double[] b : bins) {
            int[] p = DetailMap.find(cs, N, b[0], b[1]);
            if (p == null) { System.out.printf("seed %d slope %.1f-%.1f: no area%n", seed, b[0], b[1]); continue; }
            StringBuilder sb = new StringBuilder();
            for (int v = 0; v < 4; v++) {
                boolean ledges = (v & 1) == 0, rocks = (v & 2) == 0;
                RockField.ENABLED = rocks;
                sb.append(String.format(" %s%s %.1f%%", ledges ? "L" : "-", rocks ? "R" : "-", 100 * shelves(cs, p[0], p[1], ledges)));
            }
            RockField.ENABLED = true;
            System.out.printf("seed %d slope %.1f-%.1f at %d,%d shelf share:%s%n", seed, b[0], b[1], p[0], p[1], sb);
        }
    }

    /** Share of slope columns that are treads. */
    static double shelves(ColumnSampler cs, int x0, int z0, boolean ledges) {
        DetailMap.Area ar = new DetailMap.Area(cs, x0, z0, N, ledges);
        cs.smallRelief = true;
        int slope = 0, flat = 0;
        for (int z = 2; z < N - 2; z++) for (int x = 2; x < N - 2; x++) {
            int i = z * N + x;
            if (ar.kind[i] != 0 || ar.slope[i] < 0.5) continue;
            slope++;
            int dx = Math.abs(ar.y[i + 2] - ar.y[i - 2]), dz = Math.abs(ar.y[i + 2 * N] - ar.y[i - 2 * N]);
            if (dx + dz <= 1) flat++;
        }
        return slope == 0 ? 0 : (double) flat / slope;
    }

    /** Share of land columns with snow ground at generation, and the lowest such column's Y. */
    static void snow(ColumnSampler cs, long seed) {
        ColumnSampler.Column c = new ColumnSampler.Column();
        int land = 0, snow = 0, minY = Integer.MAX_VALUE, low = 0;
        for (int z = -6144; z < 6144; z += 32) for (int x = -6144; x < 6144; x += 32) {
            cs.sample(x, z, c);
            if (c.waterTop > c.surfaceY || c.surfaceY <= 63) continue;
            land++;
            if (Biomes.snowy(c.biome) && c.temp < 0.2 && c.slope < 1.05 && c.height > 120) {
                snow++;
                minY = Math.min(minY, c.surfaceY);
                if (c.surfaceY < 800) low++;
            }
        }
        System.out.printf("seed %d snow ground: %.1f%% of land (%d of %d), %d below Y 800, lowest Y %d%n", seed,
                100.0 * snow / Math.max(1, land), snow, land, low, minY == Integer.MAX_VALUE ? 0 : minY);
    }
}
