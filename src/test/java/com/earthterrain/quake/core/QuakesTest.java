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

/** G4.2.1: faults on plate borders, quakes from load alone, and how they are felt. */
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
        assertTrue(whole.size() > 3, "quakes " + whole.size());
        assertEquals(whole, parts);
        assertEquals(whole.size(), whole.stream().map(Quake::id).distinct().count());
        assertNotEquals(whole, new Quakes(new WorldNoise(43, GenSettings.DEFAULT), 1).between(100, 160, x, z, 3));
        assertTrue(new Quakes(WN, 0).between(0, 1000, x, z, 3).isEmpty());
        // Days long gone, after others were asked for; and looking ahead changes nothing.
        assertEquals(whole, a.between(100, 160, x, z, 3));
        List<Quake> later = a.ahead().between(901, 960, x, z, 3);
        assertEquals(later, b.between(901, 960, x, z, 3));
        assertEquals(whole, b.ahead().between(100, 160, x, z, 3));
    }

    /** All of 64 x 64 km in 300 days, without the volcanoes'. */
    private static final List<Quake> ALL = new ArrayList<>();
    static {
        Quakes q = new Quakes(WN, 1);
        for (int tz = -1; tz < 1; tz++) for (int tx = -1; tx < 1; tx++) ALL.addAll(q.in(tx, tz, 0, 300));
    }

    @Test
    void smallQuakesAreCommonAndStrongOnesRare() {
        int small = 0, middle = 0, strong = 0, after = 0;
        Map<Long, Quake> byId = new HashMap<>();
        for (Quake k : ALL) assertNull(byId.put(k.id(), k));
        for (Quake k : ALL) {
            assertTrue(k.magnitude() >= 2.4 && k.magnitude() <= 7.2 + 1e-9, "magnitude " + k.magnitude());
            assertTrue(k.top() <= k.depth() || k.top() == 100);
            if (k.magnitude() < 3.8) small++; else if (k.magnitude() < 4.8) middle++; else strong++;
            Quake m = byId.get(k.main());
            if (m == null) continue;
            after++;
            assertTrue(k.day() >= m.day() && k.magnitude() < m.magnitude());
        }
        assertTrue(small > 4 * middle && middle > 3 * strong && strong > 5 && after > 20, small + " " + middle + " " + strong + ", aftershocks " + after);
    }

    @Test
    void quakesGatherAtFaults() {
        Faults f = new Faults(WN);
        long near = ALL.stream().filter(k -> f.distance(k.x(), k.z(), 6000) < 6000).count();
        assertTrue(near > 0.9 * ALL.size(), near + " of " + ALL.size());
    }

    /** No draw: a spot that broke is quiet until it is full again, and the load says when. */
    @Test
    void loadSaysWhatComes() {
        Quakes q = new Quakes(WN, 1);
        Quake seen = ALL.stream().filter(k -> k.day() > 50 && k.magnitude() > 4 && k.cause() != Quake.Cause.INSIDE).findFirst().orElseThrow();
        Quakes.Load before = at(q, seen, seen.day() - 1e-6), after = at(new Quakes(WN, 1), seen, seen.day() + 1e-6);
        assertTrue(before.full() > 0.999, "full before it breaks: " + before.full());
        assertEquals(seen.day(), before.quake().day(), 1e-4);
        assertTrue(after.full() < 0.01 && after.quake().day() > seen.day() + 5, "empty after: " + after);
    }

    /** The spot nearest to full of those where a quake was. */
    private static Quakes.Load at(Quakes q, Quake k, double day) {
        List<Quakes.Load> there = q.loads(day, k.x(), k.z(), 0).stream().filter(l -> l.quake().alongX() == k.alongX() && l.quake().alongZ() == k.alongZ()
                && Math.hypot(l.quake().x() - k.x(), l.quake().z() - k.z()) < 1 && Math.abs(l.quake().depth() - k.depth()) < 1).toList();
        assertEquals(1, there.size());
        return there.get(0);
    }

    @Test
    void volcanoesShakeMostWhenMagmaRises() {
        Quakes q = new Quakes(WN, 1);
        int warning = 0, quiet = 0;
        double warned = 0, rest = 0;
        for (var v : WN.volcanoes.in(-40_000, -40_000, 40_000, 40_000)) {
            if (com.earthterrain.volcano.core.Activity.of(v) != com.earthterrain.volcano.core.Activity.ACTIVE) continue;
            for (long n = 0; n < 4; n++) {
                var e = q.clock().eruption(v, n);
                double from = Math.max(0, e.smoke() - 20);
                for (Quake k : q.between(from, e.end(), v.x(), v.z(), 0.5)) {
                    if (k.cause() != Quake.Cause.VOLCANO || Math.hypot(k.x() - v.x(), k.z() - v.z()) > v.radius() * 0.6) continue;
                    assertTrue(k.magnitude() <= Quakes.VOLCANO_MAX);
                    if (k.day() > e.smoke()) warning++; else quiet++;
                }
                warned += e.end() - e.smoke();
                rest += e.smoke() - from;
            }
        }
        assertTrue(quiet > 5 && warning / warned > 3 * quiet / rest, warning + " in " + warned + " days, " + quiet + " in " + rest);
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
