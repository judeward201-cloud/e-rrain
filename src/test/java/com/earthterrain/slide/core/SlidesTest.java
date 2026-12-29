package com.earthterrain.slide.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.quake.core.Quake;
import com.earthterrain.quake.core.Shaking;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** G4.3.2: rain, melting snow and quakes set slides off. */
class SlidesTest {
    /** Soft wet ridges over a region border (x = 8192). */
    private static Slides hills() {
        HILLS.restore(List.of());
        return HILLS;
    }

    /** One for all: working out its maps takes the time. */
    private static final Slides HILLS = fresh();

    private static Slides fresh() {
        return new Slides(new Flat(0.6, 0.8, (x, z) -> 900 + 200 * Math.sin(x / 330) + 40 * Math.sin(z / 270)));
    }

    private static List<Slides.Slide> rain(Slides s, double mm) {
        return s.byWater(7200, 2000, 9200, 4000, (x, z) -> mm);
    }

    @Test
    void waterDrainsAndAddsUp() {
        assertEquals(0, SoilWater.after(0, 0, 0, 5));
        double once = SoilWater.after(20, 60, 10, 4), twice = SoilWater.after(SoilWater.after(20, 60, 10, 1.5), 60, 10, 2.5);
        assertEquals(once, twice, 1e-9);
        assertTrue(SoilWater.after(100, 0, 0, 3) < 40);
        assertEquals(SoilWater.after(0, 0, 50, 3), SoilWater.after(0, 50, 0, 3), 1e-9, "melting snow counts as rain does");
        assertTrue(SoilWater.after(0, 5000, 0, 100) <= SoilWater.SOAKS * SoilWater.DRAINS + 1e-9);
    }

    @Test
    void moreRainMoreSlides() {
        int before = 0;
        assertTrue(hills().byWater(7200, 2000, 9200, 4000, Slides.Water.USUAL).isEmpty());
        for (double mm : new double[] {30, 120, 250, 500}) {
            int cells = rain(hills(), mm).stream().mapToInt(s -> s.cells().size()).sum();
            assertTrue(cells >= before, mm + " mm: " + cells + " after " + before);
            before = cells;
        }
        assertTrue(before > 20, "cells that slide in a flood of rain: " + before);
    }

    @Test
    void slidesAreConnectedNotTooLargeAndTheSameForEverybody() {
        List<Slides.Slide> all = rain(hills(), 400);
        Set<Slides.Cell> seen = new HashSet<>();
        for (Slides.Slide s : all) {
            assertTrue(s.cells().size() <= Slides.MOST && s.volume() > 0);
            for (Slides.Cell c : s.cells()) {
                assertTrue(seen.add(c), "a cell in two slides");
                assertTrue(s.cells().size() == 1 || s.cells().stream().anyMatch(d -> Math.abs(d.i() - c.i()) + Math.abs(d.j() - c.j()) == 1));
            }
        }
        assertEquals(all, rain(fresh(), 400));
        assertTrue(all.stream().anyMatch(s -> s.cells().stream().anyMatch(c -> c.i() < 256) && s.cells().stream().anyMatch(c -> c.i() >= 256)),
                "none runs over the region border at cell 256");
    }

    @Test
    void whatHasSlidStaysDown() {
        Slides s = hills();
        List<Slides.Slide> first = rain(s, 400);
        first.forEach(s::slid);
        assertTrue(rain(s, 400).isEmpty());
        long[] saved = s.gone();
        s.restore(List.of());
        assertEquals(first, rain(s, 400));
        s.restore(Arrays.stream(saved).boxed().toList());
        assertTrue(rain(s, 400).isEmpty());
        assertArrayEquals(saved, s.gone());
    }

    @Test
    void quakesSetOffMoreWhenStrongNearAndWet() {
        Quake strong = quake(6.8, 8200, 3000), weak = quake(4, 8200, 3000), far = quake(6.8, 8200, 60_000);
        int dry = cells(strong, 0), wet = cells(strong, 60);
        assertTrue(dry > 10, "strong quake, usual weather: " + dry);
        assertTrue(wet >= dry, wet + " " + dry);
        assertTrue(cells(weak, 0) < 0.1 * dry, "weak quake: " + cells(weak, 0) + ", strong " + dry);
        assertEquals(0, cells(far, 0));
    }

    private static int cells(Quake q, double more) {
        Slides s = hills();
        return s.byQuake(7200, 2000, 9200, 4000, more == 0 ? Slides.Water.USUAL : (x, z) -> 36 + more, q).stream().mapToInt(k -> k.cells().size()).sum();
    }

    private static Quake quake(double m, double x, double z) {
        return new Quake(1, 0, x, z, 900, 400, m, Quake.Cause.FOLD, 1, 0, Shaking.breaks(m), 0);
    }
}
