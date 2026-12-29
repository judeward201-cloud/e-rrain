package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.underground.CaveEntrances;
import com.earthterrain.gen.underground.CaveField;
import com.earthterrain.gen.underground.WaterGuard;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.7.2.1.3-4: arches are open to the sea at both ends under a roof held on both sides; stacks are real ground that stands off the
 * land in the sea; water stays at the sea's level, nothing else digs or stands there, and all is the same whoever asks first.
 */
@Tag("slow")
class SeaArchesTest {
    private static final int SEA = ColumnSampler.SEA_TOP;
    private static final RiverScan.Source SRC = SeaCavesTest.SRC, OTHER = new RiverScan.Source(8675309, null);
    /** Worn spots of seed 42 (WaveWearScan caves lists them) and some of seed 8675309. BORDER: a stack of seed 777 where two regions meet (WaveWearScan border tells). */
    private static final int[][] ARCHES = {{-2350, 1418}, {7044, 2476}}, STACKS = {{1700, 3970}, {-4708, -2912}, {-3488, -2694}};
    private static final int[] ARCH = {1438, 3968}, ARCH_2 = {3774, -6240}, STACK = {-7224, -1246};
    private static final int[] BORDER = {-62, 5874};
    private static final int[][] NB = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static SeaCaves.Cave at(RegionSource src, int[] s, int kind) {
        SeaCaves.Cave v = SeaCavesTest.cave(src, s);
        assertEquals(kind, v.kind(), "another kind at " + s[0] + "," + s[1]);
        return v;
    }

    @Test
    void archesAreOpenAtBothEndsUnderAHeldRoof() {
        for (int[] s : ARCHES) arch(SRC, s);
        arch(OTHER, ARCH);
        arch(OTHER, ARCH_2);
    }

    /** Overhangs with a lone low block on the seaward side, which were cut as arches (terrain batch 46). WaveWearScan amount looks at all arches. */
    @Test
    void overhangBesideALoneBlockIsNoArch() {
        overhang(SRC, 6920, 2484);
        overhang(OTHER, 10742, -3720);
    }

    private static void overhang(RegionSource src, int x, int z) {
        SeaCaves.Cave v = new SeaCaves(src).cave(Math.floorDiv(x, SeaCaves.CELL), Math.floorDiv(z, SeaCaves.CELL));
        if (v != null && v.kind() == WaveWear.ARCH) bothSides(v, SeaCavesTest.square(new ColumnSampler(src), v, 6), v.n() + 12, 6);
    }

    static void arch(RegionSource src, int[] s) {
        SeaCaves.Cave v = at(src, s, WaveWear.ARCH);
        ColumnSampler plain = new ColumnSampler(src);
        ColumnSampler.Column g = new ColumnSampler.Column();
        int m = 6, n = v.n() + 2 * m, roofed = 0;
        ColumnSampler.Column[] c = SeaCavesTest.square(new ColumnSampler(src), v, m);
        for (int i = 0; i < n * n; i++) {
            int x = v.x0() - m + i % n, z = v.z0() - m + i / n;
            if (!v.has(x, z)) continue;
            String at = x + "," + z;
            ColumnSampler.Column a = c[i];
            plain.sampleGround(x, z, g);
            if (a.seaCave) {
                roofed++;
                assertTrue(a.arch);
                assertEquals(g.surfaceY, a.surfaceY, "cliff top changed at " + at);
                assertTrue(a.surfaceY - a.roofLo + 1 >= WaveWear.ROOF, "thin roof at " + at);
                assertTrue(a.roofLo > SEA + 2, "no air at " + at);
            } else assertEquals(SEA, a.waterTop, "open part is not sea at " + at);
            assertTrue(a.groundY() < SEA && a.groundY() >= SEA - 5, "floor at " + a.groundY() + " at " + at);
            shutIn(c, i, n, at);
        }
        assertTrue(roofed >= SeaArches.ROOFED, "only " + roofed + " roofed columns");
        SeaCavesTest.held(v, SeaCavesTest.square(new ColumnSampler(src), v, 2), v.n() + 4);
        bothEnds(v, c, n, m);
        bothSides(v, c, n, m);
    }

    /** Beside and under the water there is only rock or more water. */
    private static void shutIn(ColumnSampler.Column[] c, int i, int n, String at) {
        for (int[] d : NB) for (int y = c[i].groundY() + 1; y <= SEA; y++) {
            ColumnSampler.Column b = c[i + d[0] + d[1] * n];
            assertTrue(SeaCavesTest.solid(b, y) || SeaCavesTest.water(b, y), "water runs out at " + at + " y " + y);
        }
    }

    /** The columns under the roof touch open water in two places that meet only through the arch. */
    private static void bothEnds(SeaCaves.Cave v, ColumnSampler.Column[] c, int n, int m) {
        List<Integer> mouths = new ArrayList<>();
        boolean[] seen = new boolean[n * n];
        for (int s = 0; s < n * n; s++) {
            if (seen[s] || c[s].seaCave || !SeaCavesTest.water(c[s], SEA)) continue;
            int touch = 0;
            for (int i : flood(s, seen, n, b -> !c[b].seaCave && SeaCavesTest.water(c[b], SEA)))
                for (int[] d : NB) { int b = step(i, d, n); if (b >= 0 && c[b].seaCave && c[b].arch) touch++; }
            if (touch >= 2) mouths.add(s);
        }
        if (mouths.size() == 1) { // the sea joins round a small tip: then the outer pier stands in it by itself
            assertTrue(pier(c, n), "not open on both sides at " + v.x() + "," + v.z());
            return;
        }
        assertTrue(mouths.size() >= 2, "open at " + mouths.size() + " end(s) at " + v.x() + "," + v.z());
        // One can swim from the one to the other.
        List<Integer> way = flood(mouths.get(0), new boolean[n * n], n, b -> SeaCavesTest.water(c[b], SEA));
        assertTrue(way.contains(mouths.get(1)), "no way through at " + v.x() + "," + v.z());
    }

    /** Whether a piece of dry ground that carries the roof has only sea round it, but for the roof. */
    private static boolean pier(ColumnSampler.Column[] c, int n) {
        boolean[] seen = new boolean[n * n];
        for (int s = 0; s < n * n; s++) {
            if (seen[s] || c[s].seaCave || SeaCavesTest.water(c[s], SEA)) continue;
            boolean edge = false, carries = false;
            for (int i : flood(s, seen, n, b -> !c[b].seaCave && !SeaCavesTest.water(c[b], SEA))) {
                edge |= i % n == 0 || i % n == n - 1 || i / n == 0 || i / n == n - 1;
                for (int[] d : NB) { int b = step(i, d, n); carries |= b >= 0 && c[b].seaCave && c[i].surfaceY >= c[b].roofLo; }
            }
            if (carries && !edge) return true;
        }
        return false;
    }

    /** The roof rests on dry ground in two places that the opening keeps apart. */
    private static void bothSides(SeaCaves.Cave v, ColumnSampler.Column[] c, int n, int m) {
        int rests = (int) rests(c, n).stream().filter(t -> t >= 3).count();
        assertTrue(rests >= 2, "roof rests on " + rests + " side(s) at " + v.x() + "," + v.z());
    }

    /** For every piece of dry ground that carries roof: how many times its columns touch it. */
    static List<Integer> rests(ColumnSampler.Column[] c, int n) {
        boolean[] seen = new boolean[n * n];
        List<Integer> rests = new ArrayList<>();
        for (int s = 0; s < n * n; s++) {
            if (seen[s] || c[s].seaCave || c[s].surfaceY < SEA + WaveWear.LOW_OPENING) continue;
            int touch = 0;
            for (int i : flood(s, seen, n, b -> !c[b].seaCave && c[b].surfaceY >= SEA + WaveWear.LOW_OPENING))
                for (int[] d : NB) { int b = step(i, d, n); if (b >= 0 && c[b].seaCave && c[i].surfaceY >= c[b].roofLo) touch++; }
            if (touch > 0) rests.add(touch);
        }
        return rests;
    }

    private static int step(int i, int[] d, int n) {
        int x = i % n + d[0], z = i / n + d[1];
        return x < 0 || z < 0 || x >= n || z >= n ? -1 : z * n + x;
    }

    private static List<Integer> flood(int s, boolean[] seen, int n, java.util.function.IntPredicate in) {
        List<Integer> l = new ArrayList<>();
        ArrayDeque<Integer> q = new ArrayDeque<>(List.of(s));
        seen[s] = true;
        while (!q.isEmpty()) {
            int i = q.poll();
            l.add(i);
            for (int[] d : NB) {
                int b = step(i, d, n);
                if (b < 0 || seen[b] || !in.test(b)) continue;
                seen[b] = true;
                q.add(b);
            }
        }
        return l;
    }

    @Test
    void stacksStandInTheSea() {
        for (int[] s : STACKS) stack(SRC, s);
        stack(OTHER, STACK);
    }

    @Test
    void stackOnARegionBorder() {
        RiverScan.Source src = new RiverScan.Source(777, null);
        assertTrue(WaveWearScan.border(new ColumnSampler(src), BORDER[0], BORDER[1], 30), "not on a region border any more");
        stack(src, BORDER);
        SeaCavesTest.sameEverywhere(src, BORDER);
        sameBiome(src, BORDER);
    }

    private static void stack(RegionSource src, int[] s) {
        SeaCaves.Cave v = at(src, s, WaveWear.STACK);
        ColumnSampler plain = new ColumnSampler(src);
        ColumnSampler.Column g = new ColumnSampler.Column();
        int m = 12, n = v.n() + 2 * m;
        String where = " at " + s[0] + "," + s[1];
        ColumnSampler.Column[] c = SeaCavesTest.square(new ColumnSampler(src), v, m);
        for (int i = 0; i < n * n; i++) {
            int x = v.x0() - m + i % n, z = v.z0() - m + i / n;
            if (!v.has(x, z)) continue;
            ColumnSampler.Column a = c[i];
            plain.sampleGround(x, z, g);
            assertTrue(a.stack);
            assertFalse(a.seaCave);
            assertEquals(Integer.MIN_VALUE, a.roofLo, "gap in a stack" + where);
            assertTrue(a.surfaceY <= g.surfaceY, "ground raised" + where);
            assertEquals(a.surfaceY < SEA ? SEA : Integer.MIN_VALUE, a.waterTop, "water" + where);
            assertTrue(a.surfaceY >= SEA - 5, "deep hole" + where);
            if (a.surfaceY < SEA) shutIn(c, i, n, x + "," + z);
        }
        // A piece of dry ground with sea all round it.
        boolean[] seen = new boolean[n * n];
        int best = 0, high = 0;
        for (int k = 0; k < n * n; k++) {
            if (seen[k] || c[k].waterTop > c[k].surfaceY) continue;
            boolean edge = false;
            int stands = 0, top = 0;
            for (int i : flood(k, seen, n, b -> c[b].waterTop <= c[b].surfaceY)) {
                edge |= i % n == 0 || i % n == n - 1 || i / n == 0 || i / n == n - 1;
                if (c[i].stack) { stands++; top = Math.max(top, c[i].surfaceY - SEA); }
            }
            if (!edge && stands > best) { best = stands; high = top; }
        }
        assertTrue(best >= 8, "no stack off the land" + where + ": " + best);
        assertTrue(high >= SeaArches.STANDS, "only " + high + " high" + where);
    }

    /** G1.7.2.1.9: what became sea has the sea's biome, in the world's biome map and in the column, and the rest of the coast keeps its own. */
    @Test
    void whatBecameSeaHasTheSeasBiome() {
        int[] sea = new int[3];
        for (int[] s : ARCHES) sea[0] += seaBiome(SRC, s);
        for (int[] s : STACKS) sea[1] += seaBiome(SRC, s);
        for (int[] s : new int[][] {{1532, 4638}, {6282, 3172}, {1558, -2594}}) sea[2] += seaBiome(SRC, s);
        assertTrue(sea[0] > 0 && sea[1] > 50 && sea[2] > 0, "too little sea looked at: " + java.util.Arrays.toString(sea));
        // On a region border: the same from a sampler that finds everything itself, chunk by chunk.
        RiverScan.Source src = new RiverScan.Source(777, null);
        sameBiome(src, new int[] {-62, 5874});
    }

    private static void sameBiome(RegionSource src, int[] s) {
        assertTrue(seaBiome(src, s) > 0);
        SeaCaves.Cave v = SeaCavesTest.cave(src, s);
        RegionSource again = new SeaCavesTest.Again(src);
        ColumnSampler one = new ColumnSampler(src);
        for (int cz = v.z0() + v.n() >> 4; cz >= v.z0() >> 4; cz--) for (int cx = v.x0() + v.n() >> 4; cx >= v.x0() >> 4; cx--) {
            ColumnSampler cs = new ColumnSampler(again);
            for (int i = 255; i >= 0; i -= 3) {
                int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4);
                assertEquals(one.surfaceBiomeAt(x, z), cs.surfaceBiomeAt(x, z), "biome differs at " + x + "," + z);
            }
        }
    }

    /** How many columns of a cave, arch or stack became sea; all of them must have a sea biome. */
    private static int seaBiome(RegionSource src, int[] s) {
        SeaCaves.Cave v = SeaCavesTest.cave(src, s);
        ColumnSampler cs = new ColumnSampler(src), plain = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column(), g = new ColumnSampler.Column();
        int sea = 0;
        for (int i = 0; i < v.roof().length; i++) {
            int x = v.x0() + i % v.n(), z = v.z0() + i / v.n();
            if (!v.has(x, z)) continue;
            cs.sample(x, z, c);
            plain.sampleGround(x, z, g);
            String at = " at " + x + "," + z;
            if (c.waterTop > c.surfaceY) {
                sea++;
                assertEquals(Biomes.sea(c.temp, false), c.biome, "column biome" + at);
                assertEquals(c.biome, cs.surfaceBiomeAt(x, z), "biome map" + at);
                assertEquals(c.surfaceY, cs.surfaceYAt(x, z), "ground of the biome map" + at);
                assertTrue(cs.wornToSea(x, z), "not told to the chunk" + at);
            } else {
                assertEquals(g.biome, c.biome, "biome of dry ground changed" + at);
                assertEquals(g.biome, cs.surfaceBiomeAt(x, z), "biome map of dry ground changed" + at);
                assertFalse(cs.wornToSea(x, z));
            }
        }
        return sea;
    }

    @Test
    void roofIsThickerOverAWiderSpan() {
        assertTrue(SeaArches.thick(2.4) >= WaveWear.ROOF + 1);
        assertTrue(SeaArches.thick(4.6) > SeaArches.thick(2.4));
        WaveWear.Wear w = new WaveWear.Wear();
        w.width = 10;
        w.through = 11;
        double narrow = SeaArches.half(w);
        w.through = 18;
        assertTrue(SeaArches.half(w) > narrow, "more wear, wider opening");
    }

    @Test
    void sameInAnyOrderAndAcrossBorders() {
        SeaCavesTest.sameEverywhere(SRC, ARCHES[0]);
        SeaCavesTest.sameEverywhere(SRC, STACKS[0]);
        SeaCavesTest.sameEverywhere(OTHER, STACK);
    }

    /** From afar one sees through an arch, and a stack stands in the water. */
    @Test
    void farTerrainShowsThem() {
        FarColumn<String> far = new FarColumn<>(new ColumnSampler(SRC), new SeaCavesTest.Names(), -512, 2032);
        ColumnSampler cs = new ColumnSampler(SRC);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int open = 0;
        for (int[] s : new int[][] {ARCHES[0], STACKS[0]}) {
            SeaCaves.Cave v = SeaCavesTest.cave(SRC, s);
            for (int i = 0; i < v.roof().length; i++) {
                int x = v.x0() + i % v.n(), z = v.z0() + i / v.n(), next = Integer.MAX_VALUE;
                if (!v.has(x, z)) continue;
                cs.sample(x, z, c);
                for (FarColumn.Run<String> r : far.build(x, z, false)) {
                    if (next == Integer.MAX_VALUE) assertEquals(Math.max(c.surfaceY, c.waterTop) + 1, r.top(), "far height at " + x + "," + z);
                    else assertEquals(next, r.top());
                    next = r.bottom();
                    if (!r.state().equals("air")) continue;
                    open++;
                    assertEquals(c.roofLo, r.top());
                    assertEquals(SEA + 1, r.bottom());
                }
            }
        }
        assertTrue(open >= SeaArches.ROOFED);
    }

    @Test
    void nothingElseDigsOrStandsThere() {
        CaveEntrances entrances = new CaveEntrances(new CaveField(42), SRC);
        for (int[] s : new int[][] {ARCHES[0], ARCHES[1], STACKS[0], STACKS[1]}) {
            SeaCaves.Cave v = SeaCavesTest.cave(SRC, s);
            ColumnSampler cs = new ColumnSampler(SRC);
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
                CaveEntrances.Entrance e = entrances.at(Math.floorDiv(v.x(), 96) + i, Math.floorDiv(v.z(), 96) + j);
                if (e.kind() == 0) continue;
                for (int z = e.z() - 24; z <= e.z() + 24; z++) for (int x = e.x() - 24; x <= e.x() + 24; x++) assertFalse(v.has(x, z), "cave entrance there");
            }
            for (int cz = v.z0() >> 4; cz <= v.z0() + v.n() >> 4; cz++) for (int cx = v.x0() >> 4; cx <= v.x0() + v.n() >> 4; cx++) {
                int[] top = new int[256];
                boolean[] wet = new boolean[256];
                for (int i = 0; i < 256; i++) { cs.sample(cx * 16 + (i & 15), cz * 16 + (i >> 4), c); top[i] = c.surfaceY; wet[i] = c.waterTop > c.surfaceY; }
                int[] limit = WaterGuard.ceilings(cs, cx * 16, cz * 16, top, wet, true);
                for (int i = 0; i < 256; i++) if (v.has(cx * 16 + (i & 15), cz * 16 + (i >> 4))) assertTrue(limit[i] <= SEA - WaterGuard.BED, "caves up to " + limit[i]);
            }
            RockGround rocks = new RockGround(SRC, v.x() >> 4, v.z() >> 4);
            for (int i = 0; i < v.roof().length; i++) {
                int x = v.x0() + i % v.n(), z = v.z0() + i / v.n();
                if (!v.has(x, z)) continue;
                cs.sample(x, z, c);
                if (c.seaCave || c.waterTop > c.surfaceY) assertNull(rocks.biome(x, z), "a boulder on the arch or in the water");
                if (c.seaCave) assertTrue(StructureWater.onWater(cs, x - 3, SEA - 2, z - 3, x + 3, SEA + 6, z + 3, new ColumnSampler.Column()), "a structure in the arch");
                else if (c.stack) assertTrue(StructureWater.onWater(cs, x - 3, c.surfaceY, z - 3, x + 3, c.surfaceY + 8, z + 3, new ColumnSampler.Column()), "a structure on a stack");
            }
        }
    }
}
