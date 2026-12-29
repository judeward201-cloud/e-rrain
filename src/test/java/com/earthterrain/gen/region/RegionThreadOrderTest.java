package com.earthterrain.gen.region;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** A region is the same whatever thread builds it and in whatever order regions are built (G5.2.3). */
@Tag("slow")
class RegionThreadOrderTest {
    @Test
    void sameOnAnyThreadAndOrder() throws Exception {
        GenSettings s = GenSettings.DEFAULT;
        RegionMaps a0 = RegionPipeline.generate(new WorldNoise(7, s), s, 0, 0);
        RegionMaps a1 = RegionPipeline.generate(new WorldNoise(7, s), s, 1, 0);
        WorldNoise shared = new WorldNoise(7, s);
        var pool = RegionJobs.pool(2, "test-order");
        Future<RegionMaps> b1 = pool.submit(() -> RegionPipeline.generate(shared, s, 1, 0));
        Future<RegionMaps> b0 = pool.submit(() -> RegionPipeline.generate(shared, s, 0, 0));
        assertSame(a0, b0.get(), "region (0,0)");
        assertSame(a1, b1.get(), "region (1,0)");
        pool.shutdown();
    }

    private static void assertSame(RegionMaps a, RegionMaps b, String what) {
        assertArrayEquals(a.height, b.height, what + " height");
        assertArrayEquals(a.biome, b.biome, what + " biome");
    }
}
