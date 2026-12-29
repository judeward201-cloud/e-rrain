package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Volcanoes (G4.1.1.1): where they stand, their shape, that they change nothing elsewhere, and that borders agree. */
class VolcanoesTest {
    private static final GenSettings S = GenSettings.DEFAULT;
    private static final long[] SEEDS = {42, 777, 8675309};

    @Test
    void standOnMeltAndAreRare() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, S);
            List<Volcanoes.Volcano> all = wn.volcanoes.in(-50000, -50000, 50000, 50000).stream().filter(v -> !v.sea() && v.source() != Volcanoes.Source.HOTSPOT).toList();
            assertTrue(all.size() >= 4 && all.size() <= 30, seed + ": " + all.size() + " volcanoes in 100 km squared");
            for (Volcanoes.Volcano v : all) {
                double[] p = RangeField.beltCoords(wn, v.x(), v.z());
                Plates.Melt m = wn.plates.melt(p[0], p[1]);
                assertTrue(v.rift() ? m.rift() > 0 : m.arc() > 0, "no melt under " + v);
                assertTrue(wn.plates.borderDistance(p[0], p[1]) < Plates.ARC_OFF + Plates.ARC_W + 1e-9, "far from any border: " + v);
                assertTrue(v.base() >= Volcanoes.GROUND_LO && v.base() <= Volcanoes.GROUND_HI, "ground under " + v);
            }
        }
    }

    /** Only the plate on top gets an arc, and only on one side of a border. */
    @Test
    void onlyOneSideOfABorderHasAnArc() {
        Plates pl = new Plates(777);
        int arcs = 0;
        for (double x = -20; x < 20; x += 0.05) for (double y = -20; y < 20; y += 0.4) {
            Plates.Melt m = pl.melt(x, y);
            assertTrue(m.arc() >= 0 && m.arc() <= 1 && m.rift() >= 0 && m.rift() <= 1);
            if (m.arc() < 0.5) continue;
            arcs++;
            double d = pl.borderDistance(x, y);
            assertTrue(d <= Plates.ARC_OFF + Plates.ARC_W, "arc " + d + " from the border");
        }
        assertTrue(arcs > 50, "arcs: " + arcs);
    }

    @Test
    void shape() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, S);
            for (Volcanoes.Volcano v : wn.volcanoes.in(-50000, -50000, 50000, 50000)) {
                double rim = v.profile(v.crater());
                assertTrue(v.flat() || rim - v.profile(0) >= 15, "crater of " + v);
                assertEquals(0, v.profile(v.radius()), 1, "foot of " + v);
                double steepest = 0;
                for (double r = v.crater(); r < 2 * v.radius(); r += 10) {
                    assertTrue(v.profile(r + 10) < v.profile(r), "falls all the way: " + v);
                    if (r < v.radius()) steepest = Math.max(steepest, (v.profile(r) - v.profile(r + 10)) / 10);
                }
                if (!v.sea()) assertTrue(v.shield() ? steepest < 0.2 : steepest > 0.35 && steepest < 0.75, steepest + " steep: " + v);
                assertTrue(v.base() + v.height() < 1050, "too high: " + v);
            }
        }
    }

    /** Off the volcanoes the ground is exactly as without them; on them it only rises. */
    @Test
    void onlyRaisesAndOnlyNearby() {
        WorldNoise wn = new WorldNoise(777, S);
        List<Volcanoes.Volcano> all = wn.volcanoes.in(-70000, -70000, 70000, 70000);
        int changed = 0;
        for (double x = -50000; x < 50000; x += 911) for (double z = -50000; z < 50000; z += 907) {
            double g = Terrain.ground(wn, S, x, z, 0), h = Terrain.heightAt(wn, S, x, z, 0);
            assertTrue(h >= g - 1e-9);
            if (h == g) continue;
            changed++;
            double fx = x, fz = z;
            assertTrue(all.stream().anyMatch(v -> Math.hypot(v.x() - fx, v.z() - fz) < v.radius() * Volcanoes.REACH * 1.25), "raised at " + x + "," + z);
        }
        assertTrue(changed > 20 && changed < 1500, "raised points: " + changed);
    }

    /** Arcs and ridges stand on melt, all of them in deep water; islands are few. */
    @Test
    void seaVolcanoesStandWhereThePlatesExplainThem() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, S);
            List<Volcanoes.Volcano> all = wn.volcanoes.in(-50000, -50000, 50000, 50000).stream().filter(Volcanoes.Volcano::sea).toList();
            assertTrue(all.size() >= 10 && all.size() <= 45, seed + ": " + all.size() + " sea volcanoes in 100 km squared");
            long islands = all.stream().filter(v -> Terrain.heightAt(wn, S, v.x() + 1.2 * v.crater(), v.z(), 0) > 0).count();
            assertTrue(islands >= 1 && islands <= 12, seed + ": " + islands + " islands");
            for (Volcanoes.Volcano v : all) {
                assertTrue(v.base() < Volcanoes.SEA_GROUND, "in shallow water: " + v);
                if (v.source() == Volcanoes.Source.HOTSPOT) continue;
                double[] p = RangeField.beltCoords(wn, v.x(), v.z());
                Plates.Melt m = wn.plates.melt(p[0], p[1]);
                assertTrue(v.rift() ? m.rift() > 0 : m.arc() > 0, "no melt under " + v);
            }
        }
    }

    /** Seed 777: one line on one plate, each volcano older than the last and further along the plate's drift. */
    @Test
    void aHotspotLeavesALineThatAgesAlongTheDrift() {
        WorldNoise wn = new WorldNoise(777, S);
        List<Volcanoes.Volcano> line = wn.volcanoes.in(2000, 7000, 15000, 18000).stream()
                .filter(v -> v.source() == Volcanoes.Source.HOTSPOT).sorted(java.util.Comparator.comparingDouble(Volcanoes.Volcano::age)).toList();
        assertEquals(4, line.size());
        double[] p = RangeField.beltCoords(wn, line.get(0).x(), line.get(0).z());
        Plates.Plate plate = wn.plates.plateAt(p[0], p[1]);
        for (int k = 1; k < line.size(); k++) {
            Volcanoes.Volcano a = line.get(k - 1), b = line.get(k);
            double[] q = RangeField.beltCoords(wn, b.x(), b.z()), d = wn.plates.drift(plate, q[0], q[1]);
            double dx = b.x() - a.x(), dz = b.z() - a.z(), len = Math.hypot(dx, dz);
            assertEquals(plate, wn.plates.plateAt(q[0], q[1]));
            assertTrue(len > 1500 && len < 6000, "gap " + len);
            assertTrue((dx * d[0] + dz * d[1]) / (len * Math.hypot(d[0], d[1])) > 0.8, "off the drift: " + a + " " + b);
        }
    }

    private static List<Volcanoes.Volcano> landHotspots(WorldNoise wn, double x0, double z0, double x1, double z1) {
        return wn.volcanoes.in(x0, z0, x1, z1).stream().filter(v -> !v.sea() && v.source() == Volcanoes.Source.HOTSPOT).toList();
    }

    /** G4.1.1.4: at most one line per 200 x 200 km of land, far from plate borders, on dry ground that is not high; older along the drift. */
    @Test
    void hotspotsUnderLandAreFewAndFarFromBorders() {
        int lines = 0;
        double land = 0;
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, S);
            int half = 2 * Volcanoes.LAND_CELL;
            for (int z = -half; z < half; z += 8192) for (int x = -half; x < half; x += 8192) if (Terrain.ground(wn, S, x, z, 0) > 0) land += 8.192 * 8.192;
            Volcanoes.Volcano last = null;
            List<Volcanoes.Volcano> line = new java.util.ArrayList<>(), youngest = new java.util.ArrayList<>();
            java.util.Set<Long> keys = new java.util.HashSet<>();
            for (Volcanoes.Volcano v : landHotspots(wn, -half, -half, half, half)) {
                assertTrue(v.key() >>> 56 >= 64 && keys.add(v.key()), "number not its own: " + v);
                double[] p = RangeField.beltCoords(wn, v.x(), v.z());
                assertTrue(wn.plates.borderDistance(p[0], p[1]) >= Volcanoes.LAND_BORDER, "near a border: " + v);
                assertTrue(v.base() >= Volcanoes.GROUND_LO && v.base() <= Volcanoes.GROUND_HI, "ground under " + v);
                for (int k = 0; k < 24; k++) {
                    double a = k * Math.PI / 12, r = v.radius() * Volcanoes.LAND_DRY;
                    assertTrue(Terrain.ground(wn, S, v.x() + r * Math.cos(a), v.z() + r * Math.sin(a), 0) > 0, "at the coast: " + v);
                }
                double[] d = wn.plates.drift(wn.plates.plateAt(p[0], p[1]), p[0], p[1]);
                double gap = last == null ? 1e9 : Math.hypot(v.x() - last.x(), v.z() - last.z());
                if (gap > 40000) { // the first of another line
                    lines++;
                    standsWell(wn, line);
                    line.clear();
                    for (Volcanoes.Volcano o : youngest) assertTrue(Math.hypot(o.x() - v.x(), o.z() - v.z()) > 50000, "two lines close together: " + o + " " + v);
                    youngest.add(v);
                }
                else {
                    assertTrue(v.age() > last.age() && gap > 2500, "not older or too close: " + last + " " + v);
                    assertTrue(((v.x() - last.x()) * d[0] + (v.z() - last.z()) * d[1]) / (gap * Math.hypot(d[0], d[1])) > 0.7, "off the drift: " + last + " " + v);
                }
                last = v;
                line.add(v);
            }
            standsWell(wn, line);
        }
        assertTrue(lines >= 3 && lines <= land / 40000, lines + " lines on " + land + " km2 of land");
    }

    /** A line neither closes a valley nor stands in a wide old hollow, where the plan's rivers run straight (seed 42 -162193, -342595 did: 48 km2). */
    private static void standsWell(WorldNoise wn, List<Volcanoes.Volcano> line) {
        if (line.isEmpty()) return;
        double[] hollow = wn.volcanoes.hollows(line.toArray(new Volcanoes.Volcano[0]));
        assertTrue(hollow[0] <= Volcanoes.LAND_DAMMED, "closes a valley: " + line);
        assertTrue(hollow[1] <= Volcanoes.LAND_HOLLOW, "in a hollow of " + hollow[1] + " km2: " + line);
    }

    /** The same volcanoes and the same ground, whichever square asks, and nothing but them is new. */
    @Test
    void hotspotsUnderLandChangeNothingElse() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, S), fresh = new WorldNoise(seed, S);
            int half = 160000;
            List<Volcanoes.Volcano> all = wn.volcanoes.in(-half, -half, half, half), hot = landHotspots(wn, -half, -half, half, half);
            Volcanoes.LAND_HOTSPOTS = false;
            try {
                assertEquals(new WorldNoise(seed, S).volcanoes.in(-half, -half, half, half), all.stream().filter(v -> !hot.contains(v)).toList());
            } finally {
                Volcanoes.LAND_HOTSPOTS = true;
            }
            java.util.Set<Volcanoes.Volcano> pieces = new java.util.HashSet<>();
            for (int z = half - 8192; z >= -half - 8192; z -= 8192) for (int x = half - 8192; x >= -half - 8192; x -= 8192)
                for (Volcanoes.Volcano v : landHotspots(fresh, Math.max(x, -half), Math.max(z, -half), x + 8192, z + 8192)) assertTrue(pieces.add(v), "twice: " + v);
            assertEquals(new java.util.HashSet<>(hot), pieces);
            for (Volcanoes.Volcano v : hot) for (int k = -60; k <= 60; k++)
                assertEquals(Terrain.heightAt(wn, S, v.x() + k * 150, v.z() + k * 40, 0), Terrain.heightAt(fresh, S, v.x() + k * 150, v.z() + k * 40, 0));
        }
    }

    /** Land that no land volcano touches stays as it was, so coasts do not move. */
    @Test
    void seaVolcanoesLeaveTheLandAlone() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, S);
            List<Volcanoes.Volcano> all = wn.volcanoes.in(-60000, -60000, 60000, 60000);
            int land = 0, raised = 0;
            for (Volcanoes.Volcano v : all) if (v.sea()) for (int k = 0; k < 400; k++) {
                double a = k * 2.4, r = v.radius() * 2.4 * Math.sqrt((k + 0.5) / 400), x = v.x() + r * Math.cos(a), z = v.z() + r * Math.sin(a);
                double g = Terrain.ground(wn, S, x, z, 0);
                if (g <= 0 || all.stream().anyMatch(o -> !o.sea() && Math.hypot(o.x() - x, o.z() - z) < 2.5 * o.radius())) continue;
                land++;
                if (Terrain.heightAt(wn, S, x, z, 0) > g + 1) raised++;
            }
            assertTrue(raised <= land / 50, seed + ": " + raised + " of " + land + " land points raised");
        }
    }

    /** Old ones are planed off under water, and how far one sinks fades to nothing at its foot. */
    @Test
    void oldSeaVolcanoesSink() {
        int flat = 0;
        for (long seed : SEEDS) for (Volcanoes.Volcano v : new WorldNoise(seed, S).volcanoes.in(-50000, -50000, 50000, 50000)) {
            assertEquals(0, v.sunk(v.radius()), 1e-6);
            assertTrue(v.sunk(v.radius() * 0.98) < 6, "step in the sinking of " + v);
            if (!v.sea() || v.flat()) assertEquals(0, v.sunk(0));
            if (!v.flat()) continue;
            flat++;
            assertTrue(v.age() > Volcanoes.PLANED && v.cut() < -5 && v.cut() > -70, "top of " + v);
        }
        assertTrue(flat >= 3, "flat tops: " + flat);
    }

    /** No step anywhere, also where a volcano leaves the reach of a lookup cell. */
    @Test
    void continuous() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, S);
            for (Volcanoes.Volcano v : wn.volcanoes.in(-50000, -50000, 50000, 50000)) for (int dir = 0; dir < 3; dir++) {
                double a = dir * 2.1 + 0.3, last = 0, lastG = 0;
                for (double r = 0; r < v.radius() * 2.7; r += 4) {
                    double x = v.x() + r * Math.cos(a), z = v.z() + r * Math.sin(a), h = Terrain.heightAt(wn, S, x, z, 0), g = Terrain.ground(wn, S, x, z, 0);
                    // A volcano adds no steeper step than its own crater wall to what the ground does by itself.
                    if (r > 0) assertTrue(Math.abs(h - last) < Math.abs(g - lastG) + 7, "step of " + (h - last) + " (ground " + (g - lastG) + ") at " + x + "," + z + ", " + r / v.radius() + " radii from " + v);
                    last = h; lastG = g;
                }
            }
        }
    }

    @Test
    void sameInAnyOrderAndOnFreshNoise() {
        WorldNoise a = new WorldNoise(777, S), b = new WorldNoise(777, S);
        double[] first = new double[400];
        for (int k = 0; k < 400; k++) first[k] = Terrain.heightAt(a, S, -14700 + k * 10, 17942, 0);
        for (int k = 399; k >= 0; k--) assertEquals(first[k], Terrain.heightAt(b, S, -14700 + k * 10, 17942, 0));
    }

    @Test
    void madeOfVolcanicRock() {
        WorldNoise wn = new WorldNoise(777, S);
        RockField rf = new RockField(wn);
        for (Volcanoes.Volcano v : wn.volcanoes.in(-50000, -50000, 50000, 50000)) {
            rf.column((int) v.x(), (int) v.z());
            assertEquals(RockField.VOLCANIC, rf.rock((int) (63 + v.base() + v.height() / 2)), "rock of " + v);
        }
    }

    @Test
    void oldOnesWearFasterThanYoungOnes() {
        assertEquals(1, Volcanoes.carving(Volcanoes.PLAIN), 1e-9);
        assertEquals(1, Volcanoes.infill(Volcanoes.PLAIN), 1e-9);
        assertEquals(0, Volcanoes.infill(0), 1e-9);
        for (double t = 0; t < 1; t += 0.05) assertTrue(Volcanoes.carving(t + 0.05) > Volcanoes.carving(t));
    }
}
