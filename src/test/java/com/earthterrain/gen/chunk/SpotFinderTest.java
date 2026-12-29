package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.9.12.1 the spot finder: finds spots, the same ones every run, and they match their kind. */
@Tag("slow")
class SpotFinderTest {
    private static final long SEED = 8675309L;

    @Test
    void findsRiversDeterministically() {
        List<SpotFinder.Spot> a = SpotFinder.scan(SEED, 3600, 7900, 4111, 8411, 8, 48, 20, SpotFinder.RIVER);
        List<SpotFinder.Spot> b = SpotFinder.scan(new RiverScan.Source(SEED, null) /* regions of its own */, 3600, 7900, 4111, 8411, 8, 48, 20, SpotFinder.RIVER);
        assertFalse(a.isEmpty(), "no river found");
        assertEquals(a, b);
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(SEED));
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (SpotFinder.Spot s : a) {
            for (int i = 0; i < a.size(); i++) for (int j = i + 1; j < a.size(); j++)
                assertTrue(Math.max(Math.abs(a.get(i).x() - a.get(j).x()), Math.abs(a.get(i).z() - a.get(j).z())) >= 48);
            cs.prepareRivers(s.x() - 16, s.z() - 16, s.x() + 16, s.z() + 16);
            cs.sample(s.x(), s.z(), c);
            assertTrue(c.river && c.waterTop > c.surfaceY, "not river water at " + s);
        }
    }

    @Test
    void cacheGivesSameSpots() {
        List<SpotFinder.Spot> scanned = SpotFinder.scan(SEED, 3600, 7900, 4111, 8411, 8, 32, 10, SpotFinder.LAKE_SHORE);
        List<SpotFinder.Spot> found = SpotFinder.find(SEED, 3600, 7900, 4111, 8411, 8, 32, 10, SpotFinder.LAKE_SHORE);
        assertEquals(scanned, found);
        assertFalse(found.isEmpty(), "no lake shore found");
    }
}
