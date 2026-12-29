package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.underground.CaveEntrances;
import com.earthterrain.gen.underground.CaveField;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.9.8 and G1.6.1: a cave entrance never cuts the root of an overhang, which would leave the rest of it in the air. */
@Tag("slow")
class OverhangCaveTest {
    private static final int R = 44, N = 2 * R, DOWN = 100, UP = 70, H = DOWN + UP;
    /** Middles of steep bare country of seed 42, and cells looked at to each side. */
    private static final int[][] SPOTS = {{-4864, -1488}, {-4752, 4016}, {1600, 3296}};
    private static final int CELLS = 8;
    /** Cells of seed 42 whose entrance would leave a lip hanging without the rule: 9 of 6482 entrances, from {@link OverhangCaveScan}. */
    private static final int[][] STOPPED = {{-45, 3}, {-43, 4}, {4, 26}, {83, 45}, {13, 52}, {56, 55}, {12, 59}, {54, 63}, {49, 84}};

    @Test
    void entrancesLeaveNoLipHanging() {
        RiverScan.Source src = RiverScan.Source.shared(42);
        int[] kept = new int[2], floating = new int[2];
        // The switch only decides which entrances are made: one made both times is looked at once (G5.4.21).
        java.util.Map<CaveEntrances.Entrance, Integer> seen = new java.util.HashMap<>();
        try {
            for (int on = 0; on < 2; on++) {
                CaveEntrances.KEEP_LIPS = on == 1;
                CaveEntrances ce = new CaveEntrances(new CaveField(42), src);
                for (int[] s : SPOTS) {
                    int cx = Math.floorDiv(s[0], 96), cz = Math.floorDiv(s[1], 96);
                    for (int j = -CELLS; j <= CELLS; j++) for (int i = -CELLS; i <= CELLS; i++) {
                        CaveEntrances.Entrance e = ce.at(cx + i, cz + j);
                        if (e.kind() == 0) continue;
                        kept[on]++;
                        floating[on] += seen.computeIfAbsent(e, k -> floating(src, k));
                    }
                }
            }
        } finally {
            CaveEntrances.KEEP_LIPS = true;
        }
        System.err.println("OVERHANG CAVES entrances without, with the check: " + kept[0] + ", " + kept[1] + "; floating lip blocks " + floating[0] + ", " + floating[1]);
        assertEquals(0, floating[1], "lip blocks left hanging by cave entrances");
        assertTrue(kept[1] > 0.97 * kept[0], "too many entrances lost: " + kept[0] + " -> " + kept[1]);
    }

    /** The wide look above meets no entrance the rule stops, so it passes without the rule too; this one doesn't (G5.4.24). */
    @Test
    void entrancesThatWouldLeaveALipHangingAreNotMade() {
        RiverScan.Source src = RiverScan.Source.shared(42);
        int without = 0;
        try {
            for (int[] s : STOPPED) {
                CaveEntrances.KEEP_LIPS = false;
                CaveEntrances.Entrance e = new CaveEntrances(new CaveField(42), src).at(s[0], s[1]);
                if (e.kind() != 0 && floating(src, e) > 0) without++;
                CaveEntrances.KEEP_LIPS = true;
                e = new CaveEntrances(new CaveField(42), src).at(s[0], s[1]);
                if (e.kind() != 0) assertEquals(0, floating(src, e), "lip blocks left hanging by the entrance of cell " + s[0] + "," + s[1]);
            }
        } finally {
            CaveEntrances.KEEP_LIPS = true;
        }
        assertTrue(without > 0, "no cell needs the rule any more, the terrain changed: take new ones from runOverhangCaveScan");
    }

    @Test
    void openCarversKeepTheGroundUnderLips() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(42));
        ColumnSampler.Column c = new ColumnSampler.Column();
        int lips = 0;
        for (int cz = -3; cz < 3; cz++) for (int cx = -3; cx < 3; cx++) {
            int x0 = SPOTS[0][0] + cx * 16, z0 = SPOTS[0][1] + cz * 16;
            cs.prepareRivers(x0, z0, x0 + 15, z0 + 15);
            int[] ground = new int[256], limits = new int[256];
            boolean[] lip = new boolean[256];
            for (int i = 0; i < 256; i++) {
                cs.sample(x0 + (i & 15), z0 + (i >> 4), c);
                ground[i] = c.groundY();
                lip[i] = c.lip != 0;
                limits[i] = 1000;
            }
            com.earthterrain.gen.underground.WaterGuard.keepLips(cs, x0, z0, ground, limits);
            for (int i = 0; i < 256; i++) if (lip[i]) { lips++; assertTrue(limits[i] <= ground[i] - 8, "a carver may cut under a lip"); }
        }
        assertTrue(lips > 50, "too few lips: " + lips);
    }

    /** Blocks of overhangs round an entrance that do not hang together with the deep ground once it is dug. */
    static int floating(RiverScan.Source src, CaveEntrances.Entrance e) {
        ColumnSampler cs = new ColumnSampler(src);
        int x0 = e.x() - R, z0 = e.z() - R, y0 = e.y() - DOWN;
        cs.prepareRivers(x0, z0, x0 + N - 1, z0 + N - 1);
        ColumnSampler.Column c = new ColumnSampler.Column();
        boolean[] solid = new boolean[N * N * H], lip = new boolean[N * N * H];
        boolean any = false;
        for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            cs.sample(x0 + x, z0 + z, c);
            for (int y = 0; y < H; y++) {
                int by = y0 + y;
                if (by > c.surfaceY || c.gap(by) || CaveEntrances.inside(e, x0 + x, by, z0 + z)) continue;
                solid[(y * N + z) * N + x] = true;
                boolean inner = x > 11 && z > 11 && x < N - 12 && z < N - 12;
                if (inner && c.lip != 0 && by > c.surfaceY - 8 && by > c.groundY()) any |= lip[(y * N + z) * N + x] = true;
            }
        }
        if (!any) return 0;
        int[] q = new int[N * N * H];
        int n = 0;
        for (int i = 0; i < N * N; i++) if (solid[i]) { solid[i] = false; q[n++] = i; }
        for (int k = 0; k < n; k++) {
            int at = q[k], x = at % N, z = at / N % N, y = at / (N * N);
            for (int d = 0; d < 6; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0), ny = y + (d == 4 ? 1 : d == 5 ? -1 : 0);
                if (nx < 0 || nz < 0 || ny < 0 || nx >= N || nz >= N || ny >= H) continue;
                int b = (ny * N + nz) * N + nx;
                if (solid[b]) { solid[b] = false; q[n++] = b; }
            }
        }
        int left = 0;
        for (int i = 0; i < solid.length; i++) if (solid[i] && lip[i]) left++;
        return left;
    }
}
