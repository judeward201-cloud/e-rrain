package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** G1.9.7.2: boulders and crags are the right size, where they belong, and never at water. */
class RocksTest {
    static final WorldNoise WN = new WorldNoise(8675309L, GenSettings.DEFAULT);

    /** Even ground of one slope, rising to the east. */
    record Even(BiomeId biome, double slope, double temp) implements Rocks.Ground {
        @Override public BiomeId biome(int x, int z) { return biome; }
        @Override public int height(int x, int z) { return 200 + (int) Math.floor(slope * x); }
    }

    /** Level ground with a cliff 40 high every 128 blocks, its foot at x = 64, sinking gently again from x = 100. */
    record Cliffs(BiomeId biome) implements Rocks.Ground {
        @Override public BiomeId biome(int x, int z) { return biome; }
        @Override public double slope() { return 0.08; }
        @Override public double temp() { return 0.5; }
        @Override public int height(int x, int z) {
            int m = Math.floorMod(x, 256);
            return 200 + (int) (Grid.clamp(m - 64, 0, 20) * 2 - 40 * Grid.clamp((m - 100) / 156.0, 0, 1));
        }
    }

    static List<Rocks.Rock> all(Rocks.Ground g) {
        List<Rocks.Rock> out = new ArrayList<>();
        for (int cz = -40; cz < 40; cz++) for (int cx = -40; cx < 40; cx++) {
            for (Rocks.Rock r : Rocks.inChunk(WN, cx, cz, g)) {
                assertEquals(cx, Math.floorDiv(r.x(), 16));
                assertEquals(cz, Math.floorDiv(r.z(), 16));
                out.add(r);
            }
        }
        return out;
    }

    static double perChunk(BiomeId b, double slope) {
        return all(new Even(b, slope, 0.5)).size() / 6400.0;
    }

    @Test
    void sizesAndShapes() {
        List<Rocks.Rock> rocks = all(new Even(BiomeId.ALPINE_TUNDRA, 0.5, 0.5));
        int crags = 0, small = 0, big = 0;
        for (Rocks.Rock r : rocks) {
            int reach = r.reach(), n = 0, x0 = 99, x1 = -99, z0 = 99, z1 = -99;
            double top = 0;
            for (int z = -reach - 3; z <= reach + 3; z++) for (int x = -reach - 3; x <= reach + 3; x++) {
                double t = r.top(r.x() + x, r.z() + z);
                if (t <= 0) continue;
                n++;
                top = Math.max(top, t);
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); z0 = Math.min(z0, z); z1 = Math.max(z1, z);
                assertTrue(Math.max(Math.abs(x), Math.abs(z)) <= reach, "outside its reach: " + r);
            }
            assertTrue(n >= 3 && top >= 0.5 && top <= 16, n + " columns, top " + top + ": " + r);
            assertTrue(Math.round(top) <= Math.max(x1 - x0, z1 - z0) + 2, "a column " + top + " high: " + r);
            if (!r.boulder()) { crags++; assertTrue(n >= 5, n + " columns: " + r); }
            else if (r.a() < 1.5) small++;
            else if (r.a() > 2) big++;
        }
        assertTrue(crags > rocks.size() / 100 && crags < rocks.size() / 2, crags + " of " + rocks.size());
        assertTrue(big > 20 && small > 2 * big, "a few big ones among many small: " + big + ", " + small);
        assertEquals(rocks, all(new Even(BiomeId.ALPINE_TUNDRA, 0.5, 0.5)), "same every time");
    }

    @Test
    void whereTheyBelong() {
        double tundra = perChunk(BiomeId.ALPINE_TUNDRA, 0.5), plains = perChunk(BiomeId.PLAINS, 0.02), steppe = perChunk(BiomeId.COLD_STEPPE, 0.05);
        int foot = 0, cliff = 0, others = 0, near = 0, far = 0;
        double nearSize = 0, farSize = 0;
        for (Rocks.Rock r : all(new Cliffs(BiomeId.COLD_STEPPE))) {
            if (!r.boulder()) continue;
            int x = Math.floorMod(r.x(), 256);
            if (x >= 40 && x < 68) foot++; else if (x >= 68 && x < 82) cliff++; else others++;
            if (x >= 58 && x < 68) { near++; nearSize += r.a(); }
            if (x >= 44 && x < 54) { far++; farSize += r.a(); }
        }
        System.out.printf("rocks per chunk: tundra %.3f, plains %.3f, steppe %.3f; cliff foot %d, face %d, elsewhere %d; size near %.2f (%d), far %.2f (%d)%n",
                tundra, plains, steppe, foot, cliff, others, nearSize / near, near, farSize / far, far);
        assertTrue(tundra > 0.2 && tundra < 1.5, "tundra " + tundra);
        assertTrue(plains < 0.08 && steppe < 0.15, "plains " + plains + ", steppe " + steppe);
        assertTrue(foot > 300 && cliff < foot / 10 && others < foot / 2, "cliff foot " + foot + ", face " + cliff + ", elsewhere " + others);
        assertTrue(farSize / far > 1.1 * nearSize / near, "big blocks farthest out");
        for (BiomeId b : List.of(BiomeId.SWAMP, BiomeId.BEACH, BiomeId.RIVER, BiomeId.OCEAN, BiomeId.SALT_MARSH)) assertEquals(0, perChunk(b, 0.2), b.name());
        for (Rocks.Rock r : all(new Even(BiomeId.STONY_PEAKS, 1.5, 0.5))) assertTrue(!r.boulder(), "boulder on a cliff");
    }

    @Test
    void materials() {
        for (Rocks.Rock r : all(new Even(BiomeId.ALPINE_TUNDRA, 0.4, 0.5))) {
            assertEquals(null, r.foreign(), "foreign rock where no ice went");
            assertEquals(Rocks.Stone.STONE, Rocks.material(r, BiomeId.ALPINE_TUNDRA, RockField.SANDSTONE));
            assertEquals(Rocks.Stone.ANDESITE, Rocks.material(r, BiomeId.ALPINE_TUNDRA, RockField.VOLCANIC));
            assertEquals(Rocks.Stone.CALCITE, Rocks.material(r, BiomeId.ALPINE_TUNDRA, RockField.CHALK));
            assertEquals(Rocks.Stone.SANDSTONE, Rocks.material(r, BiomeId.DESERT, RockField.BASEMENT));
        }
        List<Rocks.Rock> cold = all(new Even(BiomeId.ALPINE_TUNDRA, 0.4, 0.2));
        long foreign = cold.stream().filter(r -> r.foreign() != null).count();
        assertTrue(foreign > 20 && foreign < cold.size() / 3, foreign + " of " + cold.size());
        // One kind per group: neighbours a few blocks apart mostly agree (two groups may touch).
        int same = 0, other = 0;
        for (Rocks.Rock p : cold) for (Rocks.Rock q : cold) {
            if (p == q || p.foreign() == null || q.foreign() == null || Math.hypot(p.x() - q.x(), p.z() - q.z()) > 8) continue;
            if (p.foreign() == q.foreign()) same++; else other++;
        }
        assertTrue(same > 20 * other && same > 50, same + " same, " + other + " other");
    }

    @Test
    void cragsDiffer() {
        // Crags have more than one height, steep faces and ledges, and no two look the same.
        java.util.Set<String> seen = new java.util.HashSet<>();
        int n = 0, steep = 0, level = 0;
        for (Rocks.Rock r : all(new Even(BiomeId.COLD_STEPPE, 0.05, 0.5))) {
            if (r.boulder()) continue;
            n++;
            StringBuilder sb = new StringBuilder();
            int m = r.reach();
            for (int z = -m; z <= m; z++) for (int x = -m; x < m; x++) {
                long h = Math.round(r.top(r.x() + x, r.z() + z)), e = Math.round(r.top(r.x() + x + 1, r.z() + z));
                sb.append(h).append(' ');
                if (h == 0 && e == 0) continue;
                if (Math.abs(h - e) >= 2) steep++; else level++;
            }
            assertTrue(seen.add(sb.toString()), "same shape twice");
        }
        assertTrue(n > 30 && steep > level / 4 && level > steep / 2, n + " crags, " + steep + " steep, " + level + " level");
    }

    @Test
    void groupsNotEvenlySpread() {
        // Far more pairs of near neighbours than the same number of evenly scattered rocks would have.
        List<Rocks.Rock> rocks = all(new Even(BiomeId.ALPINE_TUNDRA, 0.4, 0.5)).stream().filter(Rocks.Rock::boulder).toList();
        long pairs = 0;
        for (Rocks.Rock p : rocks) for (Rocks.Rock q : rocks) if (p != q && Math.hypot(p.x() - q.x(), p.z() - q.z()) < 10) pairs++;
        double even = rocks.size() * (double) rocks.size() * Math.PI * 100 / (1280.0 * 1280);
        assertTrue(pairs > 4 * even, pairs + " pairs, even spread " + even);
    }

    @Test
    void standsOnTheGround() {
        // On a slope every column of a rock starts in the ground, and the rock doesn't climb it or hang down it.
        for (double slope : new double[]{0, 0.4, 0.8}) {
            Even g = new Even(BiomeId.ALPINE_TUNDRA, slope, 0.5);
            for (Rocks.Rock r : all(g)) {
                int gy = g.height(r.x(), r.z()), m = r.reach();
                assertTrue(r.topY(r.x(), r.z(), gy, gy) > gy, "nothing to see: " + r);
                for (int z = -m; z <= m; z++) for (int x = -m; x <= m; x++) {
                    int ground = g.height(r.x() + x, r.z() + z), top = r.topY(r.x() + x, r.z() + z, gy, ground);
                    if (top == Integer.MIN_VALUE) continue;
                    assertTrue(top > ground && top - ground <= r.height() * 1.25 + 4, top - ground + " above the ground: " + r);
                }
            }
        }
    }

    @Test
    void neverAtWater() {
        // Land in strips 24 wide between 8-wide rivers.
        Rocks.Ground g = new Rocks.Ground() {
            @Override public BiomeId biome(int x, int z) { return Math.floorMod(x, 32) < 8 ? null : BiomeId.ALPINE_TUNDRA; }
            @Override public double slope() { return 0.4; }
            @Override public double temp() { return 0.5; }
            @Override public int height(int x, int z) { return 200; }
        };
        List<Rocks.Rock> rocks = all(g);
        assertTrue(rocks.size() > 100, "only " + rocks.size());
        for (Rocks.Rock r : rocks) for (int z = -12; z <= 12; z++) for (int x = -12; x <= 12; x++) {
            if (r.top(r.x() + x, r.z() + z) > 0) assertTrue(g.biome(r.x() + x, r.z() + z) != null, "in water: " + r);
        }
    }
}
