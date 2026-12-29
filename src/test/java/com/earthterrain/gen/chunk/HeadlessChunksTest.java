package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.region.RegionManager;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The generator's real blocks before features: the same in any chunk order (G1.6.1.5), with caves open to the sky but closed to water (G1.6.1.7). */
@Tag("slow")
class HeadlessChunksTest {
    @AfterAll
    static void forget() {
        RegionManager.clear();
    }

    @Test
    void sameBlocksInAnyChunkOrder() {
        List<String> d = ChunkOrderScan.differences(8675309L, null, 0, 0, 8);
        assertEquals(0, d.size(), () -> "blocks depend on the order chunks are made in: " + d.stream().limit(5).toList());
    }

    @Test
    void cavesOpenToTheSkyNotToWater() {
        HeadlessChunks hc = new HeadlessChunks(8675309L, null);
        CaveOpenings.Result r = CaveOpenings.look(hc, CaveOpenings.make(hc, 0, 0));
        assertTrue(!r.openings().isEmpty(), "no cave opening in 256 x 256 blocks");
        assertEquals(0, r.leaks(), "something dug touches surface water");
        assertEquals(0, r.close(), "less than 8 blocks between a cave and water at " + r.worst());
    }
}
