package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.gen.underground.CaveEntrances;
import com.earthterrain.gen.underground.CaveField;
import com.earthterrain.gen.underground.WaterGuard;
import java.util.ArrayDeque;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.7.2.1.2: sea caves are gaps with sea water under a roof that holds; the height map keeps the cliff's top over them, their water
 * is shut in, nothing else digs or stands in them, and they are the same whoever asks first.
 */
@Tag("slow")
class SeaCavesTest {
    private static final int SEA = ColumnSampler.SEA_TOP;
    /** Worn spots of caves of seed 42, big and small. */
    private static final int[][] SPOTS = {{1532, 4638}, {6282, 3172}, {1558, -2594}, {606, 4140}, {-4058, -4688}, {1442, -2118}};
    static final RiverScan.Source SRC = new RiverScan.Source(42, null);

    /** The same world, but with no cave or cove found so far. */
    record Again(RegionSource src) implements RegionSource {
        @Override public long seed() { return src.seed(); }
        @Override public GenSettings settings() { return src.settings(); }
        @Override public WorldNoise noise() { return src.noise(); }
        @Override public RegionMaps region(int rx, int rz) { return src.region(rx, rz); }
        @Override public boolean equals(Object o) { return this == o; }
        @Override public int hashCode() { return System.identityHashCode(this); }
    }

    private static SeaCaves.Cave cave(int[] s) { return cave(SRC, s); }

    static SeaCaves.Cave cave(RegionSource src, int[] s) {
        SeaCaves.Cave v = new SeaCaves(src).cave(Math.floorDiv(s[0], SeaCaves.CELL), Math.floorDiv(s[1], SeaCaves.CELL));
        assertTrue(v != null, "no cave at " + s[0] + "," + s[1]);
        return v;
    }

    /** Columns of the cave's square and {@code m} blocks round it. */
    static ColumnSampler.Column[] square(ColumnSampler cs, SeaCaves.Cave v, int m) {
        int n = v.n() + 2 * m;
        ColumnSampler.Column[] c = new ColumnSampler.Column[n * n];
        for (int i = 0; i < n * n; i++) cs.sample(v.x0() - m + i % n, v.z0() - m + i / n, c[i] = new ColumnSampler.Column());
        return c;
    }

    static boolean solid(ColumnSampler.Column c, int y) { return y <= c.surfaceY && !c.gap(y); }

    static boolean water(ColumnSampler.Column c, int y) { return c.caveWater(y) || y > c.surfaceY && y <= c.waterTop; }

    private static final int[][] NB = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    @Test
    void cliffTopStaysAndWaterIsShutIn() {
        for (int[] s : SPOTS) whole(SRC, s);
    }

    /** Two caves with only a few blocks of rock between them: each is whole by itself. */
    @Test
    void cavesSideBySide() {
        int[] a = {16736, -14510}, b = {16726, -14510};
        RiverScan.Source src = new RiverScan.Source(8675309, null);
        SeaCaves.Cave v = cave(src, a), w = cave(src, b);
        assertEquals(WaveWear.CAVE, v.kind());
        assertEquals(WaveWear.CAVE, w.kind());
        assertTrue(gap(v, w) <= 8, "caves " + gap(v, w) + " apart: no longer side by side, WaveWearScan amount lists others");
        whole(src, a);
        whole(src, b);
    }

    /** Blocks between the nearest columns of two caves. */
    static double gap(SeaCaves.Cave v, SeaCaves.Cave w) {
        double gap = Double.MAX_VALUE;
        for (int i = 0; i < v.n() * v.n(); i++) {
            int x = v.x0() + i % v.n(), z = v.z0() + i / v.n();
            if (!v.has(x, z)) continue;
            for (int k = 0; k < w.n() * w.n(); k++) {
                int p = w.x0() + k % w.n(), q = w.z0() + k / w.n();
                if (w.has(p, q)) gap = Math.min(gap, Math.hypot(x - p, z - q));
            }
        }
        return gap;
    }

    private static void whole(RegionSource src, int[] s) {
        {
            SeaCaves.Cave v = cave(src, s);
            SeaCaves all = new SeaCaves(src);
            ColumnSampler plain = new ColumnSampler(src);
            ColumnSampler.Column g = new ColumnSampler.Column();
            int n = v.n() + 4, roofed = 0;
            ColumnSampler.Column[] c = square(new ColumnSampler(src), v, 2);
            for (int i = 0; i < n * n; i++) {
                int x = v.x0() - 2 + i % n, z = v.z0() - 2 + i / n;
                String at = x + "," + z;
                ColumnSampler.Column a = c[i];
                plain.sampleGround(x, z, g);
                if (!v.has(x, z) && all.has(x, z)) continue; // another cave beside it
                if (!v.has(x, z)) {
                    assertFalse(a.seaCave);
                    if (a.lip == 0) assertEquals(g.surfaceY, a.surfaceY, "ground beside a cave changed at " + at);
                } else if (a.seaCave) {
                    roofed++;
                    assertEquals(g.surfaceY, a.surfaceY, "cliff top changed at " + at);
                    assertEquals(0, a.lip, "overhang on a cave at " + at);
                    assertEquals(Integer.MIN_VALUE, a.waterTop, "the height map sees the cave's water at " + at);
                    assertTrue(a.surfaceY - a.roofLo + 1 >= WaveWear.ROOF, "thin roof at " + at);
                    assertTrue(a.roofLo > SEA + 2, "no air at " + at);
                } else {
                    assertEquals(SEA, a.waterTop, "open part is not sea at " + at);
                    assertTrue(g.surfaceY < SEA + WaveWear.OPENING + 8, "high cliff opened to the sky at " + at);
                }
                if (!v.has(x, z)) continue;
                assertTrue(a.groundY() < SEA && a.groundY() >= SEA - 5, "floor at " + a.groundY() + " at " + at);
                // Beside and under the water there is only rock or more water at the same level.
                for (int[] d : NB) for (int y = a.groundY() + 1; y <= SEA; y++) {
                    ColumnSampler.Column b = c[i + d[0] + d[1] * n];
                    assertTrue(solid(b, y) || water(b, y), "water runs out at " + at + " y " + y);
                }
            }
            assertTrue(roofed >= 25, "only " + roofed + " roofed columns");
            joined(v, c, n);
            held(v, c, n);
        }
    }

    /** From the open sea one can swim to every column of the cave. */
    static void joined(SeaCaves.Cave v, ColumnSampler.Column[] c, int n) {
        boolean[] seen = new boolean[n * n];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int i = 0; i < n * n; i++) if (water(c[i], SEA) && !c[i].seaCave && !v.has(v.x0() - 2 + i % n, v.z0() - 2 + i / n)) { seen[i] = true; q.add(i); }
        while (!q.isEmpty()) {
            int i = q.poll();
            for (int[] d : NB) {
                int x = i % n + d[0], z = i / n + d[1], b = z * n + x;
                if (x < 0 || z < 0 || x >= n || z >= n || seen[b] || !water(c[b], SEA)) continue;
                seen[b] = true;
                q.add(b);
            }
        }
        for (int i = 0; i < n * n; i++) assertTrue(seen[i] || !c[i].seaCave || !v.has(v.x0() - 2 + i % n, v.z0() - 2 + i / n), "cave column cut off from the sea");
    }

    /** Every roof column reaches solid ground sideways through roof. */
    static void held(SeaCaves.Cave v, ColumnSampler.Column[] c, int n) {
        boolean[] seen = new boolean[n * n];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int i = 0; i < n * n; i++) if (!c[i].seaCave && c[i].surfaceY >= SEA) { seen[i] = true; q.add(i); }
        while (!q.isEmpty()) {
            int i = q.poll();
            for (int[] d : NB) {
                int x = i % n + d[0], z = i / n + d[1], b = z * n + x;
                if (x < 0 || z < 0 || x >= n || z >= n || seen[b] || !c[b].seaCave) continue;
                int from = c[i].seaCave ? c[i].roofLo : c[i].groundY() - 60;
                if (Math.max(from, c[b].roofLo) > Math.min(c[i].seaCave ? c[i].surfaceY : c[i].groundY(), c[b].surfaceY)) continue;
                seen[b] = true;
                q.add(b);
            }
        }
        for (int i = 0; i < n * n; i++) assertTrue(seen[i] || !c[i].seaCave || !v.has(v.x0() - 2 + i % n, v.z0() - 2 + i / n), "roof hangs in the air");
    }

    @Test
    void sameInAnyOrderAndAcrossBorders() {
        sameEverywhere(SRC, SPOTS[0]);
        sameEverywhere(SRC, SPOTS[4]);
        RiverScan.Source src = new RiverScan.Source(777, null);
        int[] border = {-62, 5874};
        assertTrue(WaveWearScan.border(new ColumnSampler(src), border[0], border[1], 30), "not on a region border any more: WaveWearScan caves lists others");
        sameEverywhere(src, border);
    }

    static void sameEverywhere(RegionSource src, int[] s) {
        SeaCaves.Cave v = cave(src, s);
        ColumnSampler.Column[] c = square(new ColumnSampler(src), v, 0);
        RegionSource again = new Again(src);
        ColumnSampler.Column a = new ColumnSampler.Column();
        int x1 = v.x0() + v.n() - 1, z1 = v.z0() + v.n() - 1;
        // Chunk by chunk from the far corner, a new sampler for each as the chunk fill does.
        for (int cz = z1 >> 4; cz >= v.z0() >> 4; cz--) for (int cx = x1 >> 4; cx >= v.x0() >> 4; cx--) {
            ColumnSampler cs = new ColumnSampler(again);
            cs.prepareRivers(cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15);
            for (int i = 255; i >= 0; i--) {
                int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4), k = v.at(x, z);
                if (k < 0) continue;
                cs.sample(x, z, a);
                assertEquals(c[k].surfaceY, a.surfaceY, "top differs at " + x + "," + z);
                assertEquals(c[k].roofLo, a.roofLo, "roof differs at " + x + "," + z);
                assertEquals(c[k].groundY(), a.groundY(), "floor differs at " + x + "," + z);
            }
        }
    }

    /** Far terrain shows the whole cliff; trees and other things that ask for the height stand on it. */
    @Test
    void farTerrainKeepsTheCliff() {
        SeaCaves.Cave v = cave(SPOTS[0]);
        FarColumn<String> far = new FarColumn<>(new ColumnSampler(SRC), new Names(), -512, 2032);
        ColumnSampler plain = new ColumnSampler(SRC);
        ColumnSampler.Column g = new ColumnSampler.Column();
        int seen = 0;
        for (int i = 0; i < v.roof().length; i++) {
            if (v.roof()[i] == SeaCaves.NONE || v.roof()[i] == SeaCaves.OPEN) continue;
            int x = v.x0() + i % v.n(), z = v.z0() + i / v.n(), next = Integer.MAX_VALUE;
            plain.sampleGround(x, z, g);
            for (FarColumn.Run<String> r : far.build(x, z, false)) {
                if (next != Integer.MAX_VALUE) assertEquals(next, r.top(), "hole in the far cliff");
                else assertEquals(g.surfaceY + 1, r.top());
                next = r.bottom();
                assertFalse(r.state().equals("water") || r.state().equals("air"), r.state() + " in the far cliff at " + x + "," + z);
            }
            seen++;
        }
        assertTrue(seen > 100);
    }

    /** Blocks as the chunk fill asks for them: null (air) in the gap over the water. */
    static final class Names implements FarColumn.Palette<String> {
        private ColumnSampler.Column c;
        @Override public String water() { return "water"; }
        @Override public String air() { return "air"; }
        @Override public String stone() { return "stone"; }
        @Override public String deepslate() { return "deepslate"; }
        @Override public String leaves(FarColumn.Tree t) { return "leaves"; }
        @Override public String ice() { return "ice"; }
        @Override public String snow(int layers) { return "snow"; }
        @Override public String underSnow(String top) { return top; }
        @Override public boolean cold(BiomeId b) { return false; }
        @Override public void begin(int x, int z, ColumnSampler.Column c) { this.c = c; }
        @Override public String at(int y) { return c.caveWater(y) ? "water" : c.gap(y) ? "air" : "rock"; }
    }

    @Test
    void nothingElseDigsOrStandsThere() {
        CaveEntrances entrances = new CaveEntrances(new CaveField(42), SRC);
        for (int[] s : SPOTS) {
            SeaCaves.Cave v = cave(s);
            ColumnSampler cs = new ColumnSampler(SRC);
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int cz = (v.z0() >> 4) - 1; cz <= (v.z0() + v.n() >> 4) + 1; cz++) for (int cx = (v.x0() >> 4) - 1; cx <= (v.x0() + v.n() >> 4) + 1; cx++) {
                int[] top = new int[256];
                boolean[] wet = new boolean[256];
                for (int i = 0; i < 256; i++) { cs.sample(cx * 16 + (i & 15), cz * 16 + (i >> 4), c); top[i] = c.surfaceY; wet[i] = c.waterTop > c.surfaceY; }
                for (boolean ground : new boolean[] {true, false}) {
                    int[] limit = WaterGuard.ceilings(cs, cx * 16, cz * 16, top, wet, ground);
                    for (int i = 0; i < 256; i++) {
                        int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4);
                        for (int dz = -WaterGuard.BESIDE; dz <= WaterGuard.BESIDE; dz += 4) for (int dx = -WaterGuard.BESIDE; dx <= WaterGuard.BESIDE; dx += 4) {
                            int k = v.at(x + dx, z + dz);
                            if (k < 0 || v.roof()[k] == SeaCaves.NONE) continue;
                            assertTrue(limit[i] <= SEA - WaterGuard.BED, "caves may be dug up to " + limit[i] + " at " + x + "," + z);
                        }
                    }
                }
            }
            for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
                CaveEntrances.Entrance e = entrances.at(Math.floorDiv(v.x(), 96) + i, Math.floorDiv(v.z(), 96) + j);
                if (e.kind() == 0) continue;
                for (int z = e.z() - 24; z <= e.z() + 24; z++) for (int x = e.x() - 24; x <= e.x() + 24; x++) assertFalse(v.has(x, z), "cave entrance at a sea cave");
            }
            RockGround rocks = new RockGround(SRC, v.x() >> 4, v.z() >> 4);
            for (int i = 0; i < v.roof().length; i++) {
                if (v.roof()[i] == SeaCaves.NONE || v.roof()[i] == SeaCaves.OPEN) continue;
                int x = v.x0() + i % v.n(), z = v.z0() + i / v.n();
                assertEquals(null, rocks.biome(x, z), "a boulder may stand on a cave");
                cs.sample(x, z, c);
                assertTrue(StructureWater.onWater(cs, x - 3, SEA - 2, z - 3, x + 3, SEA + 6, z + 3, c), "a structure may stand in a cave");
                cs.sample(x, z, c);
                assertFalse(StructureWater.onWater(cs, x - 3, c.surfaceY, z - 3, x + 3, c.surfaceY + 8, z + 3, new ColumnSampler.Column()), "no structure may stand over a cave");
            }
        }
    }
}
