package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.underground.CaveEntrances;
import com.earthterrain.gen.underground.CaveField;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.6.1.2: entrances are the same from any order, dry, and about as common as planned. */
@Tag("slow")
class CaveEntrancesTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    @Test
    void sameFromAnyOrderAndDry() {
        CaveField f = new CaveField(8675309L);
        CaveEntrances a = new CaveEntrances(f, SRC), b = new CaveEntrances(new CaveField(8675309L), SRC);
        int mouths = 0, sinks = 0, cells = 0;
        ColumnSampler cs = new ColumnSampler(SRC);
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int cz = 20; cz >= -21; cz--) {
            for (int cx = 20; cx >= -21; cx--) {
                cells++;
                CaveEntrances.Entrance e = a.at(cx, cz);
                assertEquals(e, b.at(cx, cz));
                if (e.kind() == 0) continue;
                if (e.kind() == 1) mouths++; else sinks++;
                System.out.println("entrance kind " + e.kind() + " at " + e.x() + " " + e.y() + " " + e.z());
                for (int dz = -16; dz <= 16; dz += 4) for (int dx = -16; dx <= 16; dx += 4) {
                    cs.sample(e.x() + dx, e.z() + dz, c);
                    assertFalse(c.waterTop > c.surfaceY || c.river || c.lake, "water near entrance at " + e.x() + "," + e.z());
                }
            }
        }
        double km2 = cells * 96.0 * 96 / 1e6;
        System.out.printf("entrances: %d mouths, %d sinkholes in %.1f km2 = %.2f per km2%n", mouths, sinks, km2, (mouths + sinks) / km2);
        double per = (mouths + sinks) / km2;
        assertTrue(per >= 8 && per <= 60, "per km2 " + per);
        assertTrue(mouths > 0);
        // locate finds the nearest one, the same as a scan over the cells
        CaveEntrances.Entrance n = a.nearest(0, 0, 24);
        assertNotNull(n);
        assertTrue(Math.hypot(n.x(), n.z()) < 600, "nearest entrance " + n);
        // Only one kind: the nearest of each, and the nearer of the two is the nearest of all.
        CaveEntrances.Entrance mouth = a.nearest(0, 0, 24, 1), sink = a.nearest(0, 0, 24, 2);
        assertEquals(1, mouth.kind());
        assertEquals(2, sink.kind());
        assertEquals(n, Math.hypot(mouth.x(), mouth.z()) <= Math.hypot(sink.x(), sink.z()) ? mouth : sink);
        for (int cz = -8; cz <= 8; cz++) for (int cx = -8; cx <= 8; cx++) {
            CaveEntrances.Entrance e = a.at(cx, cz);
            if (e.kind() == 2) assertTrue(Math.hypot(e.x(), e.z()) >= Math.hypot(sink.x(), sink.z()), "nearer sinkhole " + e);
        }
    }

    @Test
    void openPatchesAreWholeChunksAndAboutAThird() {
        int open = 0, n = 0;
        for (int cz = -64; cz < 64; cz++) for (int cx = -64; cx < 64; cx++) {
            boolean o = com.earthterrain.gen.underground.WaterGuard.opens(1L, cx * 16, cz * 16);
            assertEquals(o, com.earthterrain.gen.underground.WaterGuard.opens(1L, (cx & ~3) * 16, (cz & ~3) * 16));
            if (o) open++;
            n++;
        }
        assertTrue(open > n * 0.25 && open < n * 0.45, "open share " + open / (double) n);
    }
}
