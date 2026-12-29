package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Bars in wide rivers and crevasse splays beside them (G1.7.1.1). */
@Tag("slow")
class RiverBarsTest {
    private static final RiverScan.Source SRC = new RiverScan.Source(42, null);
    private static final int N = 256;

    private record Area(int x0, int z0, int[] ground, int[] water, boolean[] river, boolean[] bar, double[] sand) {}

    private static Area area(int x0, int z0, boolean on, int chunk) {
        Area a = new Area(x0, z0, new int[N * N], new int[N * N], new boolean[N * N], new boolean[N * N], new double[N * N]);
        RiverBars.ENABLED = Splays.ENABLED = on;
        try {
            int m = N / chunk;
            IntStream.range(0, m * m).parallel().forEach(q -> {
                ColumnSampler cs = new ColumnSampler(SRC);
                ColumnSampler.Column c = new ColumnSampler.Column();
                int cx = q % m * chunk, cz = q / m * chunk;
                cs.prepareRivers(x0 + cx, z0 + cz, x0 + cx + chunk - 1, z0 + cz + chunk - 1);
                for (int z = cz; z < cz + chunk; z++) for (int x = cx; x < cx + chunk; x++) {
                    cs.sample(x0 + x, z0 + z, c);
                    int i = z * N + x;
                    a.ground[i] = c.groundY();
                    a.water[i] = c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
                    a.river[i] = c.river;
                    a.bar[i] = c.bar;
                    a.sand[i] = c.splay;
                }
            });
        } finally {
            RiverBars.ENABLED = Splays.ENABLED = true;
        }
        return a;
    }

    /** The places with the strongest bars of region 0,1, at most {@code most} of each kind, 512 blocks apart or more. */
    private static List<int[]> places(int most) {
        List<int[]> out = new java.util.ArrayList<>();
        ColumnSampler cs = new ColumnSampler(SRC);
        List<double[]> all = new java.util.ArrayList<>();
        for (int z = 8192; z < 16384; z += 512) for (int x = 0; x < 8192; x += 512) {
            cs.prepareRivers(x, z, x + 511, z + 511);
            for (double[] v : cs.barValues()) if (v[5] >= x && v[5] < x + 512 && v[6] >= z && v[6] < z + 512) all.add(v);
        }
        for (int kind = 0; kind < 2; kind++) {
            final int k = kind;
            all.sort(java.util.Comparator.comparingDouble(v -> -Math.abs(v[k])));
            int n = 0;
            for (double[] v : all) {
                if (n == most || Math.abs(v[k]) < 0.6) break;
                int x = (int) v[5] - N / 2, z = (int) v[6] - N / 2;
                if (out.stream().anyMatch(o -> Math.hypot(o[0] - x, o[1] - z) < 512)) continue;
                out.add(new int[] {x, z, k});
                n++;
            }
        }
        return out;
    }

    /** Bars only raise the bed: water keeps its level, none spills over a dry bar, and there are dry ones of both kinds. */
    @Test
    void barsKeepTheWaterWhereItIs() {
        List<int[]> places = places(3);
        int[] dry = new int[2];
        for (int[] p : places) {
            Area on = area(p[0], p[1], true, 32), off = area(p[0], p[1], false, 32);
            for (int z = 1; z < N - 1; z++) for (int x = 1; x < N - 1; x++) {
                int i = z * N + x;
                String at = "(" + (p[0] + x) + "," + (p[1] + z) + ")";
                if (!on.bar[i]) {
                    // A notch in the bank that counted as a strip between two waters is bank again beside a dry bar.
                    if (off.river[i] && on.water[i] == Integer.MIN_VALUE) assertTrue(on.ground[i] >= off.water[i] && barNear(on, x, z), "river ran dry at " + at);
                    else if (off.river[i]) assertEquals(off.water[i], on.water[i], "river water changed at " + at);
                    continue;
                }
                assertTrue(off.water[i] != Integer.MIN_VALUE, "bar outside the river at " + at);
                assertTrue(on.ground[i] >= off.ground[i], "bar dug at " + at);
                if (on.water[i] != Integer.MIN_VALUE) { assertEquals(off.water[i], on.water[i], "water level changed at " + at); continue; }
                dry[p[2]]++;
                assertTrue(on.ground[i] <= off.water[i] + 2, "bar too high at " + at);
                for (int d : new int[] {1, -1, N, -N}) assertTrue(on.water[i + d] <= on.ground[i], "water stands over the bar at " + at);
            }
        }
        assertTrue(dry[0] > 500, "dry point bars " + dry[0]);
        assertTrue(places.stream().noneMatch(p -> p[2] == 1) || dry[1] > 100, "dry islands " + dry[1]);
    }

    private static boolean barNear(Area a, int x, int z) {
        for (int j = Math.max(0, z - 12); j < Math.min(N, z + 13); j++) for (int i = Math.max(0, x - 12); i < Math.min(N, x + 13); i++) if (a.bar[j * N + i]) return true;
        return false;
    }

    /** With G1.4.15 and G1.9.34: a dry bar has a land or shore biome, not the water's or the sea's, and no rock lip hangs over one. */
    @Test
    void dryBarsAreLand() {
        ColumnSampler cs = new ColumnSampler(SRC);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int dry = 0, wet = 0;
        for (int[] p : places(3)) {
            cs.prepareRivers(p[0], p[1], p[0] + N - 1, p[1] + N - 1);
            for (int z = p[1]; z < p[1] + N; z += 2) for (int x = p[0]; x < p[0] + N; x += 2) {
                cs.sample(x, z, c);
                if (!c.bar) continue;
                String at = c.biome + " at (" + x + "," + z + ")";
                boolean water = c.biome == com.earthterrain.gen.core.BiomeId.RIVER || c.biome == com.earthterrain.gen.core.BiomeId.FROZEN_RIVER;
                if (c.waterTop > c.surfaceY) { wet++; assertTrue(water, "shoal has " + at); continue; }
                dry++;
                assertTrue(!water && !c.biome.isOcean(), "dry bar has " + at);
                assertTrue(c.lip == 0 && c.roofLo == Integer.MIN_VALUE, "lip over the bar, " + at);
            }
        }
        assertTrue(dry > 200 && wet > 200, "dry " + dry + ", shoal " + wet);
    }

    /** A boat gets through beside every bar: water 5 wide and 2 deep on at least one side, all along the river's middle line. */
    @Test
    void boatsPassEveryBar() {
        ColumnSampler cs = new ColumnSampler(SRC);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int looked = 0;
        for (int[] p : places(6)) {
            cs.prepareRivers(p[0], p[1], p[0] + N - 1, p[1] + N - 1);
            for (double[] g : cs.debugSegments()) {
                double l = Math.hypot(g[2] - g[0], g[3] - g[1]), hw = g[6];
                if (g[9] != 0 || hw < RiverBars.WIDE_HI || l < 1 || g[0] < p[0] + 40 || g[0] > p[0] + N - 40 || g[1] < p[1] + 40 || g[1] > p[1] + N - 40) continue;
                int run = 0, best = 0;
                boolean bar = false;
                for (int k = (int) -hw; k <= hw; k++) {
                    cs.sample((int) Math.floor(g[0] - k * (g[3] - g[1]) / l), (int) Math.floor(g[1] + k * (g[2] - g[0]) / l), c);
                    bar |= c.bar;
                    run = c.waterTop >= c.surfaceY + 2 ? run + 1 : 0;
                    best = Math.max(best, run);
                }
                if (!bar) continue;
                looked++;
                assertTrue(best >= 5, "only " + best + " wide at " + g[0] + "," + g[1]);
            }
        }
        assertTrue(looked > 30, "bars crossed " + looked);
    }

    @Test
    void sameWhateverIsAskedFor() {
        for (int[] p : places(2)) {
            Area chunks = area(p[0], p[1], true, 16), large = area(p[0], p[1], true, 128);
            assertArrayEquals(chunks.ground, large.ground);
            assertArrayEquals(chunks.water, large.water);
        }
    }

    /** Fans lie inside their region, low and sandy, and no wall stands along them or their gap. */
    @Test
    void splaysAreLowFans() {
        List<Splays.Splay> found = Oxbows.found(new ColumnSampler(SRC), 0, 1).splays();
        assertTrue(!found.isEmpty() && found.size() < 40, "splays " + found.size());
        int sandy = 0;
        for (Splays.Splay s : found.subList(0, Math.min(5, found.size()))) {
            assertTrue(s.x() > 40 && s.x() < 8152 && s.z() > 8232 && s.z() < 16344);
            int x0 = (int) (s.x() + s.ux() * s.length() / 2) - N / 2, z0 = (int) (s.z() + s.uz() * s.length() / 2) - N / 2;
            Area on = area(x0, z0, true, 32), off = area(x0, z0, false, 32);
            int steep = 0;
            for (int z = 1; z < N - 1; z++) for (int x = 1; x < N - 1; x++) {
                int i = z * N + x;
                if (on.sand[i] <= 0.4 || on.water[i] != Integer.MIN_VALUE) continue;
                sandy++;
                assertTrue(on.ground[i] <= ColumnSampler.SEA_TOP + s.level() + 5, "fan too high at " + (x0 + x) + "," + (z0 + z));
                for (int d : new int[] {1, -1, N, -N}) {
                    assertTrue(on.water[i + d] <= on.ground[i], "water stands over the fan at " + (x0 + x) + "," + (z0 + z));
                    if (on.water[i + d] == Integer.MIN_VALUE && Math.abs(on.ground[i] - on.ground[i + d]) > 2 && Math.abs(off.ground[i] - off.ground[i + d]) <= 2) steep++;
                }
            }
            assertTrue(steep <= 20, "steps of 3 or more " + steep + " on the fan at " + x0 + "," + z0);
        }
        assertTrue(sandy > 1500, "sand " + sandy);
    }
}
