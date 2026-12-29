package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GiantFalls;
import java.util.Comparator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Giant falls in blocks (G1.9.15.2.5): one wide drop, water in its banks, and a way up on foot. */
@Tag("slow")
class GiantFallWalkTest {
    private static void fall(long seed, int x, int z) {
        var src = RiverScan.Source.shared(seed);
        int size = com.earthterrain.gen.core.ContinentalPlan.TILE_BLOCKS;
        GiantFalls.Face f = GiantFallCheck.faces(src.noise().plan(Math.floorDiv(x, size), Math.floorDiv(z, size))).stream()
                .min(Comparator.comparingDouble(g -> Math.hypot(g.x() - x, g.z() - z))).orElseThrow();
        GiantFallCheck.Result r = GiantFallCheck.check(src, f, null, 0);
        assertTrue(r.walk() > 0, "no way from the pool to the river above: " + r);
        assertEquals(0, r.spills(), "water above its bank: " + r);
        assertTrue(r.fallColumns() > 30 && r.tallest() >= GiantFalls.LEAST - 6, "no wide drop: " + r);
        assertSameFromAnywhere(src, f);
    }

    /** Which chunk is made first, and by which sampler, doesn't matter. */
    private static void assertSameFromAnywhere(com.earthterrain.gen.core.RegionSource src, GiantFalls.Face f) {
        ColumnSampler one = new ColumnSampler(src), other = new ColumnSampler(src);
        int x0 = (int) f.x() - 40, z0 = (int) f.z() - 40;
        one.prepareRivers(x0, z0, x0 + 80, z0 + 80);
        ColumnSampler.Column a = new ColumnSampler.Column(), b = new ColumnSampler.Column();
        for (int z = 80; z >= 0; z -= 8) for (int x = 80; x >= 0; x -= 8) {
            one.sample(x0 + x, z0 + z, a);
            other.prepareRivers(x0 + x - 3, z0 + z - 7, x0 + x + 12, z0 + z + 8);
            other.sample(x0 + x, z0 + z, b);
            assertEquals(a.surfaceY + " " + a.waterTop + " " + a.fallTop, b.surfaceY + " " + b.waterTop + " " + b.fallTop, "at " + (x0 + x) + "," + (z0 + z));
        }
    }

    @Test
    void seed42() { fall(42, -34062, 50705); }

    @Test
    void seed777() { fall(777, 3868, 50954); }

    @Test
    void seed8675309() { fall(8675309, 33541, 49697); }
}
