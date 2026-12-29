package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.RockField;
import java.nio.file.Path;

/**
 * Rock at the surface (G1.9.23, G1.9.24), before and after, on real block heights.
 * Sandstone: land columns every 32 blocks over 12 km whose exposed blocks (top, plus the face a steep column shows)
 * hold sandstone, in deserts/badlands and elsewhere.
 * Shelves: in 32x32 patches every 768 blocks on slopes over 0.5, the share of slope columns that are treads (ground
 * near level over +-2 blocks), by the rock at the surface: layered beds, chalk, basement/volcanic.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.RockSurfaceScan --args="seed"
 */
public final class RockSurfaceScan {
    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/rocksurface-regions-" + seed));
        ColumnSampler cs = new ColumnSampler(src);
        for (int v = 0; v < 2; v++) {
            boolean on = v == 1;
            RockField.BY_ROCK = on;
            System.out.printf("seed %d %s: %s | %s%n", seed, on ? "after " : "before", sand(cs, src), shelves(cs, src));
        }
    }

    static String sand(ColumnSampler cs, RiverScan.Source src) {
        RockField rf = new RockField(src.wn);
        ColumnSampler.Column c = new ColumnSampler.Column();
        cs.smallRelief = true;
        int[] land = new int[2], hit = new int[2];
        for (int z = -6144; z < 6144; z += 32) for (int x = -6144; x < 6144; x += 32) {
            cs.sample(x, z, c);
            if (c.waterTop > c.surfaceY || c.surfaceY <= 63) continue;
            int d = c.biome == BiomeId.DESERT || c.biome == BiomeId.BADLANDS ? 0 : 1;
            land[d]++;
            double sl = Math.max(c.slope, c.faceSlope);
            // Bare rock where Surface makes it (faces from slope 1, ledge risers), in dry ground (Surface.DRY).
            if (!(sl > 1.0 || c.ledge) || c.rain + 0.03 * src.wn.surface.noise(x / 60.0 - 20, z / 60.0 + 70) >= 0.22) continue;
            rf.column(x, z);
            int cover = RockField.sandCover(d == 0, sl);
            int face = (int) Math.min(16, 1 + 2 * Math.max(c.slope, c.faceSlope));
            for (int k = 0; k < face; k++) if (k >= cover && rf.rock(c.surfaceY - k) == RockField.SANDSTONE && rf.layer(c.surfaceY - k) != com.earthterrain.gen.core.Strata.STONE) { hit[d]++; break; }
        }
        return String.format("exposed sandstone desert %d/%d, elsewhere %d/%d", hit[0], land[0], hit[1], land[1]);
    }

    static String shelves(ColumnSampler cs, RiverScan.Source src) {
        RockField rf = new RockField(src.wn);
        ColumnSampler.Column c = new ColumnSampler.Column();
        cs.smallRelief = true;
        int n = 36;
        int[] slope = new int[3], flat = new int[3];
        int[] y = new int[n * n];
        double[] sl = new double[n * n];
        for (int pz = -6144; pz < 6144; pz += 768) for (int px = -6144; px < 6144; px += 768) {
            cs.sample(px + n / 2, pz + n / 2, c);
            if (c.slope < 0.5 || c.waterTop > c.surfaceY) continue;
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                cs.sample(px + i, pz + j, c);
                y[j * n + i] = c.waterTop > c.surfaceY ? Integer.MIN_VALUE : c.surfaceY;
                sl[j * n + i] = c.slope;
            }
            for (int j = 2; j < n - 2; j++) for (int i = 2; i < n - 2; i++) {
                int q = j * n + i;
                if (y[q] == Integer.MIN_VALUE || sl[q] < 0.5) continue;
                int e = y[q + 2], w = y[q - 2], so = y[q + 2 * n], no = y[q - 2 * n];
                if (e == Integer.MIN_VALUE || w == Integer.MIN_VALUE || so == Integer.MIN_VALUE || no == Integer.MIN_VALUE) continue;
                rf.column(px + i, pz + j);
                int r = rf.rock(y[q]);
                int b = r == RockField.CHALK ? 1 : r == RockField.BASEMENT || r == RockField.VOLCANIC ? 2 : 0;
                slope[b]++;
                if (Math.abs(e - w) + Math.abs(so - no) <= 1) flat[b]++;
            }
        }
        String[] names = {"layered", "chalk", "hard"};
        StringBuilder sb = new StringBuilder("shelf share");
        for (int b = 0; b < 3; b++) sb.append(String.format(" %s %.1f%% (%d)", names[b], slope[b] == 0 ? 0 : 100.0 * flat[b] / slope[b], slope[b]));
        return sb.toString();
    }
}
