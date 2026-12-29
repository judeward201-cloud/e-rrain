package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import com.earthterrain.weather.core.GroundSnow;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Far-terrain columns (Distant Horizons, G5.6.1) match the chunk fill: same surface height and water, the top block
 * is what the palette (the chunk fill's {@link Surface} in game) gives for the surface, and the runs are what
 * Distant Horizons accepts (top down, no gaps or overlaps, down to the floor).
 */
class FarColumnTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);
    private static final int MIN_Y = -64, MAX_Y = 640;

    /** Names blocks by depth below the surface, so the test sees which surface layer ended up where. */
    private static class Names implements FarColumn.Palette<String> {
        final boolean allCold;
        int surfaceY;
        Names(boolean allCold) { this.allCold = allCold; }
        public String ice() { return "ice"; }
        public String snow(int layers) { return "snow:" + layers; }
        public String underSnow(String top) { return top + " snowy"; }
        public boolean cold(BiomeId b) { return allCold || Biomes.snowy(b); }
        public String water() { return "water"; }
        public String air() { return "air"; }
        public String stone() { return "stone"; }
        public String deepslate() { return "deepslate"; }
        public String leaves(FarColumn.Tree t) { return "leaves:" + t; }
        public void begin(int x, int z, ColumnSampler.Column c) { surfaceY = c.surfaceY; }
        public String at(int y) {
            int d = surfaceY - y;
            return d == 0 ? "top" : d < 4 ? "soil" : null;
        }
    }

    @Test
    void matchesChunkFill() {
        FarColumn<String> far = new FarColumn<>(new ColumnSampler(SRC), new Names(false), MIN_Y, MAX_Y);
        ColumnSampler ref = new ColumnSampler(SRC);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int checked = 0, wet = 0, trees = 0;
        for (int bz = -4096; bz < 4096; bz += 1024) {
            for (int bx = -4096; bx < 4096; bx += 1024) {
                far.prepare(bx, bz, bx + 63, bz + 63);
                ref.prepareRivers(bx, bz, bx + 63, bz + 63);
                for (int i = 0; i < 64; i += 7) {
                    int x = bx + i, z = bz + (i * 5) % 64;
                    List<FarColumn.Run<String>> runs = far.build(x, z, true);
                    ref.sample(x, z, c);
                    int s = Math.max(MIN_Y + 1, Math.min(MAX_Y - 1, c.surfaceY));
                    assertEquals(s, far.col.surfaceY, "surface at " + x + "," + z);
                    assertTrue(runFor(runs, s).state().startsWith("top"), "top block at " + x + "," + z);
                    boolean frozen = runs.get(0).state().equals("ice") || runs.get(0).state().startsWith("snow");
                    if (frozen) runs = runs.subList(1, runs.size()); // snowAndIceWhereCold looks at these
                    if (runs.get(0).state().startsWith("leaves")) {
                        trees++;
                        assertEquals(s + 1, runs.get(0).bottom(), "canopy on the ground at " + x + "," + z);
                    }
                    if (s - 3 > MIN_Y) assertEquals("soil", runFor(runs, s - 3).state());
                    if (s > 40) assertEquals("stone", runFor(runs, Math.min(s - 30, 10)).state());
                    if (c.waterTop > s && !frozen) {
                        wet++;
                        assertEquals("water", runs.get(0).state());
                        assertEquals(c.waterTop + 1, runs.get(0).top());
                        assertEquals(s + 1, runs.get(0).bottom());
                    }
                    assertTrue(runs.stream().noneMatch(r -> r.state().equals("air")), "no floating leaves at " + x + "," + z);
                    checkRuns(runs);
                    checked++;
                }
            }
        }
        assertTrue(checked > 400 && wet > 0 && trees > 0, checked + " columns, " + wet + " wet, " + trees + " trees");
    }

    /** In cold biomes: ice on the water, snow on all ground that is not under a crown or a cliff; none elsewhere (G5.6.6). */
    @Test
    void snowAndIceWhereCold() {
        for (boolean cold : new boolean[] {true, false}) {
            Names names = new Names(cold) {
                @Override public boolean cold(BiomeId b) { return allCold; }
            };
            FarColumn<String> far = new FarColumn<>(new ColumnSampler(SRC), names, MIN_Y, MAX_Y);
            int ice = 0, crowns = 0, ground = 0;
            for (int bz = -4096; bz < 4096; bz += 1024) for (int bx = -4096; bx < 4096; bx += 1024) {
                far.prepare(bx, bz, bx + 63, bz + 63);
                for (int i = 0; i < 64; i += 7) {
                    List<FarColumn.Run<String>> runs = far.build(bx + i, bz + i, true);
                    checkRuns(runs);
                    int s = far.col.surfaceY;
                    String first = runs.get(0).state();
                    if (!cold) {
                        assertTrue(runs.stream().noneMatch(r -> r.state().contains("snow") || r.state().equals("ice")), "snow in a warm biome");
                    } else if (far.col.waterTop > s) {
                        ice++;
                        assertEquals("ice", first);
                        assertEquals(far.col.waterTop + 1, runs.get(0).top());
                        assertEquals(far.col.waterTop, runs.get(0).bottom());
                    } else if (first.startsWith("leaves")) {
                        crowns++; // no snow on it: Distant Horizons would draw the whole crown white
                        assertEquals(s + 1, runs.get(0).bottom());
                    } else if (s + 1 < MAX_Y && Math.max(far.col.slope, far.col.faceSlope) < 1.4) { // the test world is lower than the peaks
                        ground++;
                        assertEquals("snow:2", first);
                        assertEquals(s + 1, runs.get(0).bottom());
                        assertEquals("top snowy", runFor(runs, s).state());
                    }
                }
            }
            if (cold) assertTrue(ice > 0 && crowns > 0 && ground > 0, ice + " ice, " + crowns + " crowns, " + ground + " ground");
        }
        assertEquals(0, GroundSnow.farLayers(4), "cliffs stay bare");
    }

    @Test
    void noTreesWhenAsked() {
        FarColumn<String> far = new FarColumn<>(new ColumnSampler(SRC), new Names(false), MIN_Y, MAX_Y);
        far.prepare(0, 0, 255, 255);
        for (int x = 0; x < 256; x += 5) {
            List<FarColumn.Run<String>> runs = far.build(x, x, false);
            assertTrue(runs.stream().noneMatch(r -> r.state().startsWith("leaves")));
            checkRuns(runs);
        }
    }

    /** Top down, touching, ending at the floor: what Distant Horizons accepts. */
    private static void checkRuns(List<FarColumn.Run<String>> runs) {
        for (int k = 0; k < runs.size(); k++) {
            FarColumn.Run<String> r = runs.get(k);
            assertTrue(r.top() > r.bottom(), "empty run " + r);
            if (k > 0) assertEquals(runs.get(k - 1).bottom(), r.top(), "gap or overlap above " + r);
        }
        assertEquals(MIN_Y, runs.get(runs.size() - 1).bottom());
    }

    private static FarColumn.Run<String> runFor(List<FarColumn.Run<String>> runs, int y) {
        for (FarColumn.Run<String> r : runs) if (y >= r.bottom() && y < r.top()) return r;
        throw new AssertionError("no run at " + y);
    }
}
