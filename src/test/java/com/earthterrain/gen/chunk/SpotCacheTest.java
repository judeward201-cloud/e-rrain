package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** G5.4.33 the spot finder's files are named after the code that made them, and those of other code go. */
class SpotCacheTest {
    @Test
    void nameFollowsTheCode() {
        assertTrue(SpotFinder.codeTag().matches("v\\d+-[0-9a-f]{8}"), SpotFinder.codeTag());
        assertEquals(RegionCache.columnCode(SpotFinder.class), RegionCache.columnCode(SpotFinder.class));
        assertNotEquals(RegionCache.columnCode(SpotFinder.class), RegionCache.columnCode(RiverScan.Source.class));
    }

    @Test
    void removesOnlyFilesOfOtherCode(@TempDir Path dir) throws IOException {
        Set<String> keep = new TreeSet<>(Set.of("v52-0a1b2c3d-11111111_42_0_0_lake.txt", "v52-0a1b2c3d-22222222_42_0_0_lake.txt",
                "v52-0a1b2c3d-11111111_42_0_0_lake.tmp12_3", "notes.txt"));
        for (String n : keep) Files.createFile(dir.resolve(n));
        for (String n : new String[] {"42_v52_0_0_lake.txt", "-3294494826543464997_v51_0_0_lake.txt", "v52-ffffffff-11111111_42_0_0_lake.txt",
                "v51-0a1b2c3d-11111111_42_0_0_lake.txt", "v52-ffffffff-11111111_42_0_0_lake.tmp12_3"}) Files.createFile(dir.resolve(n));
        SpotFinder.prune(dir, "v52-0a1b2c3d");
        Set<String> left = new TreeSet<>();
        try (var all = Files.list(dir)) { all.forEach(f -> left.add(f.getFileName().toString())); }
        assertEquals(keep, left);
        SpotFinder.prune(dir.resolve("missing"), "v52-0a1b2c3d");
    }
}
