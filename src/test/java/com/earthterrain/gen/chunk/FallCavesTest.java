package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.underground.WaterGuard;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Hollows behind waterfalls, where soft rock lies under a hard lip (G1.9.15.2.9). */
@Tag("slow")
class FallCavesTest {
    private static final int R = 16, N = 2 * R + 1, NONE = Integer.MIN_VALUE;
    private static final int[][] NB = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static RiverScan.Source src;
    private static List<Falls.Fall> falls;
    private static final List<Falls.Fall> caves = new ArrayList<>();

    @BeforeAll
    static void build() {
        load(42, 0, 0);
    }

    static void load(long seed, int rx, int rz) {
        caves.clear();
        src = new RiverScan.Source(seed, null);
        falls = new ColumnSampler(src).network(src.region(rx, rz)).falls;
        RockField rf = new RockField(src.noise());
        for (Falls.Fall f : falls) if (FallCaves.of(f, rf) != null) caves.add(f);
        System.out.println("caves behind falls: " + caves.size() + " of " + falls.size());
    }

    @AfterEach
    void on() { FallCaves.ENABLED = true; }

    private static ColumnSampler.Column[] square(Falls.Fall f, boolean cave) {
        FallCaves.ENABLED = cave;
        ColumnSampler cs = new ColumnSampler(src);
        int x0 = (int) Math.floor(f.x()) - R, z0 = (int) Math.floor(f.z()) - R;
        cs.prepareRivers(x0, z0, x0 + N - 1, z0 + N - 1);
        ColumnSampler.Column[] c = new ColumnSampler.Column[N * N];
        for (int i = 0; i < c.length; i++) cs.sample(x0 + i % N, z0 + i / N, c[i] = new ColumnSampler.Column());
        return c;
    }

    /** Only tall falls whose lip is clearly harder than the rock under it have one; most falls have none. */
    @Test
    void onlySoftRockUnderAHardLip() {
        assertTrue(caves.size() >= 1 && caves.size() < 0.6 * falls.size(), caves.size() + " of " + falls.size());
        RockField rf = new RockField(src.noise());
        for (Falls.Fall f : falls) {
            FallCaves.Cave c = FallCaves.of(f, rf);
            double drop = f.top() - f.foot();
            if (drop < FallCaves.DROP) { assertNull(c); continue; }
            if (c == null) continue;
            double lip = rf.blockHardness(60 + (int) Math.floor(f.top()));
            assertTrue(lip > 1.2 * rf.blockHardness(c.top()), "no soft rock under the lip: " + f);
            assertTrue(c.depth() >= FallCaves.LEAST && c.top() - c.floor() >= FallCaves.LOW);
        }
    }

    /** At least 2 high and 2 deep, dry, with a solid roof, open to the falling water; water and the top of the ground are as without it. */
    @Test
    void aDryHollowBehindTheWater() {
        int good = 0;
        for (Falls.Fall f : caves) {
            ColumnSampler.Column[] a = square(f, false), b = square(f, true);
            boolean[] seen = new boolean[b.length];
            ArrayDeque<Integer> todo = new ArrayDeque<>();
            int cells = 0, reached = 0;
            double deep = 0;
            for (int i = 0; i < b.length; i++) {
                String at = f + " at " + i % N + "," + i / N;
                assertEquals(a[i].surfaceY, b[i].surfaceY, at);
                assertEquals(a[i].waterTop, b[i].waterTop, at);
                assertEquals(a[i].fallTop, b[i].fallTop, at);
                if (!b[i].fallCave) continue;
                cells++;
                assertTrue(b[i].roofLo - b[i].floorY - 1 >= FallCaves.LOW, "low: " + at);
                assertTrue(b[i].surfaceY - b[i].roofLo + 1 >= FallCaves.ROOF, "thin roof: " + at);
                assertTrue(i % N > 0 && i % N < N - 1 && i / N > 0 && i / N < N - 1, "too big: " + at);
                for (int[] d : NB) {
                    int j = i + d[1] * N + d[0];
                    // Standing water beside the air: from its bed up to its top.
                    int lo = Math.max(b[j].surfaceY + 1, b[i].floorY + 1), hi = Math.min(b[j].waterTop, b[i].roofLo - 1);
                    assertTrue(lo > hi, "water flows in: " + at);
                    // The way in: through the falling water, or beside it from the open air over the pool.
                    boolean open = b[j].fallTop != NONE || !b[j].fallCave && Math.max(b[j].surfaceY, b[j].waterTop) <= b[i].roofLo - 1 - FallCaves.LOW;
                    if (open && !seen[i]) { seen[i] = true; todo.add(i); }
                }
            }
            while (!todo.isEmpty()) {
                int i = todo.poll();
                reached++;
                double x = Math.floor(f.x()) - R + i % N + 0.5, z = Math.floor(f.z()) - R + i / N + 0.5;
                deep = Math.max(deep, -f.beyond(x, z));
                for (int[] d : NB) {
                    int j = i + d[1] * N + d[0];
                    if (b[j].fallCave && !seen[j]) { seen[j] = true; todo.add(j); }
                }
            }
            assertEquals(cells, reached, "closed off: " + f);
            if (cells >= 4 && deep >= 2) good++;
            else System.out.printf("not drawn: %d columns, %.1f deep: %s%n", cells, deep, f);
        }
        assertTrue(good >= 0.8 * caves.size(), good + " of " + caves.size());
    }

    /** Carved caves stay well under the floor, and a column is the same whichever rectangle was prepared. */
    @Test
    void carvedCavesKeepAwayAndChunksAgree() {
        for (Falls.Fall f : caves.subList(0, Math.min(4, caves.size()))) {
            ColumnSampler.Column[] b = square(f, true);
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            int bx = (int) Math.floor(f.x()) - R, bz = (int) Math.floor(f.z()) - R;
            for (int z0 = bz & ~15; z0 < bz + N; z0 += 16) for (int x0 = bx & ~15; x0 < bx + N; x0 += 16) {
                cs.prepareRivers(x0, z0, x0 + 15, z0 + 15);
                int[] top = new int[256];
                boolean[] wet = new boolean[256], in = new boolean[256];
                for (int i = 0; i < 256; i++) {
                    cs.sample(x0 + (i & 15), z0 + (i >> 4), c);
                    top[i] = c.groundY();
                    wet[i] = c.waterTop > c.groundY();
                    in[i] = c.fallCave;
                    int x = x0 + (i & 15) - bx, z = z0 + (i >> 4) - bz;
                    if (x < 0 || z < 0 || x >= N || z >= N) continue;
                    assertEquals(b[z * N + x].roofLo, c.roofLo);
                    assertEquals(b[z * N + x].surfaceY, c.surfaceY);
                }
                int[] limit = WaterGuard.ceilings(cs, x0, z0, top, wet, true);
                for (int i = 0; i < 256; i++) if (in[i]) assertTrue(limit[i] <= top[i] - WaterGuard.GROUND, "carved into the hollow behind " + f);
            }
        }
    }
}
