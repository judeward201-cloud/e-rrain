package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Plants under the snow (G2.2.2.8), also tall ones (G2.2.2.9). */
class BuriedColumnsTest {
    @Test
    void thePlantAtThatHeightComesBack() {
        BuriedColumns b = new BuriedColumns(IntStream.empty());
        b.bury(0, -64, 3);
        b.bury(255, 1200, 20);
        BuriedColumns c = new BuriedColumns(b.packed()); // saved and loaded
        assertEquals(3, c.kindAt(0, -64));
        assertEquals(20, c.kindAt(255, 1200));
        assertEquals(1200, c.y(255));
        assertEquals(-1, c.kindAt(255, 1201));
        assertEquals(-1, c.kindAt(7, 0));
        c.forget(0);
        c.forget(255);
        assertTrue(c.isEmpty());
    }

    /** The numbers in worlds made before tall plants were buried: column | kind << 8 | (y + 2048) << 16. */
    @Test
    void readsOldWorlds() {
        int old = 37 | 14 << 8 | (300 + 2048) << 16;
        BuriedColumns b = new BuriedColumns(IntStream.of(old));
        assertEquals(14, b.kindAt(37, 300));
        assertArrayEquals(new int[] {old}, b.packed().toArray());
    }

    @Test
    void tallPlantsStandOutOfThinSnow() {
        assertTrue(BuriedColumns.covers(false, 1));
        assertFalse(BuriedColumns.covers(true, 1));
        assertTrue(BuriedColumns.covers(true, 2));
        assertTrue(BuriedColumns.covers(true, 7));
    }

    /** A roof over a buried plant: that snow is not where the weather's own pass looks, so it has to melt separately (G2.2.2.13). */
    @Test
    void snowUnderARoofIsNotOpen() {
        assertTrue(BuriedColumns.open(65, 65, 65, 64)); // open field
        assertTrue(BuriedColumns.open(65, 72, 65, 64)); // under leaves
        assertTrue(BuriedColumns.open(72, 72, 65, 64)); // on the leaves
        assertFalse(BuriedColumns.open(65, 70, 70, 69)); // a roof at 69
        assertFalse(BuriedColumns.open(65, 67, 67, 66)); // a block right above
        assertFalse(BuriedColumns.open(65, 72, 70, 69)); // a roof under leaves
        assertFalse(BuriedColumns.open(65, 70, 70, 64)); // a branch over it: the ground is found through the wood
    }

    @Test
    void aRoofCoversTheSnowBelowIt() {
        IntPredicate ground = y -> y <= 64;
        assertEquals(65, BuriedColumns.snowUnder(70, -64, y -> y == 65, ground));
        assertEquals(65, BuriedColumns.snowUnder(66, -64, y -> y == 65, ground));
        assertEquals(65, BuriedColumns.snowUnder(75, -64, y -> y == 65 || y == 72, ground)); // leaves with snow between
        assertEquals(BuriedColumns.NONE, BuriedColumns.snowUnder(70, -64, y -> false, ground));
        assertEquals(BuriedColumns.NONE, BuriedColumns.snowUnder(80, -64, y -> y == 65, y -> y <= 64 || y == 70)); // a second storey
        assertEquals(BuriedColumns.NONE, BuriedColumns.snowUnder(80, 60, y -> false, y -> false)); // stops at the bottom
    }

    @Test
    void roofedBareSnowIsSavedAndIsNoPlant() {
        BuriedColumns b = new BuriedColumns(IntStream.empty());
        b.bury(255, 1200, BuriedColumns.BARE);
        b.bury(3, 70, 4);
        BuriedColumns c = new BuriedColumns(b.packed());
        assertEquals(BuriedColumns.BARE, c.kindAt(255, 1200));
        assertEquals(1200, c.y(255));
        assertTrue(c.has(3));
        assertFalse(c.has(4));
        assertEquals(70, c.lowest(500));
        assertEquals(10, c.lowest(10));
    }

    @Test
    void plantsStandAgainUnlessThereIsNoRoom() {
        assertEquals(BuriedColumns.Return.STANDS, BuriedColumns.comesBack(true, true, true));
        assertEquals(BuriedColumns.Return.DROPS, BuriedColumns.comesBack(true, true, false));
        assertEquals(BuriedColumns.Return.STANDS, BuriedColumns.comesBack(false, true, false)); // one block tall
        assertEquals(BuriedColumns.Return.GONE, BuriedColumns.comesBack(true, false, false));
    }
}
