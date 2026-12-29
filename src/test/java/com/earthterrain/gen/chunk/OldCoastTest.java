package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayDeque;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.7.2.1.10: large stacks and arches left of the old coast. They stand as high as their cliff, every roof rests on both sides of a smooth opening one can swim
 * through, nothing floats or is cut off at a border, and all is the same whoever asks first.
 */
@Tag("slow")
class OldCoastTest {
    private static final int SEA = ColumnSampler.SEA_TOP;
    /** {seed, x, z}, from "WaveWearScan old 3 seed". BORDER lies where two regions meet. */
    static final int[][] STACKS = {{42, 642, 498}, {42, 1344, -2874}, {777, -1896, 10296}, {8675309, -5706, -1926}},
        ARCHES = {{42, -7014, -5850}, {42, 10848, 1602}, {777, -108, 3744}, {777, 1686, 2034}};
    static final int[] BORDER = {777, -90, 5604};
    private static final int[][] NB = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final java.util.Map<Integer, RiverScan.Source> SOURCES = new java.util.concurrent.ConcurrentHashMap<>();

    static RegionSource src(int[] s) { return SOURCES.computeIfAbsent(s[0], k -> new RiverScan.Source(k, null)); }

    static OldCoast.Rib rib(RegionSource src, int[] s) {
        OldCoast old = new OldCoast(src);
        OldCoast.Rib r = old.rib(Math.floorDiv(s[1], OldCoast.CELL), Math.floorDiv(s[2], OldCoast.CELL));
        if (r == null) r = old.chalk.rib(Math.floorDiv(s[1], OldCoast.CELL), Math.floorDiv(s[2], OldCoast.CELL)); // ChalkCoastTest
        assertTrue(r != null, "no old coast at " + s[1] + "," + s[2] + " (WaveWearScan old lists others)");
        return r;
    }

    /** The columns of its square and {@code m} blocks round it. */
    static ColumnSampler.Column[] square(RegionSource src, OldCoast.Rib r, int m) {
        ColumnSampler cs = new ColumnSampler(src);
        int n = r.n() + 2 * m;
        ColumnSampler.Column[] c = new ColumnSampler.Column[n * n];
        for (int i = 0; i < n * n; i++) cs.sample(r.x0() - m + i % n, r.z0() - m + i / n, c[i] = new ColumnSampler.Column());
        return c;
    }

    /** Seen from the water a vault rises in ever smaller steps to its crown and falls the same way: no bump, no notch, no jump near the crown. */
    @Test
    void vaultIsRoundAndSmooth() {
        Simplex noise = src(new int[] {42}).noise().rock;
        for (double span = 9; span <= 32; span += 1.7) for (double across = -1; across <= 1; across += 0.25) {
            OldCoast.Opening o = new OldCoast.Opening(40, span / 2, 0.95 * span + 4);
            int before = 0, step = 99, crown = 0;
            boolean falls = false;
            for (int u = 10; u < 70; u++) {
                int v = (int) Math.round(Math.max(0, OldCoast.vault(o, u, across, noise)));
                crown = Math.max(crown, v);
                if (v < before) falls = true;
                if (falls) assertTrue(v <= before, "a second bump in a span of " + span);
                else if (v > before && before > 0) { assertTrue(v - before <= step + 1, "steps grow toward the crown"); step = v - before; }
                before = v;
            }
            assertTrue(crown >= o.high() - 1 && crown <= o.high() * 1.13 + 1, crown + " high instead of " + o.high());
        }
    }

    @Test
    void stacksAreAsHighAsTheirCliff() {
        int tall = 0;
        for (int[] s : STACKS) {
            OldCoast.Rib r = rib(src(s), s);
            whole(src(s), s);
            assertTrue(r.stacks() > 0);
            for (OldCoast.Piece p : r.pieces()) {
                if (p.a() < 0) continue;
                int top = r.high(p);
                assertTrue(top >= 0.7 * r.cliff() && top >= p.high() - 8, "a stack of " + top + " off a cliff of " + r.cliff() + " at " + s[1] + "," + s[2]);
                if (top >= 45) tall++;
            }
        }
        assertTrue(tall > 0, "no very tall stack");
    }

    @Test
    void archesRestOnBothSides() {
        for (int[] s : ARCHES) {
            OldCoast.Rib r = rib(src(s), s);
            assertTrue(r.arches() > 0, "no arch at " + s[1] + "," + s[2]);
            whole(src(s), s);
            ColumnSampler.Column[] c = square(src(s), r, 2);
            int n = r.n() + 4;
            assertTrue(SeaArchesTest.rests(c, n).stream().filter(t -> t >= 3).count() >= 2, "roof rests on one side only at " + s[1] + "," + s[2]);
            for (OldCoast.Piece p : r.pieces()) for (OldCoast.Opening o : p.open()) {
                // One can swim straight through, from the open water on the one side to that on the other.
                int swum = 0, roofed = 0;
                for (double v = -p.half() - 9; v <= p.half() + 9; v += 0.5) {
                    int x = (int) Math.round(r.x() + o.at() * Math.cos(r.way()) - v * Math.sin(r.way())), z = (int) Math.round(r.z() + o.at() * Math.sin(r.way()) + v * Math.cos(r.way()));
                    ColumnSampler.Column a = c[(z - r.z0() + 2) * n + x - r.x0() + 2];
                    assertTrue(SeaCavesTest.water(a, SEA) && SeaCavesTest.water(a, SEA - 1), "blocked at " + x + "," + z);
                    if (a.seaCave) { roofed++; assertTrue(a.roofLo - SEA - 1 >= o.high() - 2, "low roof at " + x + "," + z); }
                    swum++;
                }
                assertTrue(swum > 0 && roofed >= 8, "only " + roofed / 2 + " blocks under the roof");
            }
        }
    }

    /** What holds for everything left of the old coast. */
    static void whole(RegionSource src, int[] s) {
        OldCoast.Rib r = rib(src, s);
        ColumnSampler plain = new ColumnSampler(src), cs = new ColumnSampler(src);
        SeaCaves caves = new SeaCaves(src);
        ColumnSampler.Column g = new ColumnSampler.Column();
        ColumnSampler.Column[] c = square(src, r, 2);
        int n = r.n() + 4, turf = 0;
        for (int i = 0; i < n * n; i++) {
            int x = r.x0() - 2 + i % n, z = r.z0() - 2 + i / n;
            ColumnSampler.Column a = c[i];
            String at = " at " + x + "," + z;
            if (r.at(x, z) < 0) continue;
            assertTrue(i % n > 2 && i / n > 2 && i % n < n - 3 && i / n < n - 3, "cut off at the edge of its square" + at);
            plain.sampleGround(x, z, g);
            assertFalse(g.river || g.lake, "in a river or lake" + at);
            assertTrue(a.stack);
            assertEquals(0, a.lip);
            assertTrue(a.surfaceY >= g.surfaceY || a.groundY() == SEA - 3, "ground lowered" + at);
            assertEquals(a.surfaceY < SEA ? SEA : Integer.MIN_VALUE, a.waterTop, "water" + at);
            for (int tz = -1; tz <= 1; tz++) for (int tx = -1; tx <= 1; tx++) for (SeaCaves.Cave v : caves.near((x >> 4) + tx, (z >> 4) + tz)) assertFalse(v.has(x, z), "a cave" + at);
            if (a.seaCave) {
                assertTrue(a.surfaceY - a.roofLo + 1 >= OldCoast.ROOF, "thin roof" + at);
                assertTrue(a.floorY <= SEA - 3 && a.roofLo > SEA + 2, "no room" + at);
            } else assertEquals(Integer.MIN_VALUE, a.roofLo, "a gap" + at);
            if (a.groundY() < SEA) for (int[] d : NB) for (int y = a.groundY() + 1; y <= SEA; y++) {
                ColumnSampler.Column b = c[i + d[0] + d[1] * n];
                assertTrue(SeaCavesTest.solid(b, y) || SeaCavesTest.water(b, y), "water runs out" + at + " y " + y);
            }
            if (a.surfaceY < SEA) assertFalse(Biomes.isLand(a.biome), "land biome in the sea" + at);
            else assertEquals(r.biome(), a.biome, "not the cliff top's biome" + at);
            assertEquals(a.biome, cs.surfaceBiomeAt(x, z), "biome map" + at);
            assertEquals(a.surfaceY, cs.surfaceYAt(x, z), "ground of the biome map" + at);
            if (a.surfaceY > SEA + r.cliff() / 2 && !a.ledge) turf++;
        }
        // A cone ends in a tip: no level top for turf.
        if (r.pieces().stream().anyMatch(p -> p.cone() < 0.5)) assertTrue(turf >= 12, "only " + turf + " columns of turf on top at " + s[1] + "," + s[2]);
        held(r, c, n);
    }

    /** Every roof column reaches solid ground sideways through roof: nothing floats. */
    private static void held(OldCoast.Rib r, ColumnSampler.Column[] c, int n) {
        boolean[] seen = new boolean[n * n];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int i = 0; i < n * n; i++) if (!c[i].seaCave && c[i].surfaceY >= SEA) { seen[i] = true; q.add(i); }
        while (!q.isEmpty()) {
            int i = q.poll();
            for (int[] d : NB) {
                int x = i % n + d[0], z = i / n + d[1], b = z * n + x;
                if (x < 0 || z < 0 || x >= n || z >= n || seen[b] || !c[b].seaCave) continue;
                if (Math.max(c[i].seaCave ? c[i].roofLo : -64, c[b].roofLo) > Math.min(c[i].surfaceY, c[b].surfaceY)) continue;
                seen[b] = true;
                q.add(b);
            }
        }
        for (int i = 0; i < n * n; i++) assertTrue(seen[i] || !c[i].stack || !c[i].seaCave, "roof hangs in the air at " + (r.x0() - 2 + i % n) + "," + (r.z0() - 2 + i / n));
    }

    @Test
    void sameInAnyOrder() {
        sameEverywhere(src(STACKS[0]), STACKS[0]);
        sameEverywhere(src(ARCHES[0]), ARCHES[0]);
    }

    @Test
    void wholeOnARegionBorder() {
        assertTrue(WaveWearScan.border(new ColumnSampler(src(BORDER)), BORDER[1], BORDER[2], 60), "not on a region border any more");
        whole(src(BORDER), BORDER);
        sameEverywhere(src(BORDER), BORDER);
    }

    /** Chunk by chunk from the far corner, a new sampler for each as the chunk fill does, in a world where nothing was found yet. */
    static void sameEverywhere(RegionSource src, int[] s) {
        OldCoast.Rib r = rib(src, s);
        ColumnSampler.Column[] c = square(src, r, 0);
        RegionSource again = new SeaCavesTest.Again(src);
        ColumnSampler.Column a = new ColumnSampler.Column();
        int x1 = r.x0() + r.n() - 1, z1 = r.z0() + r.n() - 1;
        for (int cz = z1 >> 4; cz >= r.z0() >> 4; cz--) for (int cx = x1 >> 4; cx >= r.x0() >> 4; cx--) {
            ColumnSampler cs = new ColumnSampler(again);
            cs.prepareRivers(cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15);
            for (int i = 255; i >= 0; i--) {
                int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4), k = (z - r.z0()) * r.n() + x - r.x0();
                if (r.at(x, z) < 0) continue;
                cs.sample(x, z, a);
                assertEquals(c[k].surfaceY, a.surfaceY, "top differs at " + x + "," + z);
                assertEquals(c[k].roofLo, a.roofLo, "roof differs at " + x + "," + z);
                assertEquals(c[k].groundY(), a.groundY(), "floor differs at " + x + "," + z);
                assertEquals(c[k].biome, a.biome, "biome differs at " + x + "," + z);
            }
        }
    }

    /** Far terrain has the full height, and one sees through an arch. */
    @Test
    void farTerrainShowsThem() {
        for (int[] s : new int[][] {STACKS[0], ARCHES[0]}) {
            OldCoast.Rib r = rib(src(s), s);
            FarColumn<String> far = new FarColumn<>(new ColumnSampler(src(s)), new SeaCavesTest.Names(), -512, 2032);
            int open = 0, high = 0;
            for (int i = 0; i < r.n() * r.n(); i += 3) {
                int x = r.x0() + i % r.n(), z = r.z0() + i / r.n();
                if (r.at(x, z) < 0) continue;
                for (FarColumn.Run<String> run : far.build(x, z, false)) {
                    if (run.state().equals("air")) open++;
                    if (run.state().equals("rock")) high = Math.max(high, run.top() - SEA);
                }
            }
            assertTrue(high >= 0.7 * r.cliff() && high <= OldCoast.HIGH + 14, "only " + high + " high from afar");
            assertTrue(r.arches() == 0 || open >= SeaArches.ROOFED, "no opening from afar");
        }
    }

    /** Structures and what digs keep off. */
    @Test
    void nothingElseDigsOrStandsThere() {
        for (int[] s : new int[][] {STACKS[0], ARCHES[0]}) {
            OldCoast.Rib r = rib(src(s), s);
            ColumnSampler cs = new ColumnSampler(src(s));
            ColumnSampler.Column c = new ColumnSampler.Column();
            int[] kept = cs.seaCaveBlocks(r.x0(), r.z0(), r.x0() + r.n(), r.z0() + r.n());
            assertTrue(kept.length > 200, "digging is not kept away");
            for (int i = 0; i < r.n() * r.n(); i += 7) {
                int x = r.x0() + i % r.n(), z = r.z0() + i / r.n();
                if (r.at(x, z) < 0) continue;
                assertTrue(StructureWater.onWater(cs, x - 3, SEA - 4, z - 3, x + 3, SEA + 8, z + 3, c), "a structure at " + x + "," + z);
            }
        }
    }
}
