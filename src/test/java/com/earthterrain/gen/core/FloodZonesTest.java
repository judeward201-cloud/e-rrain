package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.7.1.2: choke points and flood zones, on made-up valleys and coasts, and on two real regions at their border. */
class FloodZonesTest {
    static final int INNER = 256, MARGIN = 24, CS = 32;

    interface Shape { double at(int gi, int gj); }

    /** Made-up regions, each cell worked out from its global position. */
    static RiverNetwork.Regions world(java.util.function.BiConsumer<RegionMaps, Integer> fill) {
        Map<Long, RegionMaps> made = new HashMap<>();
        return (rx, rz) -> made.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, k -> {
            RegionMaps m = new RegionMaps(rx, rz, INNER, MARGIN, CS);
            for (int c = 0; c < m.n * m.n; c++) fill.accept(m, c);
            return m;
        });
    }

    /** A river along z = 0 to the west, falling 0.05 a cell, with a flat floor half as wide as given and steep sides. */
    static RiverNetwork.Regions valley(Shape halfFloor) {
        return world((m, c) -> {
            int gi = m.globalI(c), gj = m.globalJ(c), side = Math.abs(gj);
            double water = 100 + 0.05 * gi, half = halfFloor.at(gi, gj);
            double hand = side == 0 ? 0 : side <= half ? 1.5 : 1.5 + 15 * (side - half);
            m.height[c] = (float) (water + hand);
            m.hand[c] = (float) hand;
            m.river[c] = (byte) (side == 0 ? 1 : 0);
            m.flow[c] = side == 0 ? 200 : 1;
            int i = c % m.n, j = c / m.n, to = side == 0 ? c - 1 : gj > 0 ? c - m.n : c + m.n;
            m.receiver[c] = i == 0 || j == 0 || j == m.n - 1 ? -1 : to;
        });
    }

    static int at(FloodZones z, int gi, int gj) {
        return (gj - z.gj0) * z.n + gi - z.gi0;
    }

    @Test
    void narrowPlaceBacksWaterUp() {
        FloodZones z = FloodZones.window(valley((gi, gj) -> gi >= 70 && gi < 90 ? 1 : 14), INNER, CS, 0, -64, 200);
        assertEquals(1, z.chokes.size(), z.chokes.toString());
        FloodZones.Choke k = z.chokes.get(0);
        assertTrue(k.x() / CS >= 70 && k.x() / CS < 90 && k.z() == CS / 2, k.toString());
        assertTrue(k.rise() > 1.5 * k.plain() && k.width() < 0.5 * k.basin() && k.cells() > 1000, k.toString());
        int above = at(z, 100, 10), below = at(z, 60, 10);
        assertEquals(FloodZones.BACKWATER, z.zone[above]);
        assertEquals(FloodZones.RIVER | FloodZones.BACKWATER, z.from[above]);
        assertEquals(k.water() + k.rise(), z.level[above], 1e-3);
        assertEquals(FloodZones.RIVER, z.from[below]);
        assertTrue(z.depth[above] > z.depth[below] + 2);
        assertEquals(FloodZones.NONE, z.from[at(z, 100, 20)], "the hillside stays dry");
    }

    @Test
    void evenValleyHasNoChokePoint() {
        FloodZones z = FloodZones.window(valley((gi, gj) -> 14), INNER, CS, 0, -64, 128);
        assertTrue(z.chokes.isEmpty());
        assertEquals(FloodZones.rise(200) - 1.5, z.depth[at(z, 50, 1)], 0.2);
        assertEquals(FloodZones.RIVER, z.zone[at(z, 50, 14)]);
        assertEquals(FloodZones.NONE, z.zone[at(z, 50, 16)]);
    }

    /** A valley of changing width across region borders: every cell has one answer, whichever window it is asked in. */
    @Test
    void windowsAgree() {
        RiverNetwork.Regions w = valley((gi, gj) -> 8 + 7 * Math.sin(gi / 9.0) * Math.cos(gi / 31.0));
        FloodZones a = FloodZones.window(w, INNER, CS, 156, -100, 200), b = FloodZones.window(w, INNER, CS, 256, -40, 200);
        assertFalse(a.chokes.isEmpty());
        assertSame(a, b);
    }

    static void assertSame(FloodZones a, FloodZones b) {
        int seen = 0;
        for (int gj = Math.max(a.gj0, b.gj0); gj < Math.min(a.gj0 + a.n, b.gj0 + b.n); gj++)
            for (int gi = Math.max(a.gi0, b.gi0); gi < Math.min(a.gi0 + a.n, b.gi0 + b.n); gi++) {
                int p = at(a, gi, gj), q = at(b, gi, gj);
                assertEquals(a.from[p], b.from[q], "kinds at cell " + gi + "," + gj);
                assertEquals(a.zone[p], b.zone[q], "zone at cell " + gi + "," + gj);
                assertEquals(a.level[p], b.level[q], "level at cell " + gi + "," + gj);
                if (a.zone[p] != 0) seen++;
            }
        assertTrue(seen > 100, "flooded cells compared: " + seen);
    }

    /** Sea west of the line x = 0; {@code land} is the height east of it. */
    static RiverNetwork.Regions coast(double wind, Shape land) {
        return world((m, c) -> {
            int gi = m.globalI(c), gj = m.globalJ(c);
            m.height[c] = gi < 0 ? -20 : (float) land.at(gi, gj);
            m.hand[c] = Math.max(0, m.height[c]);
            m.receiver[c] = -1;
            m.windU[c] = (float) wind;
        });
    }

    @Test
    void surgeStopsAtDunesAndIsHigherToWindward() {
        Shape land = (gi, gj) -> gj > 0 && gi == 3 ? 12 : 1 + 0.02 * gi;
        FloodZones on = FloodZones.window(coast(1, land), INNER, CS, -20, -200, 400), off = FloodZones.window(coast(-1, land), INNER, CS, -20, -200, 400);
        int open = at(on, 10, -150), behind = at(on, 10, 150);
        assertEquals(FloodZones.SURGE, on.zone[open]);
        assertEquals(FloodZones.NONE, on.zone[behind], "a dune keeps the surge out");
        assertTrue(on.level[open] > off.level[open] + 1, on.level[open] + " against " + off.level[open]);
        assertEquals(FloodZones.NONE, on.zone[at(on, -5, 0)], "the sea is no flood zone");
        for (float l : on.level) assertTrue(l <= 6);
    }

    @Test
    void pocketUnderSeaLevelHasNoSurge() {
        RiverNetwork.Regions w = coast(1, (gi, gj) -> gi > 60 && gi < 72 && gj > -6 && gj < 6 ? -2 : gi < 40 ? 20 : 1);
        FloodZones z = FloodZones.window(w, INNER, CS, 40, -40, 80);
        for (byte b : z.from) assertEquals(0, b);
    }

    /** Real ground: a square over the corner of four regions, asked in two windows. */
    @Test
    @Tag("slow")
    void realRegionsAgreeAtTheirCorner() {
        WorldNoise wn = new WorldNoise(42, GenSettings.DEFAULT);
        Map<Long, RegionMaps> made = new HashMap<>();
        RiverNetwork.Regions r = (rx, rz) -> made.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, k -> RegionPipeline.generate(wn, GenSettings.DEFAULT, rx, rz));
        FloodZones a = FloodZones.window(r, INNER, CS, 206, 206, 70), b = FloodZones.window(r, INNER, CS, 236, 236, 70);
        assertSame(a, b);
    }
}
