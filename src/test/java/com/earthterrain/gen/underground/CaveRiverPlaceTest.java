package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.structure.StructureRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.6.5.1: rivers put into ground full of other caves, streams that run into a sinkhole, and features that may not cut them open. */
class CaveRiverPlaceTest {
    private static final int GROUND = 90, STREAM = 88;

    /** Rolling ground with caves in it, and a stream 34 blocks from the sinkhole in the direction (ax, az). */
    private static RiverWorld.Ground ground(long seed, int ax, int az) {
        Simplex caves = new Simplex(seed + 2);
        Simplex hills = new Simplex(seed + 1);
        return (x, z, lo, out) -> {
            int far = (x - 500) * ax + (z + 301) * az, top = ax == 0 && az == 0 ? GROUND : top(hills, far, x, z);
            boolean wet = (ax != 0 || az != 0) && Math.abs(far - 34) <= 2;
            for (int k = 0; k < out.length; k++) {
                int y = lo + k;
                if (y > top) out[k] = wet && y <= STREAM ? CaveRiver.WATER : CaveRiver.AIR;
                else out[k] = y < top - 10 && caves.noise(x / 12.0 + y / 7.0, z / 12.0 - y / 9.0) > 0.35 ? CaveRiver.AIR : CaveRiver.SOLID;
            }
            return top;
        };
    }

    private static int top(Simplex hills, int far, int x, int z) {
        return Math.abs(far - 34) <= 2 ? STREAM - 2 : GROUND + (int) Math.round(1.4 * hills.noise(x / 15.0, z / 15.0));
    }

    private static SinkStream stream(long seed, int ax, int az, int aside, int rise) {
        Simplex hills = new Simplex(seed + 1);
        int[] at = new int[2];
        SinkStream.Land land = new SinkStream.Land() {
            @Override
            public boolean look(int x, int z) {
                int far = (x - 500) * ax + (z + 301) * az;
                boolean wet = Math.abs(far - 34) <= 2;
                at[0] = top(hills, far, x, z) + (wet ? 0 : rise);
                at[1] = wet ? STREAM : Integer.MIN_VALUE;
                return true;
            }

            @Override
            public int ground() {
                return at[0];
            }

            @Override
            public int water() {
                return at[1];
            }
        };
        return SinkStream.plan(500, -301, ax, az, 500 + 34 * ax - aside * az, -301 + 34 * az + aside * ax, land, new Simplex(seed));
    }

    @Test
    void cavesDontOpenTheRiver() {
        for (int k = 0; k < 8; k++) {
            CaveRiver r = CaveRiverTest.river(k * 77L + 1, k * Math.PI / 4 + 0.2);
            RiverWorld w = RiverWorld.whole(r, ground(k, 0, 0));
            assertTrue(CaveRiverTest.assertStill(w.b, "river " + k) > 3000);
            assertEquals(-1, CaveRiverTest.walk(r, w.b, true), "river " + k + ": stuck after");
        }
    }

    @Test
    void streamRunsIntoTheSinkhole() {
        streams(0, 8);
    }

    @Test
    @Tag("slow")
    void streamRunsIntoTheSinkholeFromEverySide() {
        streams(8, 24);
    }

    private static void streams(int from, int to) {
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int k = from; k < to; k++) {
            int[] a = ways[k % 4];
            double in = Math.atan2(a[1], a[0]), out = in + (k % 8 < 4 ? 1 : -1) * Math.toRadians(k % 3 == 0 ? 85 : k % 3 == 1 ? 125 : 40);
            SinkStream f = stream(k, a[0], a[1], k % 7 * 5 - 15, 0);
            String name = "river " + k;
            assertNotNull(f, name);
            assertTrue(f.columns > 60, name + ": " + f.columns + " columns of water");
            CaveRiver r = CaveRiverTest.river(k * 31L, out, f);
            assertTrue(CaveRiver.fits(a[0], a[1], out));
            RiverWorld w = RiverWorld.whole(r, ground(k, a[0], a[1]));
            assertNull(w.armWrong(), name);
            CaveRiverTest.assertStill(w.b, name);
            assertEquals(-1, CaveRiverTest.walk(r, w.b, true), name + ": stuck after");
        }
    }

    @Test
    void noChannelWhereTheLandIsWrong() {
        assertNull(stream(1, 1, 0, 0, SinkStream.DEEPEST + 6), "too deep a cut");
        assertNull(stream(1, 1, 0, 0, -6), "ground under the water");
        assertNull(stream(1, 1, 0, 40, 0), "too far to the side");
    }

    /** Lakes of lava, mines, dungeons and springs, set block by block as features do. */
    @Test
    void featuresLeaveItWhole() {
        SinkStream f = stream(5, 0, 1, 6, 0);
        CaveRiver r = CaveRiverTest.river(9, Math.toRadians(5), f);
        RiverWorld.Ground g = ground(5, 0, 1);
        CaveRiverTest.Blocks b = RiverWorld.whole(r, g).b, bare = RiverWorld.whole(r, g).b;
        Random rnd = new Random(4);
        int set = 0, refused = 0;
        for (int cz = Math.floorDiv(b.z0, 16) + 1; cz < Math.floorDiv(b.z0 + b.d, 16) - 1; cz++) for (int cx = Math.floorDiv(b.x0, 16) + 1; cx < Math.floorDiv(b.x0 + b.w, 16) - 1; cx++) {
            RiverKeep keep = new RiverKeep(r, cx * 16, cz * 16);
            for (int n = 0; n < 12; n++) {
                int x = cx * 16 + rnd.nextInt(16), z = cz * 16 + rnd.nextInt(16), y = b.lo + rnd.nextInt(b.h), what = n % 4;
                int rx = what == 1 ? 14 : 5, rz = what == 1 ? 1 : 5;
                for (int j = -rz; j <= rz; j++) for (int i = -rx; i <= rx; i++) for (int k = -3; k <= 3; k++) {
                    if (what != 1 && i * i + j * j + 3 * k * k > 25) continue;
                    if (what == 3 && (i != 0 || j != 0 || k != 0)) continue;
                    byte put = what == 0 && k < 0 ? RiverWorld.LAVA : what == 3 ? CaveRiver.WATER : CaveRiver.AIR;
                    int kind = put == CaveRiver.AIR ? RiverKeep.OTHER : put == CaveRiver.WATER ? RiverKeep.STILL : RiverKeep.FLUID;
                    if (!keep.allows(x + i, y + k, z + j, kind)) { refused++; continue; }
                    b.set(x + i, y + k, z + j, put);
                    set++;
                }
            }
        }
        assertTrue(set > 10000 && refused > 2000, set + " set, " + refused + " refused");
        CaveRiver.Reader rd = r.reader();
        int[] dx = {1, -1, 0, 0, 0, 0}, dy = {0, 0, 1, -1, 0, 0}, dz = {0, 0, 0, 0, 1, -1};
        for (int z = b.z0 + 1; z < b.z0 + b.d - 1; z++) for (int x = b.x0 + 1; x < b.x0 + b.w - 1; x++) {
            if (!rd.column(x, z)) continue;
            for (int y = r.lo; y <= Math.min(r.hi, GROUND - 3); y++) {
                byte c = rd.out[y - r.lo];
                if (c == CaveRiver.KEEP) continue;
                String at = "code " + c + " at " + x + " " + y + " " + z;
                assertEquals(bare.at(x, y, z), b.at(x, y, z), at);
                if (c >= CaveRiver.AIR) for (int k = 0; k < 6; k++) assertNotEquals(RiverWorld.LAVA, b.at(x + dx[k], y + dy[k], z + dz[k]), at + " has lava beside it");
            }
        }
    }

    @Test
    void whatMayBeSet() {
        assertTrue(RiverKeep.allows(CaveRiver.SOLID, RiverKeep.FULL)); // ore, dripstone, moss
        assertFalse(RiverKeep.allows(CaveRiver.SOLID, RiverKeep.OTHER));
        assertFalse(RiverKeep.allows(CaveRiver.SOLID, RiverKeep.STILL)); // a pool of a lush cave
        assertTrue(RiverKeep.allows(CaveRiver.WATER, RiverKeep.STILL)); // seagrass
        assertTrue(RiverKeep.allows(CaveRiver.WATER, RiverKeep.ICE));
        assertFalse(RiverKeep.allows(CaveRiver.WATER, RiverKeep.OTHER));
        assertFalse(RiverKeep.allows(CaveRiver.FALL, RiverKeep.FULL));
        assertTrue(RiverKeep.allows(CaveRiver.AIR, RiverKeep.OTHER)); // lichen
        assertFalse(RiverKeep.allows(CaveRiver.AIR, RiverKeep.FLUID));
        assertTrue(RiverKeep.allows(CaveRiver.KEEP, RiverKeep.FLUID));
    }

    /** The nearest river, as a search through all cells finds it, and none beyond the limit. */
    @Test
    void nearestRiver() {
        CaveRiver[] some = new CaveRiver[64];
        for (int i = 0; i < 64; i++) some[i] = i % 5 != 0 ? null : CaveRiverTest.at((i % 8 - 4) * 1024 + 60 + i * 13 % 900, (i / 8 - 4) * 1024 + 60 + i * 37 % 900);
        CaveRivers.Cells cells = (cx, cz) -> cx < -4 || cz < -4 || cx > 3 || cz > 3 ? null : some[(cz + 4) * 8 + cx + 4];
        Random rnd = new Random(1);
        for (int k = 0; k < 300; k++) {
            int x = rnd.nextInt(8000) - 4000, z = rnd.nextInt(8000) - 4000;
            CaveRiver best = null;
            for (CaveRiver r : some) if (r != null && (best == null || Math.hypot(r.headX - x, r.headZ - z) < Math.hypot(best.headX - x, best.headZ - z))) best = r;
            assertSame(best, CaveRivers.nearest(x, z, 12, cells), x + " " + z);
        }
        assertNull(CaveRivers.nearest(20 * 1024, 0, 4, cells));
    }

    /** {@link CaveRiver#span} holds every block of the river in a box. */
    @Test
    void spanHoldsTheRiver() {
        CaveRiver r = CaveRiverTest.river(7, 1.1);
        CaveRiverTest.Blocks b = new CaveRiverTest.Blocks(r);
        Random rnd = new Random(2);
        int met = 0;
        for (int k = 0; k < 600; k++) {
            int x = b.x0 + rnd.nextInt(b.w), z = b.z0 + rnd.nextInt(b.d), w = rnd.nextInt(14), d = rnd.nextInt(14);
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            for (int j = z; j <= z + d; j++) for (int i = x; i <= x + w; i++) for (int y = b.lo; y < b.lo + b.h; y++) {
                if (b.at(i, y, j) != CaveRiver.KEEP) { lo = Math.min(lo, y); hi = Math.max(hi, y); }
            }
            // Structures ask with 3 blocks to spare.
            int[] s = r.span(x - 3, z - 3, x + w + 3, z + d + 3);
            if (hi < lo) continue;
            met++;
            assertNotNull(s);
            assertTrue(s[0] - 3 <= lo && s[1] + 3 >= hi, Arrays.toString(s) + " for " + lo + ".." + hi);
        }
        assertTrue(met > 50, met + " boxes met it");
    }

    @Test
    void structuresMoveClear() {
        // Two pieces of a mine, the river at -20..4 over one of them.
        List<int[]> p = new ArrayList<>(List.of(new int[]{-10, -5, -20, 4}));
        assertEquals(-19, StructureRules.clear(p, 3, 0, -100, 40), "down");
        assertEquals(18, StructureRules.clear(p, 3, 0, -10, 40), "up where there is no room below");
        assertEquals(StructureRules.CANNOT, StructureRules.clear(p, 3, 0, -10, 10));
        assertEquals(-40, StructureRules.clear(p, 3, -40, -100, 40), "already clear");
        p.add(new int[]{-10, 5, -60, -34}); // clear of the first river only by moving into the second
        int dy = StructureRules.clear(p, 3, 0, -200, 40);
        for (int[] q : p) assertTrue(q[0] + dy - 3 > q[3] || q[1] + dy + 3 < q[2], "moved " + dy);
    }
}
