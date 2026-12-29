package com.earthterrain.volcano.run;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.volcano.core.EruptionClock.Eruption;
import org.junit.jupiter.api.Test;

class StartedEruptionsTest {
    private static Eruption eruption(long seed, double cold) {
        return new Eruption(1, 0, 1, 2, 3, cold, 1000, seed);
    }

    /** The caller stops the lava of what is returned, so none is left that {@code stop} cannot reach. */
    @Test
    void aSecondStartGivesBackTheFirst() {
        StartedEruptions s = new StartedEruptions();
        assertNull(s.put(7, eruption(1, 10), 0));
        assertEquals(eruption(1, 10), s.put(7, eruption(2, 10), 1));
        assertEquals(eruption(2, 10), s.all.get(7L));
    }

    @Test
    void anotherVolcanoOrAColdEruptionIsNotReplaced() {
        StartedEruptions s = new StartedEruptions();
        s.put(7, eruption(1, 10), 0);
        assertNull(s.put(8, eruption(2, 10), 1));
        assertNull(s.put(7, eruption(3, 30), 20));
        assertEquals(1, s.all.size());
        assertTrue(s.remove(7));
        assertFalse(s.remove(7));
    }
}
