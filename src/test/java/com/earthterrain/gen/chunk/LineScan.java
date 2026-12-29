package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.ContinentalPlan;
import java.io.File;
import java.util.*;
import java.util.stream.IntStream;

/**
 * Walks main rivers along their own drawn centre line round given spots and counts what a boat meets there (G1.9.15.2.12): dry blocks (dams),
 * water steps of 2+ and 3+ from one block to the next, and water beside lower dry ground. About a minute for 40 spots, unlike {@link BoatScan}.
 * Args: --seed N [--regions DIR] [--set RiverLevels.SLACK=4] [--oldLevels] [--reach 200] [--list] [--steepest 20] x,z ...
 */
public final class LineScan {
    /** {@code spill}: water columns on the line's cross-section with ground 2+ lower right beside them. */
    record Count(int blocks, int dry, int dams, int steps2, int steps3, int max, int spill) {
        Count plus(Count o) {
            return new Count(blocks + o.blocks, dry + o.dry, dams + o.dams, steps2 + o.steps2, steps3 + o.steps3, Math.max(max, o.max), spill + o.spill);
        }
    }

    private static boolean LIST;
    static final Count NONE = new Count(0, 0, 0, 0, 0, 0, 0);

    /** The main rivers' own line inside a square round a spot. */
    static Count scan(ColumnSampler cs, int x, int z, int reach) {
        Count sum = NONE;
        Set<String> seen = new HashSet<>();
        for (int bz = z - reach; bz < z + reach; bz += 16) for (int bx = x - reach; bx < x + reach; bx += 16) {
            cs.prepareRivers(bx, bz, bx + 15, bz + 15);
            for (double[] g : cs.debugSegments()) {
                if (g[8] != 2 || Math.abs(g[0] - x) > reach || Math.abs(g[1] - z) > reach || !seen.add(g[0] + "," + g[1] + "," + g[2] + "," + g[3])) continue;
                segs.get().add(g.clone());
            }
        }
        List<double[]> all = segs.get();
        for (double[] g : all) sum = sum.plus(line(cs, g));
        all.clear();
        return sum;
    }

    private static final ThreadLocal<List<double[]>> segs = ThreadLocal.withInitial(ArrayList::new);

    private static Count line(ColumnSampler cs, double[] g) {
        double len = Math.hypot(g[2] - g[0], g[3] - g[1]);
        int n = Math.max(1, (int) Math.round(len)), dry = 0, dams = 0, s2 = 0, s3 = 0, max = 0, spill = 0, last = Integer.MIN_VALUE;
        boolean wasDry = false;
        ColumnSampler.Column c = new ColumnSampler.Column(), side = new ColumnSampler.Column();
        for (int q = 0; q <= n; q++) { // the end block again, so a step between two segments is seen
            int x = (int) Math.floor(g[0] + (g[2] - g[0]) * q / n), z = (int) Math.floor(g[1] + (g[3] - g[1]) * q / n);
            cs.prepareRivers(x - 1, z - 1, x + 1, z + 1);
            cs.sample(x, z, c);
            boolean wet = c.waterTop > c.surfaceY;
            if (!wet) {
                if (q < n) dry++;
                if (!wasDry) dams++;
                last = Integer.MIN_VALUE;
            } else {
                if (last != Integer.MIN_VALUE && q > 0) {
                    int step = Math.abs(c.waterTop - last);
                    if (step >= 2) {
                        s2++;
                        if (LIST) System.out.printf("  step %d at (%d,%d) %d -> %d, line level %.1f->%.1f hw %.1f%n", step, x, z, last, c.waterTop, g[4], g[5], g[6]);
                    }
                    if (step >= 3) s3++;
                    max = Math.max(max, step);
                }
                last = c.waterTop;
                for (int a = 0; a < 4 && q < n; a++) {
                    cs.sample(x + (a == 0 ? 1 : a == 1 ? -1 : 0), z + (a == 2 ? 1 : a == 3 ? -1 : 0), side);
                    if (side.waterTop <= side.surfaceY && side.surfaceY < c.waterTop - 1) { spill++; break; }
                }
            }
            wasDry = !wet;
        }
        return new Count(n, dry, dams, s2, s3, max, spill);
    }

    /** The spots of a plan tile where its rivers fall most within one stretch between carve points, at least 1,000 blocks apart. */
    static List<int[]> steepest(ContinentalPlan p, int count) {
        List<double[]> all = new ArrayList<>();
        for (ContinentalPlan.Segment s : p.segments) for (int k = 0; k < ContinentalPlan.CARVE_PIECES; k++) {
            int q = k * ContinentalPlan.CARVE_STEP;
            double len = 0, drop = s.waterLevel()[k] - s.levelBefore(k);
            for (int i = q; i < q + ContinentalPlan.CARVE_STEP; i++) len += Math.hypot(s.path()[2 * i + 2] - s.path()[2 * i], s.path()[2 * i + 3] - s.path()[2 * i + 1]);
            if (s.waterLevel()[k] > 1) all.add(new double[]{drop / Math.max(8, len), s.path()[2 * q], s.path()[2 * q + 1]});
        }
        all.sort((x, y) -> Double.compare(y[0], x[0]));
        System.out.printf("%d stretches, steeper than 0.45: %d, 0.35: %d, 0.25: %d%n", all.size(), all.stream().filter(x -> x[0] > 0.45).count(), all.stream().filter(x -> x[0] > 0.35).count(), all.stream().filter(x -> x[0] > 0.25).count());
        List<int[]> out = new ArrayList<>();
        for (double[] x : all) {
            if (out.size() == count) break;
            if (out.stream().allMatch(o -> Math.hypot(o[0] - x[1], o[1] - x[2]) > 1000)) out.add(new int[]{(int) x[1], (int) x[2]});
        }
        return out;
    }

    public static void main(String[] a) throws ReflectiveOperationException {
        long seed = 42;
        int reach = 200;
        String regions = null;
        int steepest = 0;
        List<int[]> spots = new ArrayList<>();
        for (int i = 0; i < a.length; i++) {
            switch (a[i]) {
                case "--seed" -> seed = Long.parseLong(a[++i]);
                case "--reach" -> reach = Integer.parseInt(a[++i]);
                case "--regions" -> regions = a[++i];
                case "--oldLevels" -> ContinentalPlan.UNCROSS = ContinentalPlan.MEET = false;
                case "--set" -> { // Class.FIELD=number, in gen.core
                    String[] q = a[++i].split("[.=]", 3);
                    var f = Class.forName("com.earthterrain.gen.core." + q[0]).getDeclaredField(q[1]);
                    f.setAccessible(true);
                    if (f.getType() == boolean.class) f.setBoolean(null, Boolean.parseBoolean(q[2]));
                    else f.setDouble(null, Double.parseDouble(q[2]));
                }
                case "--list" -> LIST = true;
                case "--steepest" -> steepest = Integer.parseInt(a[++i]);
                default -> { String[] q = a[i].split(","); spots.add(new int[]{Integer.parseInt(q[0]), Integer.parseInt(q[1])}); }
            }
        }
        RiverScan.Source src = new RiverScan.Source(seed, regions == null ? null : new File(regions).toPath());
        if (steepest > 0) spots.addAll(steepest(new RiverScan.Source(seed, null).noise().plan(0, 0), steepest));
        int r = reach;
        long t = System.nanoTime();
        List<Count> all = IntStream.range(0, spots.size()).parallel().mapToObj(i -> scan(new ColumnSampler(src), spots.get(i)[0], spots.get(i)[1], r)).toList();
        Count sum = NONE;
        for (int i = 0; i < all.size(); i++) {
            sum = sum.plus(all.get(i));
            if (LIST) System.out.println("  " + spots.get(i)[0] + "," + spots.get(i)[1] + " " + all.get(i));
        }
        System.out.printf("seed %d old %b: %d spots %s, %.0f s%n", seed, !ContinentalPlan.MEET, spots.size(), sum, (System.nanoTime() - t) / 1e9);
    }
}
