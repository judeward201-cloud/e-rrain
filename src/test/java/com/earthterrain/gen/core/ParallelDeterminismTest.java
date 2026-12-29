package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Same seed and region give byte-identical maps on any number of threads, in any order (spec, Testing; C2ME builds chunks in parallel). */
@Tag("slow")
class ParallelDeterminismTest {
    private static final int[][] REGIONS = {{0, 0}, {1, 0}, {0, 1}, {1, 1}};

    @Test
    void regionsBuiltInParallelMatchOnesBuiltAlone() throws Exception {
        GenSettings s = GenSettings.DEFAULT;
        List<RegionMaps> alone = new ArrayList<>();
        // A fresh noise object each time: nothing cached by another region may matter.
        for (int[] r : REGIONS) alone.add(RegionPipeline.generate(new WorldNoise(8675309L, s), s, r[0], r[1]));

        WorldNoise shared = new WorldNoise(8675309L, s);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<RegionMaps>> jobs = new ArrayList<>();
            for (int k = REGIONS.length - 1; k >= 0; k--) {
                int[] r = REGIONS[k];
                jobs.add(pool.submit(() -> RegionPipeline.generate(shared, s, r[0], r[1])));
            }
            for (int k = 0; k < REGIONS.length; k++) same(alone.get(k), jobs.get(REGIONS.length - 1 - k).get());
        } finally {
            pool.shutdownNow();
        }
    }

    private static void same(RegionMaps a, RegionMaps b) {
        String at = " of region " + a.rx + "," + a.rz;
        assertArrayEquals(a.preHeight, b.preHeight, "preHeight" + at);
        assertArrayEquals(a.height, b.height, "height" + at);
        assertArrayEquals(a.temp, b.temp, "temp" + at);
        assertArrayEquals(a.rain, b.rain, "rain" + at);
        assertArrayEquals(a.windU, b.windU, "windU" + at);
        assertArrayEquals(a.windV, b.windV, "windV" + at);
        assertArrayEquals(a.flow, b.flow, "flow" + at);
        assertArrayEquals(a.receiver, b.receiver, "receiver" + at);
        assertArrayEquals(a.lakeSurface, b.lakeSurface, "lakeSurface" + at);
        assertArrayEquals(a.hand, b.hand, "hand" + at);
        assertArrayEquals(a.river, b.river, "river" + at);
        assertArrayEquals(a.biome, b.biome, "biome" + at);
    }
}
