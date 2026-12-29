package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.7.2.1.6: coves are open to the sea, steep-sided, only lower ground, and are the same whoever asks first. */
class CovesTest {
    /** The same world to a sampler, but with none of the coves found so far. */
    private record Again(RiverScan.Source src) implements RegionSource {
        @Override public long seed() { return src.seed(); }
        @Override public GenSettings settings() { return src.settings(); }
        @Override public WorldNoise noise() { return src.noise(); }
        @Override public RegionMaps region(int rx, int rz) { return src.region(rx, rz); }
        @Override public boolean equals(Object o) { return this == o; }
        @Override public int hashCode() { return System.identityHashCode(this); }
    }

    private static Coves.Cove straight(double length, double half, double wear) {
        double[] px = new double[7], pz = new double[7];
        for (int k = 0; k < 7; k++) pz[k] = -10 + (length + 10) * k / 6;
        return new Coves.Cove(0, 0, wear, half, 2.5, px, pz);
    }

    @Test
    void openAtTheMouthSteepAtTheSidesAndDryAtTheHead() {
        Simplex noise = new WorldNoise(42, GenSettings.DEFAULT).rock;
        Coves.Cove c = straight(36, 13, 5);
        for (int z = -8; z < 10; z++) assertTrue(Coves.height(c, 0, z, noise) < -3, "no sea in the mouth at " + z);
        assertTrue(Coves.height(c, 0, 35, noise) >= 0, "no beach at the head");
        assertTrue(Coves.height(straight(36, 13, 14), 0, 35, noise) < 0, "strong waves leave a beach");
        // The floor never falls going in: no pool behind a sill.
        double last = -99;
        for (int z = -8; z <= 36; z++) { double h = Coves.height(c, 0, z, noise); assertTrue(h >= last - 1e-9, "sill at " + z); last = h; }
        assertTrue(Coves.height(c, 26, 10, noise) > 20, "side not steep");
        assertEquals(Double.MAX_VALUE, Coves.height(c, 80, 10, noise));
    }

    /** Little wear gives short coves, but not all the same (G1.7.2.1.8). */
    @Test
    void moreWearLongerCove() {
        assertEquals(Coves.SHORTEST, Coves.length(Coves.LEAST), 1e-9);
        assertEquals(Coves.LONGEST, Coves.length(Coves.MOST), 1e-9);
        assertEquals(Coves.LONGEST, Coves.length(30), 1e-9);
        for (double w = Coves.LEAST; w < Coves.MOST - 0.5; w += 0.5) assertTrue(Coves.length(w + 0.5) > Coves.length(w) + 0.9, "same length at wear " + w);
    }

    /** Real coast: some coves, each with sea in it, ground only lowered, no step or change where tiles, cells or orders differ. */
    @Test
    @Tag("slow")
    void realCovesOnlyLowerGroundTheSameInAnyOrder() {
        RiverScan.Source src = new RiverScan.Source(42, null);
        Coves cv = new Coves(src);
        List<Coves.Cove> found = new ArrayList<>();
        for (int j = 90; j < 112; j++) for (int i = 185; i < 228; i++) { Coves.Cove c = cv.cove(i, j); if (c != null) found.add(c); }
        assertTrue(found.size() >= 4, "only " + found.size() + " coves");
        ColumnSampler on = new ColumnSampler(src), off = new ColumnSampler(src);
        off.coves = false;
        ColumnSampler.Column a = new ColumnSampler.Column(), b = new ColumnSampler.Column();
        for (int n = 0; n < 4; n++) {
            Coves.Cove c = found.get(n * found.size() / 4);
            ColumnSampler alone = new ColumnSampler(new Again(src)); // finds its coves itself
            int wet = 0;
            for (int z = c.z() + 60; z >= c.z() - 60; z -= 3) for (int x = c.x() - 60; x <= c.x() + 60; x += 3) {
                on.sampleCore(x, z, a);
                off.sampleCore(x, z, b);
                assertTrue(a.surfaceY <= b.surfaceY, "raised at " + x + "," + z);
                if (a.waterTop != Integer.MIN_VALUE && b.waterTop == Integer.MIN_VALUE) { wet++; assertEquals(ColumnSampler.SEA_TOP, a.waterTop, "water at " + x + "," + z); }
                int y = a.surfaceY;
                alone.sampleCore(x, z, a);
                assertEquals(y, a.surfaceY, "order changes " + x + "," + z);
            }
            assertTrue(wet > 5, "no sea came into the cove at " + c.x() + "," + c.z());
        }
    }
}
