package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.Fjords;
import com.earthterrain.gen.core.Rivers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tools never read regions of other flags or other code from their cache (G5.4.6). */
class RegionCacheTest {
    @Test
    void folderFollowsRoutingFlags() {
        String plain = RegionCache.tag();
        double slope = Rivers.MAX_SLOPE;
        try {
            Rivers.MAX_SLOPE = slope + 0.1;
            assertNotEquals(plain, RegionCache.tag());
        } finally {
            Rivers.MAX_SLOPE = slope;
        }
        try {
            Fjords.ENABLED = false;
            assertNotEquals(plain, RegionCache.tag());
        } finally {
            Fjords.ENABLED = true;
        }
        assertEquals(plain, RegionCache.tag());
        assertTrue(RegionCache.settings().containsKey("Trunk.VALLEY_WIDEN"), "settings that are not public count too");
    }

    @Test
    void codeHashFollowsTheClasses(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("A.class"), new byte[] {1, 2});
        Files.write(dir.resolve("B.class"), new byte[] {3});
        String was = RegionCache.codeHash(dir);
        assertEquals(was, RegionCache.codeHash(dir));
        Files.write(dir.resolve("B.class"), new byte[] {4});
        assertNotEquals(was, RegionCache.codeHash(dir));
    }

    @Test
    void oldFoldersAreCleared(@TempDir Path dir) throws Exception {
        long now = System.currentTimeMillis();
        for (int i = 0; i < 6; i++) {
            Path p = Files.createDirectories(dir.resolve("v1-" + i));
            Files.write(p.resolve("r.0.0.bin"), new byte[1]);
            Files.setLastModifiedTime(p, FileTime.fromMillis(now - i * 5L * 3_600_000L));
        }
        Files.createDirectories(dir.resolve("other"));
        RegionCache.prune(dir);
        for (int i = 0; i < 6; i++) assertEquals(i < 4, Files.exists(dir.resolve("v1-" + i)), "folder " + i);
        assertTrue(Files.exists(dir.resolve("other")));
        assertFalse(Files.exists(dir.resolve("v1-5")));
    }
}
