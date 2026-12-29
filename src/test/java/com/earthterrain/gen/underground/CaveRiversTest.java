package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.RiverScan;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.6.5 on real ground: underground rivers are the same from any order, keep to their chunks, and stay under dry ground and water. */
@Tag("slow")
class CaveRiversTest {
    @Test
    void sameFromAnyOrderAndWellBelowGround() {
        RiverScan.Source src = new RiverScan.Source(8675309L, null);
        CaveRivers a = new CaveRivers(src), b = new CaveRivers(src);
        List<int[]> cells = new ArrayList<>();
        for (int cz = 1; cz < 7; cz++) for (int cx = 1; cx < 7; cx++) if (a.at(cx, cz) != null) cells.add(new int[]{cx, cz});
        assertFalse(cells.isEmpty(), "no river in 36 cells");
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int i = Math.min(3, cells.size()) - 1; i >= 0; i--) {
            int x0 = cells.get(i)[0] * CaveRivers.CELL, z0 = cells.get(i)[1] * CaveRivers.CELL;
            CaveRiver r = a.at(cells.get(i)[0], cells.get(i)[1]), q = b.at(cells.get(i)[0], cells.get(i)[1]);
            CaveRiver.Reader ra = r.reader(), rb = q.reader();
            String name = "river at " + r.headX + " " + r.headZ;
            CaveRiverTest.Blocks blocks = new CaveRiverTest.Blocks(r);
            // Beside a stream the channel's water is held by the stream's, which only the real ground knows.
            if (r.feed == null) CaveRiverTest.assertStill(blocks, name);
            else assertNull(RiverWorld.arm(r, new ColumnSampler(src)).armWrong(), name);
            assertEquals(-1, CaveRiverTest.walk(r, blocks), name + ": a player gets stuck after");
            int touched = 0;
            for (int z = z0; z < z0 + CaveRivers.CELL; z += 16) for (int x = x0; x < x0 + CaveRivers.CELL; x += 16) {
                boolean near = a.near(x, z) != null, any = false;
                assertEquals(near, b.near(x, z) != null);
                if (near) cs.prepareRivers(x, z, x + 15, z + 15);
                for (int k = 0; k < 256; k++) {
                    // Chunks that are not asked are checked on every fourth column.
                    if (!near && (k & 0x33) != 0) continue;
                    int bx = x + (k & 15), bz = z + (k >> 4);
                    if (!ra.column(bx, bz)) continue;
                    any = true;
                    assertTrue(near, name + ": chunk " + x + " " + z + " is left out");
                    assertTrue(rb.column(bx, bz));
                    assertArrayEquals(ra.out, rb.out);
                    cs.sample(bx, bz, c);
                    boolean wet = c.waterTop > c.surfaceY;
                    int limit = c.groundY() - (wet ? WaterGuard.BED : WaterGuard.GROUND);
                    if (r.feed != null && r.feed.touches(bx, bz)) continue; // RiverWorld looks at these
                    boolean hole = Math.hypot(bx - r.headX, bz - r.headZ) < 8;
                    if (hole) assertFalse(wet, name + ": water over the sinkhole");
                    else for (int y = Math.max(r.lo, limit + 1); y <= r.hi; y++) assertTrue(ra.out[y - r.lo] < CaveRiver.AIR, name + ": open at " + bx + " " + y + " " + bz + ", ground " + c.groundY());
                    touched++;
                }
                assertTrue(any || !near);
            }
            assertTrue(touched > 3000, name + ": " + touched + " columns");
        }
    }

    /** G1.6.5.1: a stream near (-5044, -1777) on seed 42 runs into a sinkhole, over still water that nothing lets out. */
    @Test
    void streamFeedsARiver() {
        RiverScan.Source src = new RiverScan.Source(42L, null);
        CaveRiver r = new CaveRivers(src).at(-5, -2);
        assertNotNull(r);
        assertTrue(r.fedByStream());
        assertNull(RiverWorld.arm(r, new ColumnSampler(src)).armWrong());
        assertEquals(-1, CaveRiverTest.walk(r, new CaveRiverTest.Blocks(r)));
        CaveRivers again = new CaveRivers(src);
        for (int z = r.feed.z0; z < r.feed.z0 + r.feed.d; z++) for (int x = r.feed.x0; x < r.feed.x0 + r.feed.w; x++) {
            if (r.feed.touches(x, z)) assertNotNull(again.near(x & ~15, z & ~15), "chunk of " + x + " " + z + " is left out");
        }
    }
}
