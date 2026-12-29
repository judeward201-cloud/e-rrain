package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Front geometry around a low, and how the grid uses it. */
class FrontsTest {
    private static AtmosphereGrid.Low mature() {
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(0, 0, 20, 6000, false);
        l.age = 1;
        l.hu = 2; l.hv = 0; // moving east
        return l;
    }

    private static Fronts.Effect at(AtmosphereGrid.Low l, double x, double z, int spin) {
        Fronts.Effect e = new Fronts.Effect();
        Fronts.add(l, x, z, spin, e);
        return e;
    }

    @Test
    void youngAndTropicalLowsHaveNoFronts() {
        AtmosphereGrid.Low young = mature();
        young.age = 0.05;
        assertEquals(0, Fronts.strength(young));
        AtmosphereGrid.Low trop = new AtmosphereGrid.Low(0, 0, 40, 3000, true);
        trop.age = 2;
        assertEquals(0, Fronts.strength(trop));
        assertEquals(1, Fronts.strength(mature()), 1e-9);
    }

    @Test
    void coldFrontTrailsBehindOnTheEquatorSideAndWarmFrontLeads() {
        double[][] d = Fronts.directions(mature(), 1);
        assertTrue(d[0][0] < 0 && d[0][1] > 0, "cold front points back (-x) and toward +z");
        assertTrue(d[1][0] > 0 && d[1][1] > 0, "warm front points ahead (+x) and toward +z");
        double[][] m = Fronts.directions(mature(), -1);
        assertEquals(d[0][0], m[0][0], 1e-9);
        assertEquals(-d[0][1], m[0][1], 1e-9); // mirrored for the other spin
    }

    @Test
    void coldFrontIsANarrowBandOfStrongLiftAndInstability() {
        AtmosphereGrid.Low l = mature();
        double[] c = Fronts.directions(l, 1)[0];
        double along = 1.2 * l.radius;
        Fronts.Effect on = at(l, c[0] * along, c[1] * along, 1);
        // 0.5 radius to the side of the front line.
        Fronts.Effect off = at(l, c[0] * along - c[1] * 0.5 * l.radius, c[1] * along + c[0] * 0.5 * l.radius, 1);
        assertTrue(on.lift > 3, "lift on the front " + on.lift);
        assertTrue(on.instab > 2.5);
        assertTrue(on.squall > 0.5);
        assertTrue(off.lift < on.lift / 4, "narrow: " + off.lift + " vs " + on.lift);
    }

    @Test
    void warmSectorIsWarmerThanTheAirBehindTheColdFront() {
        AtmosphereGrid.Low l = mature();
        double[][] d = Fronts.directions(l, 1);
        // Halfway between the fronts (the warm sector) vs past the cold front.
        double mx = d[0][0] + d[1][0], mz = d[0][1] + d[1][1], ms = Math.hypot(mx, mz);
        Fronts.Effect warm = at(l, mx / ms * l.radius, mz / ms * l.radius, 1);
        Fronts.Effect cold = at(l, -l.radius, -0.2 * l.radius, 1); // behind and on the pole side
        assertTrue(warm.temp > 1, "warm sector " + warm.temp);
        assertTrue(cold.temp < -1, "behind the cold front " + cold.temp);
    }

    @Test
    void frontsShortenAsTheLowOccludes() {
        AtmosphereGrid.Low l = mature();
        double young = Fronts.coldLength(l);
        l.age = 3.5;
        assertTrue(Fronts.coldLength(l) < 0.6 * young);
    }

    @Test
    void gridAppliesFrontalLiftAndRainsAlongTheColdFront() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 1, 24);
        w.background.lows.clear();
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(-3000, -2000, 20, 6 * 1024, false);
        l.age = 1; l.hu = 2;
        w.background.lows.add(l);
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0; i < 60; i++) w.step(w.active.day + step);
        AtmosphereGrid a = w.active;
        float most = 0;
        for (float f : a.fLift) most = Math.max(most, f);
        assertTrue(most > 2.5, "active grid sees the front, max lift " + most);
    }

    @Test
    void nearestFrontIsFoundWithDistanceAndBearing() {
        AtmosphereGrid.Low l = mature();
        double[][] dir = Fronts.directions(l, 1);
        // A point 3,000 blocks off the middle of the cold front, on its outer side.
        double mid = (0.2 * l.radius + Fronts.coldLength(l)) / 2;
        double nx = -dir[0][1], nz = dir[0][0];
        double x = dir[0][0] * mid + nx * 3000, z = dir[0][1] * mid + nz * 3000;
        Fronts.Nearest n = Fronts.nearest(java.util.List.of(l), x, z, 1);
        assertTrue(n.cold() || n.distance() < 3000, "nearest is the cold front or something closer");
        assertTrue(n.distance() <= 3000 + 1e-6);
        assertEquals(n.distance(), Math.hypot(n.dx(), n.dz()), 1e-6);
        AtmosphereGrid.Low young = mature();
        young.age = 0.05;
        assertEquals(null, Fronts.nearest(java.util.List.of(young), 0, 0, 1));
    }

    /** The quick way of G2.1.18 gives what the plain formula gave, for lows of any age, heading and spin. */
    @Test
    void shapesGiveTheSameAsThePlainFormula() {
        java.util.Random rnd = new java.util.Random(5);
        double most = 0;
        for (int i = 0; i < 200; i++) {
            AtmosphereGrid.Low l = new AtmosphereGrid.Low(rnd.nextInt(20000) - 10000, rnd.nextInt(20000) - 10000, 2 + 26 * rnd.nextDouble(), 6144, false);
            l.age = 4 * rnd.nextDouble(); l.hu = rnd.nextGaussian(); l.hv = rnd.nextGaussian();
            int spin = i % 2 == 0 ? 1 : -1;
            for (int k = 0; k < 500; k++) {
                double x = l.x + 7 * l.radius * (rnd.nextDouble() - 0.5), z = l.z + 7 * l.radius * (rnd.nextDouble() - 0.5);
                Fronts.Effect e = at(l, x, z, spin), p = new Fronts.Effect();
                plain(l, x, z, spin, p);
                String where = "low " + i + " at " + (x - l.x) + ", " + (z - l.z);
                assertEquals(p.lift, e.lift, 1e-9, where);
                assertEquals(p.temp, e.temp, 1e-9, where);
                assertEquals(p.instab, e.instab, 1e-9, where);
                assertEquals(p.squall, e.squall, 1e-9, where);
                most = Math.max(most, e.lift);
            }
        }
        assertTrue(most > 5, "points on the fronts were among them");
    }

    /** {@link Fronts#add} as it was before G2.1.18. */
    private static void plain(AtmosphereGrid.Low l, double x, double z, int spin, Fronts.Effect e) {
        double s = Fronts.strength(l);
        if (s <= 0) return;
        double r = l.radius, dx = x - l.x, dz = z - l.z, dist = Math.hypot(dx, dz);
        if (dist > 3.2 * r) return;
        double[][] d = Fronts.directions(l, spin);
        double start = 0.2 * r;
        double tc = dx * d[0][0] + dz * d[0][1], lc = Fronts.coldLength(l);
        if (tc > start - 0.3 * r && tc < lc + 0.3 * r) {
            double along = Math.max(start, Math.min(lc, tc));
            double off = Math.hypot(dx - along * d[0][0], dz - along * d[0][1]);
            double band = Math.exp(-Math.pow(off / (0.12 * r), 2)) * (1 - 0.5 * (along - start) / Math.max(1, lc - start));
            e.lift += 5.4 * s * band;
            e.instab += 5 * s * band;
            e.squall = Math.max(e.squall, s * band);
        }
        double tw = dx * d[1][0] + dz * d[1][1], lw = Fronts.warmLength(l);
        if (tw > start - 0.3 * r && tw < lw + 0.5 * r) {
            double along = Math.max(start, Math.min(lw, tw));
            e.lift += 3 * s * Math.exp(-Math.pow(Math.hypot(dx - along * d[1][0], dz - along * d[1][1]) / (0.35 * r), 2));
        }
        if (dist > 1e-6) {
            int sg = spin >= 0 ? 1 : -1;
            double aw = Math.atan2(d[1][1], d[1][0]);
            double av = turn((Math.atan2(dz, dx) - aw) * sg), ac = turn((Math.atan2(d[0][1], d[0][0]) - aw) * sg);
            double fall = Math.exp(-Math.pow(dist / (1.8 * r), 2));
            if (av < ac) e.temp += 3 * s * fall;
            else if (av < ac + Math.toRadians(100)) e.temp -= 4 * s * fall;
        }
    }

    private static double turn(double a) {
        return (a % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI);
    }
}
