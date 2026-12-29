package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** G1.9.2: rock layers fold along the mountain ranges and lie nearly flat away from them. */
class StrataTest {
    static final long[] SEEDS = {8675309L, 42L, 12345L};

    static WorldNoise noise(long seed) {
        return new WorldNoise(seed, GenSettings.DEFAULT);
    }

    static double foothill(WorldNoise wn, int x, int z) {
        double[] p = RangeField.beltCoords(wn, x, z);
        return RangeField.at(wn, p[0], p[1]).foothill();
    }

    /** Places 2 km apart with the foothill strength in [lo, hi], found by scanning. */
    static List<int[]> spots(WorldNoise wn, double lo, double hi, int max) {
        List<int[]> out = new ArrayList<>();
        for (int z = -40000; z <= 40000 && out.size() < max; z += 2003) for (int x = -40000; x <= 40000 && out.size() < max; x += 2003) {
            double f = foothill(wn, x, z);
            if (f >= lo && f <= hi) out.add(new int[]{x, z});
        }
        assertTrue(out.size() >= 20, "only " + out.size() + " spots");
        return out;
    }

    static double level(Strata s, int x, int y, int z) {
        s.column(x, z);
        return s.level(y);
    }

    /** Dip of the beds at a point as rise over run. */
    static double dip(Strata s, int x, int y, int z) {
        double gx = (level(s, x + 6, y, z) - level(s, x - 6, y, z)) / 12, gz = (level(s, x, y, z + 6) - level(s, x, y, z - 6)) / 12;
        double gy = (level(s, x, y + 6, z) - level(s, x, y - 6, z)) / 12;
        return Math.hypot(gx, gz) / gy;
    }

    static double[] dips(WorldNoise wn, List<int[]> spots) {
        Strata s = new Strata(wn);
        List<Double> d = new ArrayList<>();
        for (int[] p : spots) for (int k = 0; k < 10; k++) d.add(dip(s, p[0] + 61 * k, 200, p[1] + 43 * k));
        return d.stream().mapToDouble(Double::doubleValue).sorted().toArray();
    }

    @Test
    void steepInRangesFlatElsewhere() {
        for (long seed : SEEDS) {
            WorldNoise wn = noise(seed);
            double[] m = dips(wn, spots(wn, 0.6, 1, 60)), f = dips(wn, spots(wn, 0, 0.001, 60));
            String msg = String.format("seed %d dip median/p90: ranges %.2f/%.2f, lowland %.2f/%.2f", seed,
                    m[m.length / 2], m[m.length * 9 / 10], f[f.length / 2], f[f.length * 9 / 10]);
            System.out.println(msg);
            assertTrue(m[m.length / 2] > 0.35 && m[m.length * 9 / 10] > 0.8 && m[m.length * 9 / 10] < 4, msg);
            assertTrue(f[f.length * 9 / 10] < 0.35, msg);
        }
    }

    /** Beds change height much faster across a range than along it. */
    @Test
    void foldsRunAlongTheRange() {
        for (long seed : SEEDS) {
            WorldNoise wn = noise(seed);
            Strata s = new Strata(wn);
            double across = 0, along = 0;
            for (int[] p : spots(wn, 0.6, 1, 60)) {
                double[] b = RangeField.beltCoords(wn, p[0], p[1]), bx = RangeField.beltCoords(wn, p[0] + 64, p[1]), bz = RangeField.beltCoords(wn, p[0], p[1] + 64);
                double n = RangeField.axisNoise(wn, b[0], b[1]);
                double gx = RangeField.axisNoise(wn, bx[0], bx[1]) - n, gz = RangeField.axisNoise(wn, bz[0], bz[1]) - n, g = Math.hypot(gx, gz);
                gx /= g;
                gz /= g;
                for (int k = -300; k < 300; k += 12) {
                    double l0 = level(s, p[0] + (int) (gx * k), 200, p[1] + (int) (gz * k));
                    across += Math.abs(level(s, p[0] + (int) (gx * (k + 12)), 200, p[1] + (int) (gz * (k + 12))) - l0);
                    l0 = level(s, p[0] - (int) (gz * k), 200, p[1] + (int) (gx * k));
                    along += Math.abs(level(s, p[0] - (int) (gz * (k + 12)), 200, p[1] + (int) (gx * (k + 12))) - l0);
                }
            }
            String msg = String.format("seed %d bed level change across/along the range %.2f", seed, across / along);
            System.out.println(msg);
            assertTrue(across > 2 * along, msg);
        }
    }

    /** Beds never cross themselves, and neighbouring columns (also over chunk and lattice borders) fit together. */
    @Test
    void sheetsAreWhole() {
        for (long seed : SEEDS) {
            WorldNoise wn = noise(seed);
            Strata s = new Strata(wn);
            double worst = 0;
            for (int[] p : spots(wn, 0.3, 1, 40)) {
                s.column(p[0], p[1]);
                for (int y = -60; y < 900; y++) assertTrue(s.level(y + 1) > s.level(y), "seed " + seed + " at " + p[0] + "," + y + "," + p[1]);
                for (int k = 0; k < 64; k++) worst = Math.max(worst, Math.abs(level(s, p[0] + k + 1, 250, p[1]) - level(s, p[0] + k, 250, p[1])));
            }
            System.out.println("seed " + seed + " biggest step between neighbours " + worst);
            assertTrue(worst < 3.5, "step " + worst);
        }
    }

    /** The same block gets the same rock whatever was asked before (chunks fill in any order). */
    @Test
    void independentOfOrder() {
        WorldNoise wn = noise(42);
        Strata a = new Strata(wn);
        for (int z = -20; z < 20; z += 3) for (int x = -20; x < 20; x += 3) {
            a.column(x, z);
            Strata b = new Strata(wn);
            b.column(x, z);
            for (int y = 0; y < 400; y += 37) assertEquals(b.level(y), a.level(y));
        }
    }

    /** Far out, at negative coordinates and over cell borders: finite, beds never cross, belt coords equal Terrain's half warp. */
    @Test
    void farOutAndNegative() {
        for (long seed : SEEDS) {
            WorldNoise wn = noise(seed);
            Strata s = new Strata(wn);
            int[][] pts = {{-1, -1}, {-17, 15}, {1_000_000, -1_000_000}, {-1_000_003, 999_999}, {-5584, 18416}, {16, 16}, {-16, -16}};
            for (int[] p : pts) {
                s.column(p[0], p[1]);
                double prev = s.level(-64);
                for (int y = -63; y < 320; y++) {
                    double l = s.level(y);
                    assertTrue(Double.isFinite(l) && l > prev, seed + " " + p[0] + "," + p[1] + " y" + y);
                    prev = l;
                    assertTrue(s.rock(y) >= 0 && s.rock(y) <= 3);
                }
                double u = p[0] / 8192.0, v = p[1] / 8192.0;
                double wx = u + 0.22 * wn.warpA.fbm(u * 2, v * 2, 3), wy = v + 0.22 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3);
                double[] b = RangeField.beltCoords(wn, p[0], p[1]);
                assertEquals(0.5 * (u + wx), b[0], 1e-12);
                assertEquals(0.5 * (v + wy), b[1], 1e-12);
            }
        }
    }

    /** Stone stays the main rock, so ores and the look of plain mountains don't change much. */
    @Test
    void rockShares() {
        WorldNoise wn = noise(42);
        Strata s = new Strata(wn);
        int[] n = new int[4];
        int all = 0;
        for (int[] p : spots(wn, 0.3, 1, 60)) {
            s.column(p[0], p[1]);
            for (int y = 0; y < 516; y++) { n[s.rock(y)]++; all++; }
        }
        assertTrue(n[Strata.STONE] > 0.45 * all && n[Strata.STONE] < 0.65 * all, "stone " + n[0] + " of " + all);
        for (int r = 1; r < 4; r++) assertTrue(n[r] > 0.03 * all && n[r] < 0.3 * all, "rock " + r + ": " + n[r] + " of " + all);
    }
}
