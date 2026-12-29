package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.RiverScan;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.6.3 on real ground: the same water from any order, and no open side of it anywhere, even if every block were dug. */
@Tag("slow")
class AquifersTest {
    private static final long SEED = 8675309L;
    private static final RiverScan.Source SRC = new RiverScan.Source(SEED, null);
    private static final byte OPEN = Aquifers.AIR, WATER = Aquifers.WATER, LAVA = Aquifers.LAVA, ROCK = Aquifers.ROCK;

    private static Aquifers fresh() {
        CaveField f = new CaveField(SEED);
        return new Aquifers(SRC, f, new CaveEntrances(f, SRC), new CaveRivers(SRC));
    }

    /** What every block of n x n chunks holds if all of them are dug. */
    private static byte[] dig(Aquifers aq, int x0, int z0, int n, int lo, int hi, boolean backwards, List<Aquifers.DryBox> known) {
        int w = n * 16;
        byte[] out = new byte[w * w * (hi - lo + 1)];
        for (int k = 0; k < n * n; k++) {
            int c = backwards ? n * n - 1 - k : k, cx = x0 + c % n * 16, cz = z0 + c / n * 16;
            List<Aquifers.DryBox> boxes = new ArrayList<>();
            for (Aquifers.DryBox b : known) if (b.whole()[0] <= cx + 15 && b.whole()[3] >= cx && b.whole()[2] <= cz + 15 && b.whole()[5] >= cz) boxes.add(b);
            Aquifers.Chunk q = aq.chunk(cx, cz, boxes);
            for (int y = lo; y <= hi; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                out[((y - lo) * w + cz - z0 + z) * w + cx - x0 + x] = q.at(cx + x, y, cz + z);
            }
        }
        return out;
    }

    /** Every fluid block has rock or its own kind beside and under it. Returns the number of water blocks. */
    private static int assertClosed(byte[] b, int w, int x0, int z0, int lo, String name) {
        int a = w * w, water = 0;
        for (int i = a; i < b.length; i++) {
            if (b[i] != WATER && b[i] != LAVA) continue;
            if (b[i] == WATER) water++;
            int x = i % w, z = i / w % w;
            int[] by = {i - a, x > 0 ? i - 1 : i, x < w - 1 ? i + 1 : i, z > 0 ? i - w : i, z < w - 1 ? i + w : i};
            for (int o : by) if (b[o] != b[i] && b[o] != ROCK) fail(name + ": open side of " + b[i] + " at " + (x0 + x) + " " + (i / a + lo) + " " + (z0 + z) + ", beside it " + b[o]);
            if (i + a < b.length && b[i + a] == WATER + LAVA - b[i]) fail(name + ": water and lava touch at " + (x0 + x) + " " + (i / a + lo) + " " + (z0 + z));
        }
        return water;
    }

    @Test
    void sameFromAnyOrderAndClosedAcrossBorders() {
        int size = SRC.settings().cellsPerRegion() * SRC.settings().cellSize(), water = 0;
        // Round a corner where four regions meet, near spawn, and far off.
        for (int[] at : new int[][]{{-64, -64}, {size - 64, -64}, {5000, 3000}, {-2900, 900}}) {
            int x0 = at[0] & ~15, z0 = at[1] & ~15;
            byte[] a = dig(fresh(), x0, z0, 9, -500, 200, false, List.of()), b = dig(fresh(), x0, z0, 9, -500, 200, true, List.of());
            assertArrayEquals(a, b);
            water += assertClosed(a, 144, x0, z0, -500, "at " + x0 + " " + z0);
        }
        assertTrue(water > 10000, "only " + water + " water blocks");
    }

    @Test
    void caveRiversKeepTheirWaterAndAir() {
        CaveRivers rivers = new CaveRivers(SRC);
        Aquifers aq = fresh();
        int seen = 0;
        for (int cz = -4; cz < 5 && seen < 2; cz++) for (int cx = -4; cx < 5 && seen < 2; cx++) {
            CaveRiver r = rivers.at(cx, cz);
            if (r == null) continue;
            seen++;
            for (int[] at : new int[][]{{r.headX, r.headZ}, {r.endX, r.endZ}}) {
                int x0 = (at[0] & ~15) - 48, z0 = (at[1] & ~15) - 48, lo = r.lo - 40, hi = r.hi, w = 112;
                byte[] b = dig(aq, x0, z0, 7, lo, hi, false, List.of());
                CaveRiver.Reader q = r.reader();
                for (int z = 0; z < w; z++) for (int x = 0; x < w; x++) {
                    if (!q.column(x0 + x, z0 + z)) continue;
                    for (int y = r.lo; y <= r.hi; y++) {
                        int i = ((y - lo) * w + z) * w + x, what = q.out[y - r.lo];
                        if (what == CaveRiver.KEEP) continue;
                        // Falling water stands free on purpose: held to its own test, taken as air here.
                        if (what == CaveRiver.SOLID) { if (b[i] != ROCK) b[i] = ROCK; }
                        else b[i] = what == CaveRiver.WATER ? ROCK : OPEN;
                    }
                }
                assertClosed(b, w, x0, z0, lo, "river at " + r.headX + " " + r.headZ);
            }
        }
        assertEquals(2, seen);
    }

    @Test
    void minesStayDry() {
        Aquifers aq = fresh();
        int hit = 0;
        for (int k = 0; k < 40 && hit < 3; k++) {
            int x0 = -3200 + k * 160, z0 = 1600;
            Aquifers.Pocket p = aq.pocket(aq.cellAt(x0 + 40, z0 + 40));
            Aquifers.Layer l = null;
            for (Aquifers.Layer t : p.layers()) if (t.kind() == WATER) l = t;
            if (l == null) continue;
            hit++;
            // Two corridors of one mine; the second ends on the mine's own edge, right at a chunk border.
            int[] whole = {x0 + 20, l.level() - 12, z0 + 20, x0 + 63, l.level() + 4, z0 + 50};
            List<Aquifers.DryBox> mine = List.of(new Aquifers.DryBox(new int[]{x0 + 20, l.level() - 4, z0 + 30, x0 + 45, l.level(), z0 + 32}, whole),
                    new Aquifers.DryBox(new int[]{x0 + 43, l.level() - 6, z0 + 20, x0 + 63, l.level() - 2, z0 + 50}, whole));
            int lo = l.level() - 60, hi = l.level() + 20;
            byte[] b = dig(aq, x0, z0, 6, lo, hi, false, mine);
            assertClosed(b, 96, x0, z0, lo, "mine at " + x0);
            for (Aquifers.DryBox d : mine) for (int y = d.piece()[1]; y <= d.piece()[4]; y++) for (int z = d.piece()[2]; z <= d.piece()[5]; z++) for (int x = d.piece()[0]; x <= d.piece()[3]; x++) {
                assertNotEquals(WATER, b[((y - lo) * 96 + z - z0) * 96 + x - x0]);
            }
        }
        assertEquals(3, hit);
    }

    /** A city's cavern is cleared up to 8 blocks past its pieces: right through a pool, it leaves the pool closed. */
    @Test
    void cavernsOpenNoPool() {
        Aquifers aq = fresh();
        int reach = com.earthterrain.gen.structure.StructureGround.REACH, hit = 0, unasked = 0;
        for (int k = 0; k < 60 && hit < 4; k++) {
            int x0 = -4800 + k * 160, z0 = -1600, w = 112;
            Aquifers.Layer l = null;
            for (Aquifers.Layer t : aq.pocket(aq.cellAt(x0 + 56, z0 + 56)).layers()) if (t.kind() == WATER) l = t;
            if (l == null) continue;
            hit++;
            int[] piece = {x0 + 40, l.level() - 6, z0 + 40, x0 + 71, l.level() + 6, z0 + 71}, whole = piece.clone();
            for (int i = 0; i < 3; i++) { whole[i] -= 12; whole[i + 3] += 12; } // as vanilla makes it for one that changes the ground
            int lo = l.level() - 60, hi = l.level() + 40;
            CaveField.Mask caves = new CaveField(SEED).fill(x0, z0, w, lo, hi);
            for (int round : new int[]{reach, Aquifers.DryBox.ROUND_IT}) {
                List<Aquifers.DryBox> city = List.of(new Aquifers.DryBox(piece, whole, round));
                byte[] all = dig(aq, x0, z0, 7, lo, hi, false, city), b = new byte[all.length];
                for (int i = 0; i < b.length; i++) b[i] = caves.get(i % w, lo + i / (w * w), i / w % w) ? all[i] : ROCK;
                byte[] wild = b.clone();
                int cleared = 0, room = 0;
                for (int cz = z0; cz < z0 + w; cz += 16) for (int cx = x0; cx < x0 + w; cx += 16) {
                    Aquifers.Chunk q = aq.chunk(cx, cz, whole[0] <= cx + 15 && whole[3] >= cx && whole[2] <= cz + 15 && whole[5] >= cz ? city : List.of());
                    for (int y = piece[1] - reach; y <= piece[4] + reach; y++) for (int z = Math.max(cz, piece[2] - reach); z <= Math.min(cz + 15, piece[5] + reach); z++)
                        for (int x = Math.max(cx, piece[0] - reach); x <= Math.min(cx + 15, piece[3] + reach); x++) {
                            int i = ((y - lo) * w + z - z0) * w + x - x0;
                            room++;
                            if (b[i] != ROCK) continue;
                            wild[i] = OPEN;
                            if (q.mayClear(x, y, z)) { b[i] = OPEN; cleared++; }
                        }
                }
                assertClosed(b, w, x0, z0, lo, "cavern at " + x0 + ", " + round + " dry");
                if (round == reach) assertTrue(cleared > room / 2, "only " + cleared + " of " + room + " cleared at " + x0);
                else unasked += openSides(wild, w);
            }
        }
        assertEquals(4, hit);
        assertTrue(unasked > 0, "no cavern here met a pool: the test shows nothing");
    }

    private static int openSides(byte[] b, int w) {
        int n = 0;
        for (int i = 1; i < b.length; i++) if (b[i] == WATER && i % w > 0 && b[i - 1] == OPEN || b[i] == OPEN && i % w > 0 && b[i - 1] == WATER) n++;
        return n;
    }

    /** A cavern leaves the rock round a cave river's water. */
    @Test
    void cavernsLeaveCaveRivers() {
        CaveRivers rivers = new CaveRivers(SRC);
        Aquifers aq = fresh();
        CaveRiver r = null;
        for (int c = 0; c < 81 && r == null; c++) r = rivers.at(c % 9 - 4, c / 9 - 4);
        assertNotNull(r);
        CaveRiver.Reader q = r.reader();
        int wet = 0;
        for (int cz = (r.headZ >> 4) - 6; cz <= (r.headZ >> 4) + 6; cz++) for (int cx = (r.headX >> 4) - 6; cx <= (r.headX >> 4) + 6; cx++) {
            Aquifers.Chunk a = aq.chunk(cx * 16, cz * 16, List.of());
            for (int i = 0; i < 256; i++) {
                int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4);
                if (!q.column(x, z)) continue;
                for (int y = r.lo; y <= r.hi; y++) {
                    byte what = q.out[y - r.lo];
                    if (what == CaveRiver.WATER) wet++;
                    if (what == CaveRiver.WATER || what == CaveRiver.SOLID) assertFalse(a.mayClear(x, y, z), "cleared at " + x + " " + y + " " + z);
                }
            }
        }
        assertTrue(wet > 100, wet + " water blocks");
    }

    /** Ravines and entrances may open at the surface: no pocket's water stands as high as the ground beside it. */
    @Test
    void waterStaysUnderTheGround() {
        Aquifers aq = fresh();
        ColumnSampler cs = new ColumnSampler(SRC);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int layers = 0;
        for (int gz = -10; gz < 10; gz++) for (int gx = -10; gx < 10; gx++) {
            int x0 = gx * 409, z0 = gz * 409;
            cs.prepareRivers(x0, z0, x0 + 31, z0 + 31);
            for (int i = 0; i < 64; i++) {
                int x = x0 + i % 8 * 4, z = z0 + i / 8 * 4;
                Aquifers.Layer[] l = aq.pocket(aq.cellAt(x, z)).layers();
                if (l.length == 0) continue;
                layers++;
                cs.sample(x, z, c);
                int top = l[l.length - 1].level();
                // Under water WaterGuard lets nothing dig.
                if (c.waterTop <= c.groundY()) assertTrue(top < c.groundY() - 1, "water up to " + top + " at " + x + " " + z + ", ground " + c.groundY());
            }
        }
        assertTrue(layers > 1000, layers + " columns");
    }
}
