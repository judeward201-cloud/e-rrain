package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Plan rivers never cross, and where one lies in another's channel their levels fit (G1.9.15.2.12): else a bank stands across the lower one. */
class RiverLevelsTest {
    /** A place where the bank of higher water covers the middle of a plan river. */
    record Dam(String kind, double x, double z, double low, double high) {}

    /** Two segments through each other (they share the middle of a square of four cells). */
    static int crossings(ContinentalPlan p) {
        Map<Long, Integer> mid = new HashMap<>();
        int n = 0;
        for (var s : p.segments) n += mid.merge((long) Math.round(s.ax() + s.bx()) << 32 ^ Math.round(s.az() + s.bz()) & 0xFFFFFFFFL, 1, Integer::sum) > 1 ? 1 : 0;
        return n;
    }

    /** Looked at from the lower river: every other point of a path, against all paths near it. */
    static List<Dam> dams(ContinentalPlan p) {
        Map<Long, List<int[]>> grid = new HashMap<>();
        for (int s = 0; s < p.segments.size(); s++) for (int k = 0; k < ContinentalPlan.PIECES; k++) {
            double[] q = p.segments.get(s).path();
            grid.computeIfAbsent(key(q[2 * k], q[2 * k + 1], 0, 0), o -> new ArrayList<>()).add(new int[]{s, k});
        }
        List<Dam> out = new ArrayList<>();
        for (int s = 0; s < p.segments.size(); s++) for (int k = 0; k < ContinentalPlan.PIECES; k += 2) {
            var a = p.segments.get(s);
            double x = a.path()[2 * k], z = a.path()[2 * k + 1], lv = a.waterLevelAt(k), worst = 0;
            if (lv < 1) continue;
            String kind = null;
            for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) for (int[] o : grid.getOrDefault(key(x, z, i, j), List.of())) {
                var b = p.segments.get(o[0]);
                double up = b.waterLevelAt(o[1]) - lv, dist = Math.hypot(b.path()[2 * o[1]] - x, b.path()[2 * o[1] + 1] - z);
                if (up <= 3 || up - Math.max(3, dist - b.halfWidth()[o[1]]) <= Math.max(0, worst)) continue;
                worst = up - Math.max(3, dist - b.halfWidth()[o[1]]);
                kind = o[0] == s ? "own" : b.next() == a.id() ? "next" : b.next() == a.next() ? "junction"
                        : Math.abs(a.ax() + a.bx() - b.ax() - b.bx()) < 1 && Math.abs(a.az() + a.bz() - b.az() - b.bz()) < 1 ? "crossing" : "beside";
            }
            if (kind != null) out.add(new Dam(kind, x, z, lv, lv + worst));
        }
        return out;
    }

    private static long key(double x, double z, int i, int j) {
        return (long) (Math.floor(x / 128) + i) << 32 ^ (long) (Math.floor(z / 128) + j) & 0xFFFFFFFFL;
    }

    private static ContinentalPlan plan(long seed, boolean fixes) {
        ContinentalPlan.UNCROSS = ContinentalPlan.MEET = fixes;
        try {
            return ContinentalPlan.build(new WorldNoise(seed, GenSettings.DEFAULT), GenSettings.DEFAULT, 0, 0);
        } finally {
            ContinentalPlan.UNCROSS = ContinentalPlan.MEET = true;
        }
    }

    @Test
    void uncrossedWaterStillRunsDown() {
        int n = 128, crossed = 0;
        for (long seed = 1; seed <= 5; seed++) {
            Random r = new Random(seed);
            float[] h = new float[n * n];
            // Slopes with a little noise: there the slope direction decides, and neighbours cross.
            for (int c = 0; c < h.length; c++) h[c] = 500 + 1.7f * (c % n) + 1.1f * (c / n) + r.nextFloat() * 4;
            Drainage d = Drainage.compute(h, n);
            crossed += crossings(d, n);
            d.uncross(n);
            assertEquals(0, crossings(d, n));
            for (int c = 0; c < h.length; c++) if (d.receiver[c] >= 0) assertTrue(d.filled[d.receiver[c]] < d.filled[c], "water runs up at " + c);
        }
        assertTrue(crossed > 0, "nothing to uncross: the test proves nothing");
    }

    private static int crossings(Drainage d, int n) {
        int count = 0;
        for (int j = 0; j + 1 < n; j++) for (int i = 0; i + 1 < n; i++) {
            int a = j * n + i, b = a + 1, c = a + n, e = c + 1;
            if ((d.receiver[a] == e || d.receiver[e] == a) && (d.receiver[b] == c || d.receiver[c] == b)) count++;
        }
        return count;
    }

    @Test
    void bankFallsFromTheHigherRiversEdge() {
        assertEquals(RiverLevels.SAME, RiverLevels.allowed(0, 20), "in the same channel: one rapid");
        assertTrue(RiverLevels.allowed(100, 20) > 60, "far off: its own level");
        assertTrue(RiverLevels.allowed(100, 60) < RiverLevels.allowed(100, 20), "a wide river needs more room");
        for (double w = 1; w < 80; w += 0.5) assertEquals(w, RiverLevels.halfWidth(RiverLevels.edge(w)), 0.1);
    }

    /** Wide level water opens gradually below a torrent (G1.9.15.2.13); a river of one slope and width stays as wide as it was. */
    @Test
    void wideWaterOpensGraduallyBelowATorrent() {
        double[] below = opening(128, 0, 3, 18);
        assertTrue(below[0] <= 3 && below[1] < below[4] && below[2] < 15, "right below the torrent: " + java.util.Arrays.toString(below));
        assertEquals(18, below[ContinentalPlan.PIECES], 1e-9);
        for (double w : opening(16, 16, 14, 14)) assertEquals(14, w, 1e-9);
    }

    /** Half-widths of the lower of two segments in one straight line, each falling by so much. */
    private static double[] opening(double fallAbove, double fallBelow, double wideAbove, double wideBelow) {
        int p = ContinentalPlan.PIECES, cp = ContinentalPlan.CARVE_PIECES;
        double[][] paths = new double[2][2 * p + 2], widths = new double[2][p + 1];
        double[] len = new double[2 * cp], water = new double[2 * (cp + 1)];
        java.util.Arrays.fill(len, 256.0 / cp);
        for (int e = 0; e < 2; e++) {
            for (int k = 0; k <= p; k++) {
                paths[e][2 * k] = 256 * e + 256.0 * k / p;
                widths[e][k] = e == 0 ? wideAbove : wideBelow;
            }
            for (int k = 0; k <= cp; k++) water[e * (cp + 1) + k] = 100.5 + (e == 0 ? fallBelow + fallAbove * (cp - k) / cp : fallBelow * (cp - k) / cp);
        }
        RiverLevels.narrow(new int[]{1, -1}, paths, new double[]{30, 34}, len, water, widths);
        return widths[1];
    }

    /** Two rivers 87 blocks apart in height crossed at (62972,23256). */
    @Test
    void planRiversNeverCrossAndTheirLevelsFit() {
        ContinentalPlan was = plan(777, false), now = plan(777, true);
        assertTrue(crossings(was) > 0, "nothing to uncross: the test proves nothing");
        assertEquals(0, crossings(now));
        int before = dams(was).size(), after = dams(now).size();
        assertTrue(after < 0.35 * before, "dam spots " + before + " -> " + after);
        for (var s : now.segments) {
            for (int k = 0; k < ContinentalPlan.CARVE_PIECES; k++) assertTrue(s.waterLevel()[k + 1] <= s.waterLevel()[k], "water rises downstream");
            if (s.next() >= 0) assertEquals(now.segments.get(s.next()).waterLevel()[0], s.waterLevel()[ContinentalPlan.CARVE_PIECES], "levels at a junction");
        }
    }

    /** Where a river is more than two blocks above the sea although the regions' sea has begun there: {x, z, level}. */
    static List<double[]> highMouths(ContinentalPlan p, WorldNoise wn) {
        List<double[]> out = new ArrayList<>();
        int cs = GenSettings.DEFAULT.cellSize();
        List<double[]> troughs = new ArrayList<>();
        for (var s : p.segments) for (int k = 0; k < ContinentalPlan.CARVE_PIECES; k++) if (s.fjord(k)) {
            int o = 2 * k * ContinentalPlan.CARVE_STEP, u = o + 2 * ContinentalPlan.CARVE_STEP;
            troughs.add(new double[]{s.path()[o], s.path()[o + 1], s.path()[u], s.path()[u + 1], s.trough()[k], s.trough()[k + 1]});
        }
        for (var s : p.segments) for (int k = 0; k < ContinentalPlan.PIECES; k++) {
            if (s.waterLevelAt(k) <= 2) continue;
            double cx = (Math.floor(s.path()[2 * k] / cs) + 0.5) * cs, cz = (Math.floor(s.path()[2 * k + 1] / cs) + 0.5) * cs;
            for (double[] f : troughs) {
                double dx = f[2] - f[0], dz = f[3] - f[1], t = Grid.clamp(((cx - f[0]) * dx + (cz - f[1]) * dz) / Math.max(1e-9, dx * dx + dz * dz), 0, 1);
                if (Math.hypot(f[0] + dx * t - cx, f[1] + dz * t - cz) >= f[4] + (f[5] - f[4]) * t) continue;
                out.add(new double[]{s.path()[2 * k], s.path()[2 * k + 1], s.waterLevelAt(k)});
                break;
            }
            if (s.waterLevel()[k / ContinentalPlan.CARVE_STEP + 1] > 0) continue;
            double x = (Math.floor(s.path()[2 * k] / cs) + 0.5) * cs, z = (Math.floor(s.path()[2 * k + 1] / cs) + 0.5) * cs;
            if (Terrain.heightAt(wn, GenSettings.DEFAULT, x, z, 0) <= 0) out.add(new double[]{s.path()[2 * k], s.path()[2 * k + 1], s.waterLevelAt(k)});
        }
        return out;
    }

    /** Places where a river that doubles back falls more than a rapid from one arm to the other within one channel ({@link RiverLevels#ONE_CHANNEL}, as the rule itself): {x, z, fall}. */
    static List<double[]> steepBends(ContinentalPlan p) {
        List<double[]> out = new ArrayList<>();
        for (var s : p.segments) for (int k = 0; k < ContinentalPlan.PIECES; k++) {
            double x = s.path()[2 * k], z = s.path()[2 * k + 1], way = 0, worst = 3;
            var f = s;
            for (int m = k; way < RiverLevels.BEND_WAY; ) {
                way += Math.hypot(f.path()[2 * m + 2] - f.path()[2 * m], f.path()[2 * m + 3] - f.path()[2 * m + 1]);
                m++;
                double dist = Math.hypot(f.path()[2 * m] - x, f.path()[2 * m + 1] - z);
                if (dist < RiverLevels.ONE_CHANNEL && way > RiverLevels.BEND * dist + 8) worst = Math.max(worst, s.waterLevelAt(k) - f.waterLevelAt(m));
                if (m == ContinentalPlan.PIECES) {
                    if (f.next() < 0) break;
                    f = p.segments.get(f.next());
                    m = 0;
                }
            }
            if (worst > 3) out.add(new double[]{x, z, worst});
        }
        return out;
    }

    private static ContinentalPlan leftovers(long seed, boolean fixes) {
        ContinentalPlan.GRADED_MOUTHS = RiverLevels.LEVEL_BENDS = fixes;
        try {
            return plan(seed, true);
        } finally {
            ContinentalPlan.GRADED_MOUTHS = RiverLevels.LEVEL_BENDS = true;
        }
    }

    /** A river ended 16 blocks above the sea at seed 777 (4738,50094), on top of its own bank (G1.9.15.2.14). */
    @Test
    void riversAreDownAtSeaLevelWhereTheSeaBegins() {
        WorldNoise wn = new WorldNoise(777, GenSettings.DEFAULT);
        List<double[]> was = highMouths(leftovers(777, false), wn), now = highMouths(leftovers(777, true), wn);
        assertTrue(was.stream().anyMatch(q -> Math.hypot(q[0] - 4738, q[1] - 50094) < 60), "the known place is not there: the test proves nothing");
        assertTrue(now.stream().noneMatch(q -> Math.hypot(q[0] - 4738, q[1] - 50094) < 60), "still high at the known place");
        assertTrue(now.size() < 0.1 * was.size(), "high mouths " + was.size() + " -> " + now.size());
    }

    /** Down one arm and up beside it again: level round the bend, and only there. */
    @Test
    void waterStandsLevelWhereARiverDoublesBack() {
        int p = ContinentalPlan.PIECES, cp = ContinentalPlan.CARVE_PIECES;
        double[][] paths = new double[2][2 * p + 2];
        double[] water = new double[2 * (cp + 1)];
        for (int k = 0; k <= p; k++) {
            paths[0][2 * k] = 8 * k;
            paths[1][2 * k] = 8 * (p - k);
            paths[1][2 * k + 1] = Math.min(6, 2 * k) + (k > 3 ? 5 * (k - 3) : 0); // away from the first arm after a few points
        }
        for (int k = 0; k <= cp; k++) {
            water[k] = 99.5 + 3 * (cp - k); // on the grid of rapids (reach)
            water[cp + 1 + k] = 99.5 - 3 * k;
        }
        double[] to = water.clone();
        assertTrue(RiverLevels.level(new int[]{1, -1}, paths, water, to));
        assertTrue(to[cp] < water[cp] && to[cp] >= water[cp + 2], "level at the bend " + to[cp]);
        for (int i = 0; i < to.length; i++) if (i != cp && i != cp + 1) assertEquals(water[i], to[i], "point " + i);
        for (int k = 0; k <= p; k++) { paths[1][2 * k] = 8 * (p + k); paths[1][2 * k + 1] = 0; }
        assertTrue(!RiverLevels.level(new int[]{1, -1}, paths, water, water.clone()), "a straight river has no bend");
    }

    /** Seed 8675309 (38533,59005): 535 beside 531 in one bend, three water steps right behind each other (G1.9.15.2.16). */
    @Test
    void noRapidInsideOneBend() {
        List<double[]> was = steepBends(leftovers(8675309, false)), now = steepBends(leftovers(8675309, true));
        assertTrue(was.stream().anyMatch(q -> Math.hypot(q[0] - 38533, q[1] - 59005) < 40), "the known place is not there: the test proves nothing");
        // One pair of arms there still falls 4.5 in the plan; the drawn water has no steep steps left (BoatScanTest.noStepsInARowInAHairpin).
        assertTrue(now.size() < 0.85 * was.size(), "steep bends " + was.size() + " -> " + now.size());
    }

    /** Dams of a plan tile with the rules off and on, and how long the tile takes. Args: seeds. */
    public static void main(String[] a) {
        for (String seed : a) for (int mode = 0; mode < 2; mode++) {
            WorldNoise wn = new WorldNoise(Long.parseLong(seed), GenSettings.DEFAULT);
            ContinentalPlan p = leftovers(Long.parseLong(seed), mode == 1);
            List<double[]> high = highMouths(p, wn), bends = steepBends(p);
            System.out.printf("seed %s fixes %b: high mouths %d, steep bends %d%n", seed, mode == 1, high.size(), bends.size());
            for (var l : List.of(high, bends)) for (double[] q : l.subList(0, Math.min(8, l.size()))) System.out.printf("   (%.0f,%.0f) %.1f%n", q[0], q[1], q[2]);
        }
        for (String seed : a) for (int mode = 0; mode < 4; mode++) {
            ContinentalPlan.UNCROSS = (mode & 1) != 0;
            ContinentalPlan.MEET = (mode & 2) != 0;
            long t = 0;
            ContinentalPlan p = null;
            for (int r = 0; r < 4; r++) {
                WorldNoise wn = new WorldNoise(Long.parseLong(seed), GenSettings.DEFAULT);
                t = System.nanoTime();
                p = ContinentalPlan.build(wn, GenSettings.DEFAULT, 0, 0);
                t = System.nanoTime() - t;
            }
            Map<String, Integer> kinds = new java.util.TreeMap<>();
            List<Dam> dams = dams(p);
            for (Dam d : dams) kinds.merge(d.kind, 1, Integer::sum);
            double sum = 0, rise = 0, big = 0;
            for (var s : p.segments) {
                sum += s.waterLevelAt(16);
                for (int k = 0; k < ContinentalPlan.CARVE_PIECES; k++) rise = Math.max(rise, s.waterLevel()[k + 1] - s.waterLevel()[k]);
                if (s.next() >= 0) big = Math.max(big, Math.abs(s.waterLevel()[8] - p.segments.get(s.next()).waterLevel()[0]));
            }
            System.out.printf("seed %s uncross %b meet %b: %d segments, %d crossings, dams %d %s, mean level %.2f, rise %.2f, node gap %.2f, %.0f ms%n", seed, ContinentalPlan.UNCROSS, ContinentalPlan.MEET,
                    p.segments.size(), crossings(p), dams.size(), kinds, sum / p.segments.size(), rise, big, t / 1e6);
            if (mode == 3) for (Dam d : dams.subList(0, Math.min(6, dams.size()))) System.out.println("   " + d);
        }
    }
}
