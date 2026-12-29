package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.Simplex;
import java.util.ArrayDeque;
import org.junit.jupiter.api.Test;

/** G1.6.5: an underground river's water stays where it is, whatever caves cross it, and a player can walk along all of it. */
class CaveRiverTest {
    /** A river with bends both ways, falls of two and three blocks, heading {@code turn}. */
    static CaveRiver river(long seed, double turn) {
        return river(seed, turn, null);
    }

    static CaveRiver river(long seed, double turn, SinkStream feed) {
        int n = 50;
        double[] px = new double[n], pz = new double[n];
        double h = turn;
        px[0] = 500.5; pz[0] = -300.5;
        for (int i = 1; i < n; i++) {
            px[i] = px[i - 1] + 8 * Math.cos(h);
            pz[i] = pz[i - 1] + 8 * Math.sin(h);
            h += (i / 6 % 2 == 0 ? 1 : -1) * (i < 6 ? 0.1 : 0.3);
        }
        return new CaveRiver(px, pz, new double[]{36, 60, 117, 171, 230, 290}, new int[]{40, 38, 35, 33, 30, 28, 26}, 14, 90, 88, true, feed, new Simplex(seed));
    }

    /** A short straight river with its sinkhole at (x, z). */
    static CaveRiver at(int x, int z) {
        return new CaveRiver(new double[]{x + 0.5, x + 300.5}, new double[]{z + 0.5, z + 0.5}, new double[0], new int[]{40}, 14, 90, 88, false, null, new Simplex(1));
    }

    /** G5.2.8: looking only at the pieces of the line near a chunk changes nothing, near the river and far from it. */
    @Test
    void nearPiecesTellTheSame() {
        int fewer = 0;
        for (int turn = 0; turn < 6; turn++) {
            CaveRiver r = river(turn, turn);
            CaveRiver.Profile p = new CaveRiver.Profile(), q = new CaveRiver.Profile();
            for (int z0 = -800; z0 < 200; z0 += 16) for (int x0 = 0; x0 < 1000; x0 += 16) {
                int[] pieces = r.piecesNear(x0, z0);
                if (pieces.length < r.px.length / 3) fewer++;
                for (int k = 0; k < 256; k += 5) {
                    int x = x0 + (k & 15), z = z0 + (k >> 4);
                    String at = "river " + turn + " at " + x + " " + z;
                    assertEquals(r.profile(x, z, p), r.profile(x, z, q, pieces), at);
                    assertEquals(p.s, q.s, at);
                    assertEquals(p.d, q.d, at);
                    assertEquals(p.level, q.level, at);
                    assertEquals(p.open, q.open, at);
                    if (p.open) assertEquals(p.roof, q.roof, at);
                }
            }
        }
        assertTrue(fewer > 1000, "only " + fewer + " chunks had fewer pieces to look at");
    }

    static boolean solid(byte c) {
        return c >= CaveRiver.SOLID && c < CaveRiver.AIR;
    }

    /** All blocks round a river. */
    static final class Blocks {
        final int x0, z0, w, d, h, lo;
        final byte[] at;

        Blocks(CaveRiver r) {
            double ax = 1e9, az = 1e9, bx = -1e9, bz = -1e9;
            for (int i = 0; i < r.px.length; i++) {
                ax = Math.min(ax, r.px[i]); bx = Math.max(bx, r.px[i]);
                az = Math.min(az, r.pz[i]); bz = Math.max(bz, r.pz[i]);
            }
            if (r.feed != null) {
                ax = Math.min(ax, r.feed.x0); bx = Math.max(bx, r.feed.x0 + r.feed.w);
                az = Math.min(az, r.feed.z0); bz = Math.max(bz, r.feed.z0 + r.feed.d);
            }
            x0 = (int) ax - 32; z0 = (int) az - 32; w = (int) bx + 32 - x0; d = (int) bz + 32 - z0;
            lo = r.lo; h = r.hi - r.lo + 1;
            at = new byte[w * d * h];
            CaveRiver.Reader rd = r.reader();
            for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) if (rd.column(x0 + x, z0 + z)) for (int y = 0; y < h; y++) at[(y * d + z) * w + x] = rd.out[y];
        }

        /** An empty box. */
        Blocks(int x0, int z0, int w, int d, int lo, int h) {
            this.x0 = x0; this.z0 = z0; this.w = w; this.d = d; this.lo = lo; this.h = h;
            at = new byte[w * d * h];
        }

        /** By place in the world. */
        byte at(int x, int y, int z) {
            return get(x - x0, y - lo, z - z0);
        }

        void set(int x, int y, int z, byte what) {
            x -= x0; y -= lo; z -= z0;
            if (x >= 0 && y >= 0 && z >= 0 && x < w && y < h && z < d) at[(y * d + z) * w + x] = what;
        }

        byte get(int x, int y, int z) {
            return y < 0 || y >= h || x < 0 || z < 0 || x >= w || z >= d ? CaveRiver.KEEP : at[(y * d + z) * w + x];
        }
    }

    private static final int[] SX = {1, -1, 0, 0}, SZ = {0, 0, 1, -1};

    /** Vanilla's rules for water, with every block the river leaves alone taken as open air (another cave). Returns blocks of still water. */
    static int assertStill(Blocks b, String name) {
        int still = 0;
        for (int y = 0; y < b.h; y++) for (int z = 0; z < b.d; z++) for (int x = 0; x < b.w; x++) {
            byte c = b.get(x, y, z);
            if (c < CaveRiver.WATER || c == RiverWorld.LAVA) continue;
            String at = name + ": block " + c + " at " + (b.x0 + x) + " " + (b.lo + y) + " " + (b.z0 + z);
            byte under = b.get(x, y - 1, z);
            int sources = 0;
            for (int k = 0; k < 4; k++) {
                byte s = b.get(x + SX[k], y, z + SZ[k]);
                if (s == CaveRiver.WATER) sources++;
                // Streams run out of the box.
                if (s == CaveRiver.KEEP && (x + SX[k] < 0 || x + SX[k] >= b.w || z + SZ[k] < 0 || z + SZ[k] >= b.d)) continue;
                if (c == CaveRiver.WATER) assertTrue(s != CaveRiver.AIR && s != CaveRiver.KEEP, at + " would run out sideways");
            }
            if (c == CaveRiver.WATER) {
                still++;
                assertTrue(under == CaveRiver.WATER || solid(under), at + " would run out below");
            } else {
                assertTrue(under == CaveRiver.FALL || under == CaveRiver.WATER, at + " falls on " + under);
                if (c == CaveRiver.FLOW) assertTrue(sources > 0, at + " has no water behind it");
                else assertTrue(b.get(x, y + 1, z) >= CaveRiver.FLOW, at + " has no water above it");
                // Two still neighbours over still water or rock make a new still block, and the lower stretch would fill up.
                assertTrue(sources < 2 || under == CaveRiver.FALL, at + " would turn still");
            }
        }
        return still;
    }

    /** How far a player can walk from the ground at the sinkhole towards the shore of the lake, and back: steps of one block, three blocks of air. -1: all the way. */
    static double walk(CaveRiver r, Blocks b) {
        return walk(r, b, false);
    }

    /** @param outside start on the open ground 12 to 16 blocks from the sinkhole's middle, not on the top of its path */
    static double walk(CaveRiver r, Blocks b, boolean outside) {
        boolean[] seen = new boolean[b.at.length];
        ArrayDeque<int[]> todo = new ArrayDeque<>();
        int top = r.groundY - b.lo;
        // The ground round the hole: from any path block at its top.
        for (int z = 0; z < b.d; z++) for (int x = 0; x < b.w; x++) for (int y = top - 4; y < top + (outside ? 5 : 0); y++) {
            double from = Math.hypot(b.x0 + x - r.headX, b.z0 + z - r.headZ);
            if (!outside || from >= 12 && from <= 16) add(b, seen, todo, x, y, z);
        }
        CaveRiver.Profile q = new CaveRiver.Profile();
        double far = 0;
        int low = Integer.MAX_VALUE;
        while (!todo.isEmpty()) {
            int[] p = todo.poll();
            low = Math.min(low, p[1]);
            if (r.profile(b.x0 + p[0], b.z0 + p[2], q)) far = Math.max(far, q.s);
            if (Math.hypot(b.x0 + p[0] - r.endX, b.z0 + p[2] - r.endZ) < r.lakeRadius + CaveRiver.SHORE - 1) return -1;
            for (int k = 0; k < 4; k++) for (int dy = -1; dy <= 1; dy++) add(b, seen, todo, p[0] + SX[k], p[1] + dy, p[2] + SZ[k]);
        }
        return far + low / 1000.0;
    }

    private static void add(Blocks b, boolean[] seen, ArrayDeque<int[]> todo, int x, int y, int z) {
        if (b.get(x, y, z) != CaveRiver.AIR || !solid(b.get(x, y - 1, z))) return;
        for (int k = 1; k < 3; k++) if (b.get(x, y + k, z) != CaveRiver.AIR) return;
        int i = (y * b.d + z) * b.w + x;
        if (seen[i]) return;
        seen[i] = true;
        todo.add(new int[]{x, y, z});
    }

    @Test
    void waterStaysAndPlayersCanWalk() {
        StringBuilder stuck = new StringBuilder();
        for (int k = 0; k < 16; k++) {
            CaveRiver r = river(k * 991L + 5, k * Math.PI / 8 + 0.1);
            Blocks b = new Blocks(r);
            assertTrue(assertStill(b, "river " + k) > 3000);
            stuck.append(walk(r, b) < 0 ? "" : " river " + k + " after " + walk(r, b) + " of " + r.length);
        }
        assertEquals("", stuck.toString());
    }

    /** Each stretch is wide and deep enough for a boat, with room over it. */
    @Test
    void middleIsOpenWater() {
        CaveRiver r = river(3, 0.4);
        CaveRiver.Reader rd = r.reader();
        for (int i = 0; i < r.px.length; i++) {
            assertTrue(rd.column((int) Math.floor(r.px[i]), (int) Math.floor(r.pz[i])));
            int k = 0;
            while (k < r.stepAt.length && r.ps[i] >= r.stepAt[k]) k++;
            int y = r.level[k] - r.lo;
            assertEquals(CaveRiver.WATER, rd.out[y], "point " + i);
            for (int a = 4; a <= 5; a++) assertEquals(CaveRiver.AIR, rd.out[y + a], "point " + i);
        }
    }
}
