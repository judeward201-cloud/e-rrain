package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.9.8 (gentle ground and water walls: {@link OverhangsAwayTest}): overhangs stand only on steep ground, hang together with it, and leave the ground and water as they were. */
@Tag("slow")
class OverhangsTest {
    private static final int N = 96;
    /** Middles of squares with lips of seed 42: sandstone, limestone, volcanic, chalk, a sea cliff, two river banks,
     *  forest cliffs, ledges on a sea cliff with a notch (G1.9.34). New ones: {@code OverhangScan 42}. */
    private static final int[][] SPOTS = {{518, 5932}, {5644, 5448}, {-3877, -147}, {3304, 1899}, {-4764, -1380}, {-5444, 3907}, {1915, 3276}, {-5738, 6790}, {588, 1503}};

    private static ColumnSampler.Column[] square(ColumnSampler cs, int x0, int z0) {
        ColumnSampler.Column[] c = new ColumnSampler.Column[N * N];
        for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) cs.sample(x0 + x, z0 + z, c[z * N + x] = new ColumnSampler.Column());
        return c;
    }

    @Test
    void lipsHoldAndLeaveGroundAndWaterAlone() {
        RiverScan.Source src = RiverScan.Source.shared(42);
        int rock = 0, turf = 0, roofed = 0;
        for (int[] s : SPOTS) {
            int x0 = s[0] - N / 2, z0 = s[1] - N / 2, before = rock + turf;
            ColumnSampler.Column[] c = square(new ColumnSampler(src), x0, z0);
            ColumnSampler plain = new ColumnSampler(src);
            ColumnSampler.Column g = new ColumnSampler.Column();
            for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
                ColumnSampler.Column a = c[z * N + x];
                plain.sampleGround(x0 + x, z0 + z, g);
                String at = (x0 + x) + "," + (z0 + z);
                assertEquals(g.waterTop, a.waterTop, "water changed at " + at);
                assertEquals(g.biome, a.biome, "biome changed at " + at);
                if (a.lip == 0) { assertEquals(g.surfaceY, a.surfaceY, "ground changed at " + at); continue; }
                assertEquals(Integer.MIN_VALUE, a.waterTop, "lip over water at " + at);
                assertTrue(a.surfaceY > g.surfaceY, "lip does not stand out at " + at);
                if (a.lip == 1) { rock++; assertTrue(a.slope >= 0.35, "rock lip on gentle ground at " + at); } else turf++;
                if (a.roofLo == Integer.MIN_VALUE) continue;
                roofed++;
                assertEquals(g.surfaceY, a.floorY, "ground under a lip changed at " + at);
                assertTrue(a.roofLo > a.floorY + 2 && a.roofLo <= a.surfaceY, "no room under the lip at " + at);
            }
            supported(c, x0, z0);
            assertTrue(rock + turf - before > 40, "no overhangs left at " + s[0] + "," + s[1] + ": pick another spot (OverhangScan)");
        }
        assertTrue(rock > 1500 && turf > 150 && roofed > 600, "too few lips to test: " + rock + " rock, " + turf + " turf, " + roofed + " roofed");
    }

    /** Every block over a gap reaches, through blocks of overhangs side by side or on one another, a column standing on the ground. */
    private static void supported(ColumnSampler.Column[] c, int x0, int z0) {
        java.util.Set<Long> held = new java.util.HashSet<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        int m = Overhangs.REACH + 1;
        for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            ColumnSampler.Column a = c[z * N + x];
            if (a.roofLo == Integer.MIN_VALUE) continue;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx >= N || nz >= N) continue;
                ColumnSampler.Column b = c[nz * N + nx];
                for (int y = a.roofLo; y <= a.surfaceY; y++)
                    if (y <= b.groundY() && held.add(key(x, y, z))) q.add(new int[] {x, y, z});
            }
        }
        while (!q.isEmpty()) {
            int[] p = q.poll();
            for (int k = 0; k < 6; k++) {
                int x = p[0] + (k == 0 ? 1 : k == 1 ? -1 : 0), z = p[2] + (k == 2 ? 1 : k == 3 ? -1 : 0), y = p[1] + (k == 4 ? 1 : k == 5 ? -1 : 0);
                if (x < 0 || z < 0 || x >= N || z >= N) continue;
                ColumnSampler.Column a = c[z * N + x];
                if (a.roofLo != Integer.MIN_VALUE && y >= a.roofLo && y <= a.surfaceY && held.add(key(x, y, z))) q.add(new int[] {x, y, z});
            }
        }
        for (int z = m; z < N - m; z++) for (int x = m; x < N - m; x++) {
            ColumnSampler.Column a = c[z * N + x];
            if (a.roofLo == Integer.MIN_VALUE) continue;
            for (int y = a.roofLo; y <= a.surfaceY; y++) assertTrue(held.contains(key(x, y, z)), "floating block at " + (x0 + x) + "," + y + "," + (z0 + z));
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) (y + 600) << 32) | (long) x << 16 | z;
    }

    @Test
    void chunksAgreeInAnyOrder() {
        RiverScan.Source src = RiverScan.Source.shared(42);
        int lips = 0;
        for (int[] s : SPOTS) {
            int x0 = s[0] - N / 2, z0 = s[1] - N / 2;
            ColumnSampler.Column[] c = square(new ColumnSampler(src), x0, z0);
            // Chunk by chunk from the far corner, a new sampler for each as the chunk fill does.
            for (int bz = N - 16; bz >= 0; bz -= 16) for (int bx = N - 16; bx >= 0; bx -= 16) {
                ColumnSampler cs = new ColumnSampler(src);
                cs.prepareRivers(x0 + bx, z0 + bz, x0 + bx + 15, z0 + bz + 15);
                for (int i = 255; i >= 0; i--) {
                    ColumnSampler.Column a = new ColumnSampler.Column(), b = c[(bz + (i >> 4)) * N + bx + (i & 15)];
                    cs.sample(x0 + bx + (i & 15), z0 + bz + (i >> 4), a);
                    String at = (x0 + bx + (i & 15)) + "," + (z0 + bz + (i >> 4));
                    assertEquals(b.surfaceY, a.surfaceY, "top differs at " + at);
                    assertEquals(b.roofLo, a.roofLo, "underside differs at " + at);
                    assertEquals(b.groundY(), a.groundY(), "ground differs at " + at);
                    if (a.lip != 0) lips++;
                }
            }
        }
        assertTrue(lips > 200, "too few lips: " + lips);
    }

    /**
     * Turf hangs only over the outer bank of a sharp bend of the river itself (terrain batch 40): streams joining a nearly
     * straight river, another river beside it or a waterfall's pool counted as its bend, and 1 lip in 7 stood on such a bank.
     */
    @Test
    void turfOnlyWhereTheRiverItselfBends() {
        RiverScan.Source src = RiverScan.Source.shared(42);
        int[][] straight = {{100, 5955}, {3231, 6023}, {593, 7275}, {7716, 7700}, {2636, 6340}};
        for (int[] s : straight) assertEquals(0, turf(src, s), "turf over a straight bank near " + s[0] + "," + s[1]);
        assertTrue(turf(src, new int[] {1915, 3276}) > 20, "no turf at a sharp bend");
    }

    /** Bare cliffs in forests have overhangs where their rock would make them, as other cliffs do (G1.9.34; none before). */
    @Test
    void forestCliffsAreNotLeftOut() {
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(42, null));
        int n = 0;
        for (ColumnSampler.Column a : square(cs, -5738 - N / 2, 6790 - N / 2)) if (a.lip == 1 && SlopeCover.forested(a.biome)) n++;
        assertTrue(n > 60, "overhang columns on the forest cliff: " + n);
    }

    private static int turf(RiverScan.Source src, int[] s) {
        int n = 0;
        for (ColumnSampler.Column a : square(new ColumnSampler(src), s[0] - N / 2, s[1] - N / 2)) if (a.lip == 2) n++;
        return n;
    }
}
