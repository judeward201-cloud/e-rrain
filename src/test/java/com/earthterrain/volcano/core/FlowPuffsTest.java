package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FlowPuffsTest {
    /** 30 s at 20 blocks a second, falling 5 a second. */
    private static final PyroFlow.Track WAY = way();

    private static PyroFlow.Track way() {
        float[] at = new float[31 * 3];
        for (int k = 0; k <= 30; k++) { at[k * 3] = 1000 + 20 * k; at[k * 3 + 1] = 300 - 5 * k; at[k * 3 + 2] = -50; }
        return new PyroFlow.Track(3, at);
    }

    @Test
    void comeAndGoWithTheFront() {
        assertEquals(FlowPuffs.first(WAY, 1), FlowPuffs.end(WAY, 1), "none before it starts");
        assertEquals(FlowPuffs.first(WAY, 60), FlowPuffs.end(WAY, 60), "none after the last has gone");
        Plume.Puff p = new Plume.Puff();
        for (double time = 3; time < 33; time += 0.35) {
            double front = 1000 + 20 * (time - 3), most = 0;
            for (int n = FlowPuffs.first(WAY, time); n < FlowPuffs.end(WAY, time); n++) {
                FlowPuffs.puff(WAY, 0, n, time, p);
                assertTrue(p.alpha >= 0 && p.alpha <= 1 && p.radius > 3 && p.radius < 60, "radius " + p.radius);
                assertTrue(p.x < front + 25, "not ahead of the front");
                most = Math.max(most, p.x);
            }
            assertTrue(most > front - 50, "reaches the front at " + time);
        }
    }

    @Test
    void doNotJump() {
        Plume.Puff p = new Plume.Puff();
        for (int n = 0; n <= 20; n++) {
            double born = 3 + n * FlowPuffs.EVERY, x = 0, y = 0, alpha = 0;
            for (double time = born; time < born + FlowPuffs.LIFE + 0.1; time += 0.05) {
                FlowPuffs.puff(WAY, 0, n, time, p);
                assertTrue(Math.abs(p.alpha - alpha) < 0.1, "alpha " + alpha + " -> " + p.alpha); // no flashing
                if (time > born) assertTrue(Math.hypot(p.x - x, p.y - y) < 1.5);
                alpha = p.alpha; x = p.x; y = p.y;
            }
            assertTrue(alpha < 0.05);
        }
    }

    @Test
    void aWayOfOnePointIsFine() {
        PyroFlow.Track t = new PyroFlow.Track(0, new float[]{1, 2, 3});
        Plume.Puff p = new Plume.Puff();
        assertEquals(1, FlowPuffs.end(t, 5) - FlowPuffs.first(t, 5));
        FlowPuffs.puff(t, 0, 0, 5, p);
        assertTrue(Double.isFinite(p.x + p.y + p.z + p.radius + p.alpha));
    }

    @Test
    void aWayOnItsOwnLeavesNothingAndACrowdAllOfIt() {
        List<PyroFlow.Track> ways = new ArrayList<>(List.of(WAY, WAY, WAY, WAY));
        float[] stray = new float[31 * 3];
        for (int k = 0; k <= 30; k++) { stray[k * 3] = 1000 + 20 * k; stray[k * 3 + 2] = -50 + (k < 10 ? 0 : 20 * (k - 9)); }
        ways.add(new PyroFlow.Track(0, stray));
        float[][] c = FlowPuffs.company(ways);
        for (float f : c[0]) assertEquals(1, f);
        assertEquals(1, c[4][0]);
        assertEquals(0, c[4][c[4].length - 1]);
        // Every puff a way can hand out has its share.
        assertTrue(c[0].length >= FlowPuffs.end(WAY, 3 + WAY.seconds()));
    }
}
