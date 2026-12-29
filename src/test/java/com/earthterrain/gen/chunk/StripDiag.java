package com.earthterrain.gen.chunk;

/**
 * Diagnostic (G1.5.5.27): strips StripTest counts in the 80x70 window round a spot, the raw (sampleCore) columns along
 * the first few, and with -Dmap=1 a text map (# strip, L lake, r river, digits height above water-2).
 * Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.StripDiag --args="seed x z"
 */
public class StripDiag {
    public static void main(String[] a) {
        if (a[0].equals("lakes")) { // "lakes seed n": what StripTest counts at the first n lake shores, to compare two versions
            RiverScan.Source src = RiverScan.Source.shared(Long.parseLong(a[1]));
            StringBuilder b = new StringBuilder();
            int all = 0, over = 0;
            for (SpotFinder.Spot p : SpotFinder.atLeast(Long.parseLong(a[1]), SpotFinder.LAKE_SHORE, Integer.parseInt(a[2]), 3)) {
                int[] n = StripTest.strips(src, p.x() - 40, p.z() - 35, p.x() + 40, p.z() + 35);
                all += n[0];
                if (n[0] > 16) over++;
                b.append(String.format(" %d,%d:%d", p.x(), p.z(), n[0]));
            }
            System.out.println("strips " + all + ", places over 16: " + over + ";" + b);
            return;
        }
        long seed = Long.parseLong(a[0]);
        int px = Integer.parseInt(a[1]), pz = Integer.parseInt(a[2]);
        run(seed, px, pz);
    }

    static void run(long seed, int px, int pz) {
        RiverScan.Source src = new RiverScan.Source(seed, null);
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int x0 = px - 40, z0 = pz - 35, x1 = px + 40, z1 = pz + 35, w = x1 - x0, h = z1 - z0;
        int[] top = new int[w * h], wt = new int[w * h];
        boolean[] lk = new boolean[w * h], rv = new boolean[w * h];
        cs.prepareRivers(x0, z0, x1 - 1, z1 - 1);
        for (int z = z0; z < z1; z++) for (int x = x0; x < x1; x++) {
            cs.sample(x, z, c);
            int i = (z - z0) * w + (x - x0);
            top[i] = c.surfaceY;
            wt[i] = c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
            lk[i] = c.lake; rv[i] = c.river;
        }
        int s = ColumnSampler.STRIP, shown = 0;
        StringBuilder sb = new StringBuilder();
        for (int z = s; z < h - s; z++) for (int x = s; x < w - s; x++) {
            int i = z * w + x;
            if (wt[i] != Integer.MIN_VALUE) continue;
            for (int axis = 0; axis < 2; axis++) {
                int step = axis == 0 ? 1 : w;
                int ai = -1, bi = -1;
                for (int d = 1; d <= s && ai < 0; d++) if (wt[i + d * step] != Integer.MIN_VALUE) ai = i + d * step;
                for (int d = 1; d <= s && bi < 0; d++) if (wt[i - d * step] != Integer.MIN_VALUE) bi = i - d * step;
                if (ai < 0 || bi < 0 || wt[ai] != wt[bi] || top[i] > wt[ai] + 1) continue;
                if (shown < 8) { sb.append("raw:");
                    for (int d = -11; d <= 11; d++) { int rx = x0 + x + (axis == 0 ? d : 0), rz = z0 + z + (axis == 1 ? d : 0);
                        cs.sampleCore(rx, rz, c); sb.append(' ').append(c.surfaceY).append('/').append(c.waterTop == Integer.MIN_VALUE ? "-" : (c.lake ? "L" : c.river ? "R" : "S") + c.waterTop); }
                    sb.append('\n'); }
                if (shown++ < 3) {
                    sb.append("strip ").append(x0 + x).append(',').append(z0 + z).append(" surf ").append(top[i])
                      .append(" water ").append(wt[ai]).append(" axis ").append(axis).append('\n');
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int dx = -5; dx <= 5; dx++) {
                            int j = i + dz * w + dx;
                            String t = wt[j] != Integer.MIN_VALUE ? (lk[j] ? "L" : rv[j] ? "R" : "S") + wt[j] : "." + top[j];
                            sb.append(String.format("%6s", t));
                        }
                        sb.append('\n');
                    }
                }
                break;
            }
        }
        boolean[] st = new boolean[w * h];
        for (int z = s; z < h - s; z++) for (int x = s; x < w - s; x++) { int i = z * w + x; if (wt[i] != Integer.MIN_VALUE) continue;
            for (int axis = 0; axis < 2; axis++) { int step = axis == 0 ? 1 : w; int ai = -1, bi = -1;
                for (int d = 1; d <= s && ai < 0; d++) if (wt[i + d * step] != Integer.MIN_VALUE) ai = i + d * step;
                for (int d = 1; d <= s && bi < 0; d++) if (wt[i - d * step] != Integer.MIN_VALUE) bi = i - d * step;
                if (ai >= 0 && bi >= 0 && wt[ai] == wt[bi] && top[i] <= wt[ai] + 1) st[i] = true; } }
        if (System.getProperty("map") != null) for (int z = 0; z < h; z++) { StringBuilder r = new StringBuilder();
            for (int x = 0; x < w; x++) { int i = z * w + x; r.append(st[i] ? '#' : wt[i] != Integer.MIN_VALUE ? (lk[i] ? 'L' : rv[i] ? 'r' : 's') : (char) ('0' + Math.max(0, Math.min(9, top[i] - 486)))); }
            System.out.println(r); }
        System.out.println(sb + "strips " + shown);
    }
}
