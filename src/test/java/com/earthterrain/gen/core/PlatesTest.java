package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** G1.9.10: plate borders give ranges, rifts and faults; every field is continuous and the same in any order. */
class PlatesTest {
    static final long[] SEEDS = {42L, 8675309L, 1L, -77L};

    @Test
    void sameInAnyOrder() {
        Plates a = new Plates(5), b = new Plates(5);
        Random r = new Random(1);
        double[][] p = new double[400][];
        for (int k = 0; k < p.length; k++) p[k] = new double[] {r.nextDouble() * 60 - 30, r.nextDouble() * 60 - 30};
        Plates.Sample[] s = new Plates.Sample[p.length];
        for (int k = 0; k < p.length; k++) s[k] = a.at(p[k][0], p[k][1]);
        for (int k = p.length - 1; k >= 0; k--) assertEquals(s[k], b.at(p[k][0], p[k][1]));
    }

    /** All border types turn up, and colliding borders take a sensible share of the map. */
    @Test
    void borderTypesAndShares() {
        for (long seed : SEEDS) {
            Plates pl = new Plates(seed);
            int n = 0, core = 0, foot = 0, rift = 0, fault = 0;
            for (double y = -20; y < 20; y += 0.1) for (double x = -20; x < 20; x += 0.1) {
                Plates.Sample s = pl.at(x, y);
                n++;
                if (s.core() > 0.5) core++;
                if (s.foothill() > 0.2) foot++;
                if (s.rift() > 0.5) rift++;
                if (s.fault() > 0.5) fault++;
                for (double f : new double[] {s.core(), s.foothill(), s.rift(), s.fault(), s.crust(), s.volcanic()}) assertTrue(f >= 0 && f <= 1, "out of range " + s);
                assertTrue(s.uplift() >= -1 && s.uplift() <= 1 && s.foothill() >= s.core() - 1e-9, s.toString());
            }
            String msg = String.format("seed %d: core %.1f%% foothill %.1f%% rift %.1f%% fault %.1f%%", seed, 100.0 * core / n, 100.0 * foot / n, 100.0 * rift / n, 100.0 * fault / n);
            System.out.println(msg);
            assertTrue(core > 0.03 * n && core < 0.16 * n && foot > 0.18 * n && foot < 0.55 * n && rift > 0.01 * n && fault > 0, msg);
        }
    }

    /** No jumps: over 1 block no field changes by more than a steep but smooth slope allows, also far out. */
    @Test
    void fieldsAreContinuous() {
        for (long seed : SEEDS) for (double far : new double[] {0, 3000}) {
            Plates pl = new Plates(seed);
            Random r = new Random(seed);
            double e = 1 / 8192.0, worst = 0;
            for (int line = 0; line < 12; line++) {
                double x = far + r.nextDouble() * 30, y = -far + r.nextDouble() * 30, dir = r.nextDouble() * 7;
                double dx = Math.cos(dir) * e, dy = Math.sin(dir) * e;
                Plates.Sample a = pl.at(x, y);
                double da = pl.borderDistance(x, y);
                for (int k = 1; k < 20000; k++) {
                    Plates.Sample b = pl.at(x + dx * k, y + dy * k);
                    double db = pl.borderDistance(x + dx * k, y + dy * k);
                    assertTrue(db >= 0, "border distance " + db);
                    double step = Math.max(Math.max(Math.abs(a.core() - b.core()), Math.abs(a.foothill() - b.foothill())),
                            Math.max(Math.max(Math.abs(a.rift() - b.rift()), Math.abs(a.fault() - b.fault())), Math.max(Math.abs(a.crust() - b.crust()), Math.abs(da - db))));
                    worst = Math.max(worst, step);
                    a = b;
                    da = db;
                }
            }
            System.out.printf("seed %d far %.0f: biggest change per block %.5f%n", seed, far, worst);
            assertTrue(worst < 0.006, "seed " + seed + ": jump of " + worst);
        }
    }

    /** Along the strike a range stays a range; across it the height falls off. */
    @Test
    void strikeRunsAlongTheRange() {
        for (long seed : SEEDS) {
            Plates pl = new Plates(seed);
            Random r = new Random(seed);
            double along = 0, across = 0;
            int n = 0;
            while (n < 300) {
                double x = r.nextDouble() * 60, y = r.nextDouble() * 60;
                Plates.Sample s = pl.at(x, y);
                if (s.core() < 0.7) continue;
                n++;
                double c = 0.2 * Math.cos(s.strike()), d = 0.2 * Math.sin(s.strike());
                along += Math.abs(pl.at(x + c, y + d).core() - s.core()) + Math.abs(pl.at(x - c, y - d).core() - s.core());
                across += Math.abs(pl.at(x - d, y + c).core() - s.core()) + Math.abs(pl.at(x + d, y - c).core() - s.core());
            }
            assertTrue(across > 2 * along, "seed " + seed + ": across " + across + " along " + along);
        }
    }
}
