package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.underground.OreVeins.Kind;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/** Big copper and iron veins (G1.6.6). The noises here only resemble the game's. */
class OreVeinsTest {
    /** Smooth value noise with features of {@code size} blocks, -1..1. */
    private static OreVeins.Noise noise(int salt, double size) {
        return (x, y, z) -> {
            double px = x / size, py = y / size, pz = z / size, s = 0;
            int i = (int) Math.floor(px), j = (int) Math.floor(py), k = (int) Math.floor(pz);
            double fx = ease(px - i), fy = ease(py - j), fz = ease(pz - k);
            for (int c = 0; c < 8; c++) {
                double w = ((c & 1) == 0 ? 1 - fx : fx) * ((c & 2) == 0 ? 1 - fy : fy) * ((c & 4) == 0 ? 1 - fz : fz);
                long h = (i + (c & 1)) * 73856093L ^ (j + (c >> 1 & 1)) * 19349663L ^ (k + (c >> 2)) * 83492791L ^ salt * 0x9E3779B97F4A7C15L;
                s += w * (new SplittableRandom(h).nextDouble() * 2 - 1);
            }
            return s;
        };
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    private static OreVeins veins() {
        return new OreVeins(noise(1, 256), noise(2, 128), noise(3, 128), noise(4, 32), 42, new OreHeights(-512, 2032));
    }

    @Test
    void copperAndIronAtTheirHeights() {
        OreVeins v = veins();
        Map<Kind, int[]> seen = new EnumMap<>(Kind.class); // count, lowest, highest
        for (int cz = -16; cz < 16; cz++) for (int cx = -16; cx < 16; cx++) {
            int x0 = cx * 16, z0 = cz * 16;
            v.chunk(x0, z0, (x, y, z, kind) -> {
                assertTrue(x >= x0 && x < x0 + 16 && z >= z0 && z < z0 + 16);
                int[] s = seen.computeIfAbsent(kind, b -> new int[] {0, 9999, -9999});
                s[0]++; s[1] = Math.min(s[1], y); s[2] = Math.max(s[2], y);
            });
        }
        StringBuilder log = new StringBuilder();
        seen.forEach((b, s) -> log.append(String.format("%s: %d blocks, Y %d to %d%n", b, s[0], s[1], s[2])));
        System.out.println(log);
        assertEquals(Kind.values().length, seen.size(), log.toString());
        int[] copper = seen.get(Kind.COPPER_ORE), iron = seen.get(Kind.IRON_ORE);
        assertTrue(copper[1] >= 0 && copper[2] <= 50, log.toString());
        assertTrue(iron[1] >= -480 && iron[2] <= -64 && iron[2] - iron[1] > 250, log.toString());
        for (Kind[] b : new Kind[][] {{Kind.COPPER_ORE, Kind.GRANITE, Kind.RAW_COPPER}, {Kind.IRON_ORE, Kind.TUFF, Kind.RAW_IRON}}) {
            double ore = seen.get(b[0])[0], share = ore / (ore + seen.get(b[1])[0]), raw = seen.get(b[2])[0] / ore;
            assertTrue(share > 0.08 && share < 0.35, b[0] + " share " + share);
            assertTrue(raw > 0.002 && raw < 0.06, b[0] + " raw " + raw);
        }
    }

    @Test
    void orderOfChunksDoesNotMatter() {
        Map<Long, Kind> one = new HashMap<>(), two = new HashMap<>();
        OreVeins v = veins();
        for (int c = 0; c < 40; c++) v.chunk(c * 16, 0, (x, y, z, kind) -> one.put((x * 4096L + y + 2048) * 4096 + z, kind));
        OreVeins w = veins();
        for (int c = 39; c >= 0; c--) w.chunk(c * 16, 0, (x, y, z, kind) -> two.put((x * 4096L + y + 2048) * 4096 + z, kind));
        assertTrue(one.size() > 100, "blocks " + one.size());
        assertEquals(one, two);
    }
}
