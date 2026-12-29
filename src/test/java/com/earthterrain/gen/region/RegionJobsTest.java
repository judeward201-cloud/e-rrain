package com.earthterrain.gen.region;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class RegionJobsTest {
    @Test
    void nearestRegionRunsFirstThenRequestOrder() throws Exception {
        var pool = RegionJobs.pool(1, "test-region");
        CountDownLatch gate = new CountDownLatch(1);
        pool.execute(() -> { try { gate.await(); } catch (InterruptedException e) { throw new RuntimeException(e); } });
        List<String> ran = java.util.Collections.synchronizedList(new ArrayList<>());
        double[] player = {100, 100};
        String[] names = {"far", "near", "mid", "near2"};
        int[][] at = {{5, 5}, {0, 0}, {1, 0}, {0, 0}};
        for (int i = 0; i < 4; i++) {
            String n = names[i];
            pool.execute(new RegionJobs.Job(RegionJobs.priority(at[i][0], at[i][1], 8192, player), i, () -> ran.add(n)));
        }
        gate.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS)); // its low-priority thread got no turn for 5 s on a full PC
        assertEquals(List.of("near", "near2", "mid", "far"), ran);
    }

    @Test
    void noPlayersMeansRequestOrder() {
        assertEquals(0, RegionJobs.priority(3, -7, 8192, new double[0]));
    }

    @Test
    void regionsForCoversBordersAndNegatives() {
        assertArrayEquals(new int[]{0, 0}, RegionJobs.regionsFor(100, 100, 115, 115, 64, 8192));
        assertArrayEquals(new int[]{-1, -1, 0, -1, -1, 0, 0, 0}, RegionJobs.regionsFor(0, 0, 15, 15, 64, 8192));
        assertArrayEquals(new int[]{0, 0, 1, 0}, RegionJobs.regionsFor(8176, 100, 8191, 115, 64, 8192));
    }
}
