package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class CoverGridTest {
    /** Every chunk's height is 100 x + z; chunks past x = 5 are not loaded. */
    private static final class Land implements CoverGrid.World {
        int reads;
        float extra;

        @Override
        public boolean loaded(int x, int z) {
            return x <= 5;
        }

        @Override
        public void read(int x, int z, float[] to) {
            reads++;
            Arrays.fill(to, 100 * x + z + extra);
        }
    }

    @Test
    void readsNearestFirstAndKeepsPlacesWhenThePlayerMoves() {
        Land land = new Land();
        CoverGrid g = new CoverGrid();
        g.update(0, 0, land, 9, 0);
        assertEquals(9, land.reads);
        assertEquals(-101, g.at(-1, -16 * 1), "chunk -1, -1");
        assertEquals(CoverGrid.UNKNOWN, g.at(16 * 3, 0), "loaded, not looked at yet: counts as covered");
        assertEquals(CoverGrid.OPEN, g.at(16 * 6, 0), "not loaded: in the open");
        g.update(0, 0, land, 999, 0);
        int all = land.reads;
        assertEquals(14 * 16, all);
        g.update(-1, 0, land, 999, 0);
        assertEquals(16, land.reads - all, "one step to the side reads one row");
        assertEquals(-900, g.at(-9 * 16, 0));
    }

    @Test
    void onlyChangesAreHandedOut() {
        Land land = new Land();
        CoverGrid g = new CoverGrid();
        g.update(0, 0, land, 999, 0);
        int s = CoverGrid.slot(2, 3);
        assertNotNull(g.takeChanged(s));
        assertNull(g.takeChanged(s));
        g.update(0, 0, land, 0, 256);
        assertNull(g.takeChanged(s), "read again, still the same");
        land.extra = 1;
        g.update(0, 0, land, 0, 256);
        assertEquals(204, g.takeChanged(s)[0]);
    }
}
