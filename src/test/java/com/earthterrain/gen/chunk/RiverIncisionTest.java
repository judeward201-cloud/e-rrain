package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Rivers sit in their valleys, not in slots cut far below the ground around them (sampled as chunk filling does). River
 * paths used to be pushed sideways up valley sides by the meander warp, and wide rivers drawn on narrow valley floors cut
 * into both sides: 17.5% of river columns in the mountains lay more than 20 blocks below the smooth ground. Streams
 * near a plan river that ran out over the sea floor were pulled toward its level: 71% on a steep coast.
 * Sums over many windows found on the map (G1.5.5.17): in one fixed window the share swung between 0 and 72% with every change
 * of climate or plan, or the river was gone and the test checked nothing. {@link IncisionScan} prints all windows.
 */
class RiverIncisionTest {
    /** The sum over the regions {rx, rz} of a seed; every single window stays under {@code each}. */
    private static IncisionScan.Count sum(long seed, IncisionScan.Where where, int perRegion, double each, int[]... regions) {
        RiverScan.Source src = RiverScan.Source.shared(seed);
        IncisionScan.Count all = IncisionScan.NONE;
        for (int[] r : regions) for (IncisionScan.Window w : IncisionScan.some(src, r[0], r[1], where, perRegion)) {
            IncisionScan.Count c = IncisionScan.count(src, w);
            assertTrue(c.river() < 100 || c.share() < each, String.format("%.0f%% of river columns deep in %s, e.g. %d,%d", 100 * c.share(), w, c.dx(), c.dz()));
            all = all.plus(c);
        }
        return all;
    }

    @Test
    void mountainRiversAreNotSlotsInTheSlope() {
        IncisionScan.Count c = sum(8675309L, IncisionScan.Where.HIGH, 8, 0.5, new int[]{0, 0});
        assertTrue(c.river() > 2000, "too few rivers to judge: " + c);
        assertTrue(c.share() < 0.03, String.format("%.1f%% of river columns more than 20 blocks below the ground: %s", 100 * c.share(), c));
    }

    /** No coast window over 50% (one was at 72% and the limit at 80% after the river rework), and 5% over all of them (measured 0-1.3%). */
    @Test
    void coastalStreamsDoNotCutGorgesToTheSea() {
        noGorges(sum(8675309L, IncisionScan.Where.COAST, 16, 0.5, new int[]{0, 0}));
    }

    @Tag("slow")
    @Test
    void norOnAnotherSeed() {
        noGorges(sum(777L, IncisionScan.Where.COAST, 16, 0.5, new int[]{0, -1}));
    }

    private static void noGorges(IncisionScan.Count c) {
        assertTrue(c.river() > 1000, "too few rivers to judge: " + c);
        assertTrue(c.share() < 0.05, String.format("%.1f%% of river columns more than 20 blocks below the ground: %s", 100 * c.share(), c));
        assertTrue(c.lowest() >= -2, "river water below sea level (pulled toward the sea floor): " + c);
    }
}
