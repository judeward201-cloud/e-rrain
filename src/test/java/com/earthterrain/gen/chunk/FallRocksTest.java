package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.Falls;
import java.util.ArrayDeque;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The rock round waterfalls (G1.9.15.2.8), on the falls of the mountains of seed 42. */
@Tag("slow")
class FallRocksTest {
    private static final int R = 36, N = 2 * R + 1, NONE = Integer.MIN_VALUE;
    private static final int[][] NB = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static RiverScan.Source src;
    /** The falls looked at, and all of the region: the next step of a staircase may not be among the first ones. */
    private static List<Falls.Fall> falls, all;

    @BeforeAll
    static void build() {
        src = new RiverScan.Source(42, null);
        all = new ColumnSampler(src).network(src.region(0, 0)).falls;
        falls = all.subList(0, Math.min(16, all.size()));
    }

    @AfterEach
    void on() { FallRocks.ENABLED = true; }

    private static ColumnSampler.Column[] square(Falls.Fall f, boolean worn) {
        FallRocks.ENABLED = worn;
        ColumnSampler cs = new ColumnSampler(src);
        int x0 = (int) Math.floor(f.x()) - R, z0 = (int) Math.floor(f.z()) - R;
        cs.prepareRivers(x0, z0, x0 + N - 1, z0 + N - 1);
        ColumnSampler.Column[] c = new ColumnSampler.Column[N * N];
        for (int i = 0; i < c.length; i++) cs.sample(x0 + i % N, z0 + i / N, c[i] = new ColumnSampler.Column());
        return c;
    }

    private static double beyond(Falls.Fall f, int i) {
        return f.beyond((int) Math.floor(f.x()) - R + i % N + 0.5, (int) Math.floor(f.z()) - R + i / N + 0.5);
    }

    /** The falling water is the same block for block, and no water stands beside lower open ground that was closed before. */
    @Test
    void waterStaysWhereItWas() {
        for (Falls.Fall f : falls) {
            ColumnSampler.Column[] a = square(f, false), b = square(f, true);
            for (int i = 0; i < a.length; i++) {
                String at = f + " at " + i % N + "," + i / N;
                assertEquals(a[i].fallTop, b[i].fallTop, at);
                if (b[i].waterTop != NONE) assertEquals(a[i].waterTop, b[i].waterTop, at);
                if (b[i].waterTop == NONE || i % N == 0 || i % N == N - 1 || i / N == 0 || i / N == N - 1) continue;
                for (int[] d : NB) {
                    int j = i + d[1] * N + d[0];
                    assertTrue(open(b, i, j) <= open(a, i, j), "water open to the side: " + at);
                    assertTrue(b[j].roofLo == NONE || b[j].fallCave /* FallCavesTest */ || b[j].floorY >= b[i].waterTop, "water beside a hollow: " + at);
                }
            }
        }
    }

    /** Blocks of the standing water in column i that have air beside them in column j. */
    private static int open(ColumnSampler.Column[] c, int i, int j) {
        return Math.max(0, c[i].waterTop - Math.max(c[j].surfaceY, Math.max(c[j].waterTop, c[j].fallTop)));
    }

    /**
     * The face is no longer one sheer wall: far fewer places drop most of the height in one step. Right beside the water it stays
     * sheer on purpose (its bank must hold), so only the face further out counts.
     */
    @Test
    void faceIsBroken() {
        int before = 0, after = 0;
        for (Falls.Fall f : falls) {
            before += sheer(square(f, false), f);
            after += sheer(square(f, true), f);
        }
        System.out.println("sheer edges: " + before + " -> " + after);
        assertTrue(after < 0.6 * before, before + " -> " + after);
    }

    private static int sheer(ColumnSampler.Column[] c, Falls.Fall f) {
        int n = 0;
        double tall = 0.6 * (f.top() - f.foot());
        for (int z = 1; z < N - 1; z++) for (int x = 1; x < N - 1; x++) for (int[] d : NB) {
            int i = z * N + x, j = i + d[1] * N + d[0];
            double across = Math.abs((x - R) * f.uz() - (z - R) * f.ux());
            if (across < f.halfWidth() + FallRocks.FREE + 2 || Math.abs(beyond(f, i)) > 15) continue;
            if (c[i].waterTop == NONE && c[j].fallTop == NONE && c[i].surfaceY - Math.max(c[j].surfaceY, c[j].waterTop) >= tall) n++;
        }
        return n;
    }

    /** Every ledge hangs on rock that stands on the ground. */
    @Test
    void nothingFloats() {
        int ledges = 0;
        for (Falls.Fall f : falls) {
            ColumnSampler.Column[] c = square(f, true);
            boolean[] held = new boolean[c.length];
            ArrayDeque<Integer> todo = new ArrayDeque<>();
            for (int i = 0; i < c.length; i++) if (c[i].roofLo == NONE) { held[i] = true; todo.add(i); } else ledges++;
            while (!todo.isEmpty()) {
                int i = todo.poll();
                for (int[] d : NB) {
                    int x = i % N + d[0], z = i / N + d[1], j = z * N + x;
                    if (x < 0 || z < 0 || x >= N || z >= N || held[j]) continue;
                    int lo = c[i].roofLo == NONE ? NONE : c[i].roofLo;
                    // Beside a hollow's floor counts too: that is ground.
                    if (Math.max(lo, c[j].roofLo) > Math.min(c[i].surfaceY, c[j].surfaceY)) continue;
                    held[j] = true;
                    todo.add(j);
                }
            }
            for (int i = 0; i < c.length; i++) if (i % N > 0 && i % N < N - 1 && i / N > 0 && i / N < N - 1) assertTrue(held[i], "floating: " + f + " at " + i % N + "," + i / N);
        }
        System.out.println("columns with air under a ledge: " + ledges);
        assertTrue(ledges > 0);
    }

    /** Ground out of a fall's reach is as it was, and a column does not depend on which rectangle was prepared. */
    @Test
    void onlyNearFallsAndTheSameFromAnySide() {
        for (Falls.Fall f : falls.subList(0, 6)) {
            ColumnSampler.Column[] a = square(f, false), b = square(f, true);
            ColumnSampler one = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            int x0 = (int) Math.floor(f.x()) - R, z0 = (int) Math.floor(f.z()) - R;
            for (int i = 0; i < a.length; i++) {
                int at = i;
                // Behind the faces of all falls here: a staircase has several.
                boolean behind = all.stream().allMatch(g -> g.beyond(x0 + at % N + 0.5, z0 + at / N + 0.5) < -FallRocks.BACK - 1
                        || Math.hypot(x0 + at % N + 0.5 - g.x(), z0 + at / N + 0.5 - g.z()) > g.far());
                if (behind && !b[i].thinSoil) assertEquals(a[i].surfaceY, b[i].surfaceY, "behind " + f + " at " + (x0 + i % N) + "," + (z0 + i / N));
                if (!a[i].nearFall) assertEquals(a[i].surfaceY, b[i].surfaceY, "away from " + f);
                if (i % 7 != 0) continue;
                int x = x0 + i % N, z = z0 + i / N;
                one.prepareRivers(x & ~15, z & ~15, x | 15, z | 15);
                one.sample(x, z, c);
                assertEquals(b[i].surfaceY, c.surfaceY, "other rectangle: " + f + " " + x + "," + z);
                assertEquals(b[i].waterTop, c.waterTop);
                assertEquals(b[i].roofLo, c.roofLo);
            }
        }
    }
}
