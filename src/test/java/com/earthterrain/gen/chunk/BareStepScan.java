package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import java.nio.file.Path;
import java.util.*;

/**
 * Ground steps of 5 or more blocks between neighbouring dry columns, and what they are made of (G4.1.1.3): the fall of the map's
 * smooth ground over the same block, the map cells' own fall, and how far the nearest river is.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BareStepScan --args="seed x0,z0,x1,z1 ..."; "list" before the areas prints every step, "parts" counts again without small relief, then also without cliffs.
 */
public final class BareStepScan {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/steps-" + seed));
        boolean list = false, parts = false;
        for (int k = 1; k < a.length; k++) {
            if (a[k].equals("list")) { list = true; continue; }
            if (a[k].equals("parts")) { parts = true; continue; }
            int[] p = Arrays.stream(a[k].split(",")).mapToInt(Integer::parseInt).toArray();
            scan(src, p[0], p[1], p[2], p[3], list);
            if (!parts) continue;
            RELIEF = false; System.out.print("without small relief: "); scan(src, p[0], p[1], p[2], p[3], false);
            com.earthterrain.gen.core.RockField.ENABLED = false; System.out.print("and without cliffs in the rock: "); scan(src, p[0], p[1], p[2], p[3], false);
            RELIEF = true; com.earthterrain.gen.core.RockField.ENABLED = true;
        }
    }

    private static boolean RELIEF = true;

    static int scan(RiverScan.Source src, int x0, int z0, int x1, int z1, boolean list) {
        int w = x1 - x0 + 1, h = z1 - z0 + 1;
        int[] y = new int[w * h];
        boolean[] wet = new boolean[w * h];
        double[] e = new double[w * h], g = new double[w * h];
        byte[] kind = new byte[w * h];
        String[] rock = new String[w * h];
        com.earthterrain.gen.core.RockField rf = new com.earthterrain.gen.core.RockField(src.wn);
        ColumnSampler cs = new ColumnSampler(src);
        cs.smallRelief = RELIEF;
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            cs.prepareRivers(cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15);
            for (int k = 0; k < 256; k++) {
                int x = cx * 16 + k % 16, z = cz * 16 + k / 16;
                if (x < x0 || z < z0 || x > x1 || z > z1) continue;
                int i = (z - z0) * w + x - x0;
                cs.sample(x, z, c);
                y[i] = c.surfaceY; wet[i] = c.waterTop > c.surfaceY || c.nearFall;
                e[i] = cs.edgeForTests(); g[i] = cs.groundForTests(x, z);
                kind[i] = (byte) (c.lip != 0 ? 1 : c.ledge ? 2 : 0);
                if (list) {
                    rf.column(x, z);
                    double desert = com.earthterrain.gen.core.RockField.desert(c.temp, c.rain);
                    rock[i] = String.format(Locale.ROOT, "slope %.2f rock %d shelves %.2f desert %.2f t%.2f r%.2f%s", c.slope, rf.rock(c.surfaceY), rf.shelfWeight(c.height, desert), desert, c.temp, c.rain, c.ledge ? " ledge" : "");
                }
            }
        }
        int[] by = new int[3];
        int maxGround = 0, steps = 0, river = 0, max = 0;
        double smooth = 0, map = 0, steepest = 0;
        Map<String, Integer> cells = new TreeMap<>();
        for (int i = 0; i < w * h; i++) for (int d : new int[]{1, w}) {
            if (d == 1 && i % w == w - 1 || i + d >= w * h || wet[i] || wet[i + d]) continue;
            int s = Math.abs(y[i] - y[i + d]);
            steepest = Math.max(steepest, Math.abs(g[i] - g[i + d]));
            if (s < 5) continue;
            int x = x0 + i % w, z = z0 + i / w;
            int gi = Math.floorDiv(x - 16, 32), gj = Math.floorDiv(z - 16, 32);
            float cell = 0;
            try {
                RegionMaps m = src.region(cs.ownerRegion(x, z)[0], cs.ownerRegion(x, z)[1]);
                int q = m.index(gi, gj);
                for (int o : new int[]{0, 1}) cell = Math.max(cell, d == 1 ? Math.abs(m.height[q + o * m.n + 1] - m.height[q + o * m.n]) : Math.abs(m.height[q + o + m.n] - m.height[q + o]));
            } catch (RuntimeException ex) { /* outside the map */ }
            int why = kind[i] == 1 || kind[i + d] == 1 ? 1 : Math.max(kind[i], kind[i + d]);
            by[why]++; if (why == 0) maxGround = Math.max(maxGround, s);
            steps++; max = Math.max(max, s);
            if (e[i] < 200) river++;
            smooth += Math.abs(g[i] - g[i + d]); map += cell / 32;
            cells.merge((gi * 32 + 32) + "," + (gj * 32 + 32), 1, Integer::sum);
            if (list) System.out.printf(Locale.ROOT, "    %s %d at %d,%d y%d (smooth ground y%d) smooth %.2f cells %.2f river %.0f %s%n", new String[]{"ground", "lip", "ledge"}[why], s, x, z, y[i], (int) (63 + g[i]), Math.abs(g[i] - g[i + d]), cell / 32, e[i] > 1e6 ? 9999 : e[i], rock[i]);
        }
        System.out.printf(Locale.ROOT, "%d,%d..%d,%d: steps>=5 %d, max %d (rock lips %d, ledges %d, the ground itself %d, max %d); mean smooth ground %.2f, map cells %.2f; within 200 of a river %d; steepest smooth %.2f; in %d cells %s%n",
                x0, z0, x1, z1, steps, max, by[1], by[2], by[0], maxGround, smooth / Math.max(1, steps), map / Math.max(1, steps), river, steepest, cells.size(), cells.size() > 30 ? "" : cells);
        return steps;
    }
}
