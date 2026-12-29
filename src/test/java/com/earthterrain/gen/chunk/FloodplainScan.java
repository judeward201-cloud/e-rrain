package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Levees, backswamps and oxbow lakes beside big slow rivers (G1.7.1). */
public final class FloodplainScan {
    /**
     * "reaches seed rx0,rz0,rx1,rz1": the land beside wide rivers. "count seed rx0,rz0,rx1,rz1": how much there is of each kind and
     * where. "map seed out.png x0,z0,size ...": before and after ("extras": only bars and splays differ), block for block (light brown: levee, dark: swamp).
     * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.FloodplainScan --args="count 42 0,0,1,1"
     */
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[1]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        Oxbows.WHY = System.out::println;
        if (a[0].equals("delta")) { // floodplain columns on a delta's new land, over 4 km round a point
            int[] p = Arrays.stream(a[2].split(",")).mapToInt(Integer::parseInt).toArray();
            var near = src.noise().deltas.near(p[0] - 2048, p[1] - 2048, p[0] + 2048, p[1] + 2048);
            int[] sum = java.util.stream.IntStream.range(0, 32 * 32).parallel().mapToObj(q -> {
                ColumnSampler cs = new ColumnSampler(src);
                ColumnSampler.Column c = new ColumnSampler.Column();
                int x0 = p[0] - 2048 + q % 32 * 128, z0 = p[1] - 2048 + q / 32 * 128;
                int[] n = new int[5];
                cs.prepareRivers(x0, z0, x0 + 127, z0 + 127);
                for (int z = z0; z < z0 + 128; z += 8) for (int x = x0; x < x0 + 128; x += 8) {
                    boolean ok = sample(cs, x, z, c), on = false;
                    for (var d : near) on |= d.sediment(x, z) > 0.3;
                    boolean flood = ok && (cs.floodplains.levee > 0 || cs.floodplains.swamp > 0 || cs.floodplains.water != Integer.MIN_VALUE);
                    if (on) n[0]++;
                    if (on && flood) n[1]++;
                    if (!on && c.levee) n[2]++;
                    if (!on && ok && cs.floodplains.swamp > 0.4) n[3]++;
                }
                return n;
            }).reduce(new int[5], (u, v) -> { int[] w = new int[5]; for (int i = 0; i < 5; i++) w[i] = u[i] + v[i]; return w; });
            System.out.println("delta near " + a[2] + ": columns (1 in 64) on its land " + sum[0] + ", of them with floodplain features " + sum[1] + "; elsewhere levee " + sum[2] + ", backswamp " + sum[3]);
            return;
        }
        if (a[0].equals("steps")) { // where steps of 3 or more on dry ground are, by the height over the river: before, after
            for (int k = 2; k < a.length; k++) {
                int[] p = Arrays.stream(a[k].split(",")).mapToInt(Integer::parseInt).toArray();
                int[][] n = new int[2][8];
                for (int side = 0; side < 2; side++) {
                    Floodplains.ENABLED = side == 1;
                    ColumnSampler cs = new ColumnSampler(src);
                    ColumnSampler.Column c = new ColumnSampler.Column();
                    cs.prepareRivers(p[0], p[1], p[0] + p[2], p[1] + p[2]);
                    int[] row = new int[p[2]];
                    for (int z = 0; z < p[2]; z++) for (int x = 0, last = -999; x < p[2]; x++) {
                        cs.sample(p[0] + x, p[1] + z, c);
                        int y = c.waterTop > c.surfaceY ? -999 : c.surfaceY, up = z > 0 ? row[x] : -999, river = cs.riverTop();
                        for (int o : new int[] {last, up}) if (y > -999 && o > -999 && Math.abs(y - o) > 2) { int q = Math.max(0, Math.min(7, (Math.min(y, o) - river) / 4 + 1)); if (side == 1 && q == 1 && n[1][1] % 12 == 0) System.out.println("  step at " + (p[0] + x) + "," + (p[1] + z) + " " + y + " beside " + o + " river " + river + " edge " + cs.riverDistance() + " " + c.biome + " pond " + c.pond); n[side][q]++; }
                        last = row[x] = y;
                    }
                }
                System.out.println(a[k] + " steps from under the river's level up, by 4: before " + Arrays.toString(n[0]) + " after " + Arrays.toString(n[1]));
            }
            return;
        }
        if (a[0].equals("map") || a[0].equals("extras")) { map(src, a); return; }
        int[] r = Arrays.stream(a[2].split(",")).mapToInt(Integer::parseInt).toArray();
        int w = r[2] - r[0] + 1;
        java.util.stream.IntStream.range(0, w * (r[3] - r[1] + 1)).parallel().forEach(k -> {
            if (a[0].equals("time")) time(src, r[0] + k % w, r[1] + k / w); else if (a[0].equals("bars")) bars(src, r[0] + k % w, r[1] + k / w); else if (a[0].equals("oxbows")) oxbows(src, r[0] + k % w, r[1] + k / w); else if (a[0].equals("count")) count(src, r[0] + k % w, r[1] + k / w); else reaches(src, r[0] + k % w, r[1] + k / w);
        });
    }

    /** Samples a column; true if the floodplain's state in {@code cs.floodplains} belongs to it. */
    private static boolean sample(ColumnSampler cs, int x, int z, ColumnSampler.Column c) {
        if (cs.floodplains == null) cs.floodplains = new Floodplains(cs);
        Floodplains f = cs.floodplains;
        f.water = Integer.MIN_VALUE; f.levee = f.swamp = 0; f.oxbow = false;
        cs.sampleCore(x, z, c);
        return !c.river;
    }

    /** "time seed r": how long finding a region's oxbow lakes and splays takes, eight times over (run it for one region at a time). */
    private static void time(RiverScan.Source src, int rx, int rz) {
        ColumnSampler cs = new ColumnSampler(src);
        cs.network(cs.region(rx, rz));
        Oxbows.WHY = null;
        StringBuilder b = new StringBuilder(String.format("seed %d region %d,%d: ms", src.seed(), rx, rz));
        Oxbows.Found f = null;
        for (int k = 0; k < 8; k++) {
            long t = System.nanoTime();
            f = Oxbows.again(new ColumnSampler(src), rx, rz);
            b.append(String.format(" %.0f", (System.nanoTime() - t) / 1e6));
        }
        System.out.println(b + "; lakes " + f.lakes().size() + ", splays " + f.splays().size());
    }

    /** "bars seed rx0,rz0,rx1,rz1": bars and splays of a region, with the best places, and how sharply its wide rivers bend. */
    private static void bars(RiverScan.Source src, int rx, int rz) {
        ColumnSampler one = new ColumnSampler(src);
        int rb = src.settings().regionSize(), T = 128, m = rb / T;
        List<double[]> tiles = java.util.stream.IntStream.range(0, m * m).parallel().mapToObj(q -> {
            int x0 = rx * rb + q % m * T, z0 = rz * rb + q / m * T;
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.prepareRivers(x0, z0, x0 + T - 1, z0 + T - 1);
            double point = 0, island = 0;
            int[] bends = new int[6];
            int wide = 0, broad = 0;
            for (double[] v : cs.barValues()) {
                if (v[5] < x0 || v[5] >= x0 + T || v[6] < z0 || v[6] >= z0 + T || v[4] < RiverBars.WIDE_LO) continue;
                wide++;
                if (v[4] > RiverBars.BROAD_LO) broad++;
                bends[(int) Math.min(5, Math.abs(v[3]) / 0.05)]++;
                if (Math.abs(v[0]) > 0.5) point++;
                if (v[1] > 0.5) island++;
            }
            int dry = 0, shoal = 0, sand = 0;
            if (point + island > 0 || Oxbows.near(cs).splays().size() > 0) for (int z = z0; z < z0 + T; z += 2) for (int x = x0; x < x0 + T; x += 2) {
                cs.sample(x, z, c);
                if (c.bar) { if (c.waterTop > c.surfaceY) shoal++; else dry++; }
                if (c.splay > 0.4) sand++;
            }
            return new double[] {x0, z0, point, island, 4 * dry, 4 * shoal, 4 * sand, wide, broad, bends[0], bends[1], bends[2], bends[3], bends[4], bends[5]};
        }).toList();
        double[] sum = new double[15];
        for (double[] t : tiles) for (int k = 2; k < 15; k++) sum[k] += t[k];
        StringBuilder b = new StringBuilder(String.format("seed %d region %d,%d: river points %.0f (broad %.0f), with a point bar %.0f, an island %.0f; bends by 0.05: %s; dry bar %.0f blocks in %d tiles of 128, shoal %.0f, splay sand %.0f%n  splays:",
                src.seed(), rx, rz, sum[7], sum[8], sum[2], sum[3], Arrays.toString(Arrays.copyOfRange(sum, 9, 15)), sum[4], tiles.stream().filter(t -> t[4] > 100).count(), sum[5], sum[6]));
        for (Splays.Splay s : Oxbows.found(one, rx, rz).splays()) b.append(String.format(" (%.0f,%.0f) long %.0f;", s.x() + s.ux() * s.length() / 2, s.z() + s.uz() * s.length() / 2, s.length()));
        b.append("\n  most dry bar:");
        tiles.stream().sorted(java.util.Comparator.comparingDouble(t -> -t[4])).limit(5).forEach(t -> b.append(String.format(" (%.0f,%.0f) %.0f [point %.0f island %.0f];", t[0] + 64, t[1] + 64, t[4], t[2], t[3])));
        System.out.println(b);
    }

    private record Spot(int x, int z, int levee, int swamp, int pool, int biome) {}

    private static void count(RiverScan.Source src, int rx, int rz) {
        ColumnSampler one = new ColumnSampler(src);
        RegionMaps m = one.region(rx, rz);
        RiverNetwork net = one.network(m);
        int kp = RiverNetwork.PIECES + 1, T = 256;
        java.util.Set<Long> tiles = new java.util.TreeSet<>();
        for (int e = 0; e < net.edges(); e++) {
            int c = net.cellOfEdge[e];
            if (Math.floorDiv(m.globalI(c), m.inner) != rx || Math.floorDiv(m.globalJ(c), m.inner) != rz || net.drawWidth[e * kp] < Floodplains.WIDE_LO) continue;
            for (int d = 0; d < 9; d++) tiles.add(((long) Math.floorDiv((int) net.path[e * 2 * kp] + 150 * (d % 3 - 1), T) << 32) ^ (Math.floorDiv((int) net.path[e * 2 * kp + 1] + 150 * (d / 3 - 1), T) & 0xffffffffL));
        }
        java.util.List<Spot> spots = tiles.parallelStream().map(k -> {
            int x0 = (int) (k >> 32) * T, z0 = (int) (long) k * T;
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.prepareRivers(x0, z0, x0 + T - 1, z0 + T - 1);
            int l = 0, s = 0, p = 0, b = 0;
            for (int z = z0; z < z0 + T; z += 4) for (int x = x0; x < x0 + T; x += 4) {
                if (!sample(cs, x, z, c)) continue;
                if (c.levee) l++;
                if (cs.floodplains.swamp > 0.4) s++;
                if (cs.floodplains.water != Integer.MIN_VALUE && !cs.floodplains.oxbow) p++;
                if (c.biome == com.earthterrain.gen.core.BiomeId.SWAMP || c.biome == com.earthterrain.gen.core.BiomeId.MANGROVE_SWAMP) b++;
            }
            return new Spot(x0, z0, 16 * l, 16 * s, 16 * p, 16 * b);
        }).toList();
        System.out.printf("seed %d region %d,%d: %d tiles of 256 beside wide rivers; levee in %d (%d blocks), backswamp in %d (%d blocks, %d under water), swamp biome %d%n", src.seed(), rx, rz, spots.size(),
                spots.stream().filter(s -> s.levee > 1000).count(), spots.stream().mapToInt(Spot::levee).sum(), spots.stream().filter(s -> s.swamp > 1000).count(),
                spots.stream().mapToInt(Spot::swamp).sum(), spots.stream().mapToInt(Spot::pool).sum(), spots.stream().mapToInt(Spot::biome).sum());
        spots.stream().sorted(java.util.Comparator.comparingInt((Spot s) -> -Math.min(s.levee, 3 * s.pool))).limit(4).forEach(s -> System.out.printf("  best at (%d,%d): levee %d, backswamp %d, pools %d, swamp biome %d%n", s.x, s.z, s.levee, s.swamp, s.pool, s.biome));
        oxbows(src, rx, rz);
    }

    private static void oxbows(RiverScan.Source src, int rx, int rz) {
        long t = System.nanoTime();
        ColumnSampler one = new ColumnSampler(src);
        var lakes = Oxbows.of(one, rx, rz);
        StringBuilder b = new StringBuilder(String.format("seed %d region %d,%d: %d oxbow lakes (%d ms):", src.seed(), rx, rz, lakes.size(), (System.nanoTime() - t) / 1_000_000));
        for (Oxbows.Lake l : lakes) b.append(String.format(" (%.0f,%.0f) long %.0f top %.0f;", l.x()[l.x().length / 2], l.z()[l.x().length / 2], l.length(), l.top()));
        System.out.println(b);
    }

    private static void map(RiverScan.Source src, String[] a) throws Exception {
        int rows = a.length - 3, n = Integer.parseInt(a[3].split(",")[2]);
        var im = new java.awt.image.BufferedImage(2 * n + 4, rows * (n + 4), java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int r = 0; r < rows; r++) {
            int[] p = Arrays.stream(a[3 + r].split(",")).mapToInt(Integer::parseInt).toArray();
            for (int side = 0; side < 2; side++) {
                if (a[0].equals("extras")) RiverBars.ENABLED = Splays.ENABLED = side == 1; else Floodplains.ENABLED = side == 1;
                int[] y = new int[n * n], col = new int[n * n];
                int T = 64, tn = (n + T - 1) / T;
                java.util.stream.IntStream.range(0, tn * tn).parallel().forEach(q -> {
                  int tx = q % tn * T, tz = q / tn * T;
                  ColumnSampler cs = new ColumnSampler(src);
                  ColumnSampler.Column c = new ColumnSampler.Column();
                  cs.prepareRivers(p[0] + tx, p[1] + tz, p[0] + tx + T - 1, p[1] + tz + T - 1);
                  for (int z = tz; z < Math.min(n, tz + T); z++) for (int x = tx; x < Math.min(n, tx + T); x++) {
                    cs.sample(p[0] + x, p[1] + z, c);
                    boolean wet = c.waterTop > c.surfaceY;
                    y[z * n + x] = wet ? c.waterTop : c.surfaceY;
                    col[z * n + x] = c.bar ? wet ? 0x5A8CC8 : c.barGravel > 0.5 ? 0xA8A49C : 0xE6D8A0 : c.splay > 0.4 && !wet ? 0xE8C878 : wet ? c.lake ? 0x3C96C8 : 0x2850BE : switch (c.biome) {
                        case SWAMP, MANGROVE_SWAMP, BOREAL_BOG -> 0x5A6E46;
                        default -> c.levee ? 0xC8AF82 : 0xAABE8C;
                    };
                  }
                });
                for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
                    int i = z * n + x, w = y[z * n + Math.max(0, x - 1)], u = y[Math.max(0, z - 1) * n + x];
                    double l = Math.max(0.35, Math.min(1.3, 0.92 + 0.13 * (y[i] - w) + 0.13 * (y[i] - u)));
                    int rgb = 0;
                    for (int q = 16; q >= 0; q -= 8) rgb = rgb << 8 | (int) Math.min(255, (col[i] >> q & 255) * l);
                    im.setRGB(side * (n + 4) + x, r * (n + 4) + z, rgb);
                }
            }
        }
        Floodplains.ENABLED = RiverBars.ENABLED = Splays.ENABLED = true;
        javax.imageio.ImageIO.write(im, "png", new java.io.File(a[2]));
    }

    /** The land beside wide rivers: height over the water at some distances from the edge, by the river's slope. */
    private static void reaches(RiverScan.Source src, int rx, int rz) {
        ColumnSampler cs = new ColumnSampler(src);
        RegionMaps m = cs.region(rx, rz);
        RiverNetwork net = cs.network(m);
        int kp = RiverNetwork.PIECES + 1;
        int[] dist = {10, 30, 60, 100, 150};
        int[][] n = new int[4][3];
        double[][][] h = new double[4][3][dist.length];
        ColumnSampler.Column c = new ColumnSampler.Column();
        double[] slopes = new double[net.edges()];
        int ns = 0;
        for (int e = 0; e < net.edges(); e++) {
            int cell = net.cellOfEdge[e], gi = m.globalI(cell), gj = m.globalJ(cell);
            if (Math.floorDiv(gi, m.inner) != rx || Math.floorDiv(gj, m.inner) != rz) continue;
            double hw = net.drawWidth[e * kp];
            if (hw < 6) continue;
            // Slope over the next 8 cells.
            int f = e; double len = 0;
            for (int k = 0; k < 8 && net.next[f] >= 0; k++) { f = net.next[f]; len += 36; }
            if (len < 100) continue;
            double lv = net.level[e * kp], sl = (lv - net.level[f * kp]) / len;
            if (lv < 1) continue;
            int s = sl < 0.003 ? 0 : sl < 0.01 ? 1 : sl < 0.03 ? 2 : 3, w = hw < 10 ? 0 : hw < 16 ? 1 : 2;
            double x = net.path[e * 2 * kp + 4], z = net.path[e * 2 * kp + 5], dx = net.path[e * 2 * kp + 6] - net.path[e * 2 * kp + 2], dz = net.path[e * 2 * kp + 7] - net.path[e * 2 * kp + 3], l = Math.hypot(dx, dz);
            n[s][w]++;
            for (int i = 0; i < dist.length; i++) for (int side = -1; side <= 1; side += 2) {
                double o = side * (hw + dist[i]) / l;
                h[s][w][i] += (cs.ground((int) (x - o * dz), (int) (z + o * dx)) - lv) / 2;
            }
            if (s < 2 && e % 40 == 0) {
                StringBuilder b = new StringBuilder();
                for (int d = -160; d <= 160; d += 10) {
                    int px = (int) (x - d * dz / l), pz = (int) (z + d * dx / l);
                    cs.sample(px, pz, c);
                    b.append(String.format(" %d%s", (c.waterTop > c.surfaceY ? c.waterTop : c.surfaceY) - 62 - (int) Math.floor(lv), c.waterTop > c.surfaceY ? "~" : ""));
                }
                System.out.printf("  (%.0f,%.0f) level %.1f hw %.0f slope %.4f plan %b %s:%s%n", x, z, lv, hw, sl, net.plan[e], c.biome, b);
            }
        }
        for (int s = 0; s < 4; s++) for (int w = 0; w < 3; w++) if (n[s][w] > 0) {
            int k = n[s][w];
            System.out.printf("region %d,%d slope<%s hw %s: %d cells, ground over water at %s: %s%n", rx, rz, new String[] {".003", ".01", ".03", "inf"}[s], new String[] {"6-10", "10-16", "16+"}[w], k, Arrays.toString(dist),
                    Arrays.toString(Arrays.stream(h[s][w]).map(v -> Math.round(10 * v / k) / 10.0).toArray()));
        }
    }
}
