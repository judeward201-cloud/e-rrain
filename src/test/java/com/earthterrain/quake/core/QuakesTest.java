package com.earthterrain.quake.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RangeField;
import com.earthterrain.gen.core.WorldNoise;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** G4.2.1: faults on plate borders, quakes from seed and day alone, and how they are felt. */
class QuakesTest {
    private static final WorldNoise WN = new WorldNoise(42, GenSettings.DEFAULT);

    private static List<Faults.Piece> pieces(Faults f, int from, int to) {
        List<Faults.Piece> out = new ArrayList<>();
        for (int cz = from; cz < to; cz++) for (int cx = from; cx < to; cx++) out.addAll(f.in(cx, cz));
        return out;
    }

    @Test
    void faultsLieOnPlateBorders() {
        List<Faults.Piece> all = pieces(new Faults(WN), -8, 8);
        assertTrue(all.size() > 300, "pieces " + all.size());
        for (Faults.Piece p : all) for (double[] q : new double[][] {{p.x0(), p.z0()}, {p.x1(), p.z1()}, {(p.x0() + p.x1()) / 2, (p.z0() + p.z1()) / 2}}) {
            double[] b = RangeField.beltCoords(WN, q[0], q[1]);
            assertTrue(WN.plates.borderDistance(b[0], b[1]) * 8192 < Faults.CELL / Faults.STEPS, "far from the border at " + q[0] + ", " + q[1]);
        }
        for (Faults.Kind k : Faults.Kind.values()) assertTrue(all.stream().anyMatch(p -> p.kind() == k), "none of kind " + k);
    }

    @Test
    void piecesJoinIntoLinesAcrossSquares() {
        Map<String, Integer> ends = new HashMap<>();
        for (Faults.Piece p : pieces(new Faults(WN), -8, 8)) {
            ends.merge(p.x0() + "," + p.z0(), 1, Integer::sum);
            ends.merge(p.x1() + "," + p.z1(), 1, Integer::sum);
        }
        long loose = ends.entrySet().stream().filter(e -> e.getValue() == 1).filter(e -> {
            String[] q = e.getKey().split(",");
            double edge = 8 * Faults.CELL - Math.max(Math.abs(Double.parseDouble(q[0])), Math.abs(Double.parseDouble(q[1])));
            return edge > 1;
        }).count();
        assertEquals(0, loose, "ends inside the area that nothing joins");
    }

    @Test
    void everybodyGetsTheSameQuakes() {
        Quakes a = new Quakes(WN, 1), b = new Quakes(new WorldNoise(42, GenSettings.DEFAULT), 1);
        Faults.Piece busy = pieces(a.faults, -8, 8).stream().max(java.util.Comparator.comparingDouble(Faults.Piece::speed)).orElseThrow();
        double x = busy.x0() + 500, z = busy.z0() - 300;
        List<Quake> whole = a.between(100, 160, x, z, 3);
        b.between(900, 901, 50_000, 0, 3); // asked in another order
        List<Quake> parts = new ArrayList<>();
        for (double d = 100; d < 160; d += 2.5) parts.addAll(b.between(d, d + 2.5, x, z, 3));
        assertTrue(whole.size() > 5, "quakes " + whole.size());
        assertEquals(whole, parts);
        assertEquals(whole.size(), whole.stream().map(Quake::id).distinct().count());
        assertNotEquals(whole, new Quakes(new WorldNoise(43, GenSettings.DEFAULT), 1).between(100, 160, x, z, 3));
        assertTrue(new Quakes(WN, 0).between(0, 1000, x, z, 3).isEmpty());
        assertTrue(a.between(-200, -100, x, z, 3).size() > 0, "days before the first one work too");
    }

    @Test
    void smallQuakesAreCommonAndStrongOnesRare() {
        Quakes q = new Quakes(WN, 1);
        int small = 0, middle = 0, after = 0;
        Map<Long, Quake> all = new HashMap<>();
        for (int cz = -6; cz < 6; cz++) for (int cx = -6; cx < 6; cx++) for (int s = 0; s < 60; s++) for (Quake k : q.drawn(cx, cz, s)) all.put(k.id(), k);
        for (Quake k : all.values()) {
            assertTrue(k.magnitude() >= Quakes.LEAST && k.magnitude() <= 7.2, "magnitude " + k.magnitude());
            assertTrue(k.top() <= k.depth());
            if (k.aftershock()) {
                after++;
                Quake m = all.get(k.main());
                assertTrue(k.day() >= m.day() && k.day() <= m.day() + Quakes.SPAN && k.magnitude() <= m.magnitude() - Quakes.AFTER_GAP + 1e-9);
                assertTrue(Math.hypot(k.x() - m.x(), k.z() - m.z()) < m.length());
            } else if (k.magnitude() < 3.8) small++; else if (k.magnitude() < 4.8) middle++;
        }
        assertTrue(middle > 30 && after > 10, middle + " " + after);
        assertEquals(Math.pow(10, Quakes.B), small / (double) middle, 2.5);
    }

    @Test
    void quakesGatherAtFaults() {
        Quakes q = new Quakes(WN, 1);
        int near = 0, all = 0;
        for (int cz = -6; cz < 6; cz++) for (int cx = -6; cx < 6; cx++) for (int s = 0; s < 40; s++) for (Quake k : q.drawn(cx, cz, s)) {
            if (k.cause() == Quake.Cause.VOLCANO || k.aftershock()) continue;
            all++;
            if (q.faults.distance(k.x(), k.z(), 6000) < 6000) near++;
        }
        assertTrue(near > 0.9 * all, near + " of " + all);
    }

    @Test
    void shakingFadesWithDistanceAndGrowsOnSoftGround() {
        Quake q = new Quake(1, 0, 0, 0, 800, 300, 6, Quake.Cause.SLIDE, 1, 0, Shaking.breaks(6), 0);
        double before = 99;
        for (int d = 1000; d < 40_000; d += 1000) {
            double now = Shaking.at(q, 0, d, 0);
            assertTrue(now <= before);
            before = now;
        }
        assertTrue(Shaking.at(q, 0, 1000, 0) > 7.5, "beside the fault " + Shaking.at(q, 0, 1000, 0));
        assertTrue(Shaking.at(q, 600, 1000, 0) > Shaking.at(q, 0, 1600, 0), "along the broken rock it is stronger than across");
        assertEquals(3, Shaking.onRock(6, Shaking.reach(6, 3)), 1e-3);
        double rock = new Site(1.35, 1, 0).adds(), dryFill = new Site(1, 20, 0).adds(), wetFill = new Site(1, 20, 1).adds();
        assertTrue(rock < 0.1 && dryFill > 0.8 && wetFill > dryFill + 0.4, rock + " " + dryFill + " " + wetFill);
        assertEquals(0.13, Shaking.push(6), 0.03);
        assertTrue(Shaking.rumbleAfter(q, 0, 5000) < Shaking.shakeAfter(q, 0, 5000));
    }
}
