package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.*;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

/** Where a region with snow meets one without, there is one snow line, not patches of both (G1.4.8.6). */
class SnowBorderTest {
    /** Regions west of x = 0 lie in snow, the others in tundra. */
    private static ColumnSampler world() {
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(5L, s);
        var done = new ConcurrentHashMap<Long, RegionMaps>();
        return new ColumnSampler(new RegionSource() {
            @Override public long seed() { return 5L; }
            @Override public GenSettings settings() { return s; }
            @Override public WorldNoise noise() { return wn; }
            @Override public RegionMaps region(int rx, int rz) {
                return done.computeIfAbsent(((long) rx << 32) ^ (rz & 0xFFFFFFFFL), k -> {
                    RegionMaps m = new RegionMaps(rx, rz, s.cellsPerRegion(), s.marginCells(), s.cellSize());
                    Arrays.fill(m.height, 300);
                    Arrays.fill(m.tsl, rx < 0 ? 0.16f : 0.235f);
                    Arrays.fill(m.temp, 0.1f);
                    Arrays.fill(m.rain, 0.3f);
                    Arrays.fill(m.biome, (byte) (rx < 0 ? BiomeId.SNOWY_SLOPES : BiomeId.ALPINE_TUNDRA).ordinal());
                    return m;
                });
            }
        });
    }

    /** Changes between snow and none along rows across the border. */
    private static double changes() {
        ColumnSampler cs = world();
        int n = 0, rows = 0;
        for (int z = 2000; z < 6000; z += 97, rows++) {
            assertEquals(BiomeId.SNOWY_SLOPES, cs.biomeAt(-700, z));
            assertEquals(BiomeId.ALPINE_TUNDRA, cs.biomeAt(700, z));
            for (int x = -700; x < 700; x += 8) if (cs.biomeAt(x, z) != cs.biomeAt(x + 8, z)) n++;
        }
        return n / (double) rows;
    }

    @Test
    void oneSnowLine() {
        double now = changes();
        ColumnSampler.SNOW_BORDER = false;
        try {
            double before = changes();
            System.out.printf("snow changes per row: %.2f, before %.2f%n", now, before);
            assertTrue(before > 2 * now, "patches before");
        } finally {
            ColumnSampler.SNOW_BORDER = true;
        }
        assertTrue(now < 1.3, now + " changes per row");
    }
}
