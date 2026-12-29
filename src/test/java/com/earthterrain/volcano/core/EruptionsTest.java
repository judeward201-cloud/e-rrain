package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.EruptionClock.Stage;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class EruptionsTest {
    private static final EruptionClock CLOCK = new EruptionClock(777);
    private static final List<Volcano> ALIVE = EruptionClockTest.volcanoes(777).stream().filter(v -> Activity.of(v) != Activity.DEAD).toList();

    @Test
    void withoutStartedOnesItIsTheClock() {
        Eruptions e = new Eruptions(CLOCK, Map.of());
        for (Volcano v : ALIVE) for (double day = 0; day < 400; day += 0.7) {
            assertEquals(CLOCK.stage(v, day), e.stage(v, day));
            Eruption n = e.next(v, day);
            assertTrue(n.cold() > day);
            // None is skipped: the one before is over.
            if (n.number() > 0) assertTrue(CLOCK.eruption(v, n.number() - 1).cold() <= day);
        }
    }

    @Test
    void startedOnesBeginAtOnceWithTheirStage() {
        for (Volcano v : ALIVE) for (Stage s : List.of(Stage.SMOKE, Stage.RUMBLING, Stage.ERUPTION, Stage.COOLING)) {
            double day = 1234.567;
            Eruption e = Eruptions.start(CLOCK, v, s, day);
            Map<Long, Eruption> started = new TreeMap<>(Map.of(v.key(), e));
            Eruptions all = new Eruptions(CLOCK, started);
            assertEquals(s, all.stage(v, day), "at once");
            assertSame(e, all.next(v, day + 0.01));
            // Afterwards the clock goes on as if nothing had been, and the list forgets it.
            assertEquals(CLOCK.stage(v, e.cold() + 0.001), all.stage(v, e.cold() + 0.001));
            assertEquals(1, Eruptions.notOver(started, day).size());
            assertEquals(0, Eruptions.notOver(started, e.cold()).size());
            // Also with the clock switched off.
            assertEquals(s, new Eruptions(null, started).stage(v, day));
            assertNull(new Eruptions(null, started).next(v, e.cold()));
        }
    }

    @Test
    void deadOnesStayDead() {
        for (Volcano v : EruptionClockTest.volcanoes(777)) if (Activity.of(v) == Activity.DEAD) {
            assertNull(new Eruptions(CLOCK, Map.of()).next(v, 50));
            assertNull(Eruptions.start(CLOCK, v, Stage.ERUPTION, 50));
        }
    }

    @Test
    void signsGrowUntilTheOutbreakAndFadeAfter() {
        Volcano v = ALIVE.get(0);
        Eruption e = CLOCK.eruption(v, 3);
        assertTrue(Signs.of(e, e.smoke() - 0.01).none());
        assertTrue(Signs.of(e, e.cold()).none());
        assertTrue(Signs.of(null, 0).none());
        Signs before = Signs.of(e, e.smoke());
        for (double day = e.smoke(); day < e.start(); day += 0.005) {
            Signs s = Signs.of(e, day);
            assertTrue(s.smoke() >= before.smoke() && s.rumble() >= before.rumble(), "grows at " + day);
            assertTrue(s.rumble() > 0, "quakes come before steam");
            assertTrue(day >= e.rumbling() || s.dark() < 0.1, "ash comes last");
            assertTrue(s.smoke() - before.smoke() < 0.05, "no jump");
            before = s;
        }
        assertTrue(Signs.of(e, e.start()).smoke() > 0.95);
        before = Signs.of(e, e.start());
        for (double day = e.start(); day < e.cold(); day += 0.005) {
            Signs s = Signs.of(e, day);
            assertTrue(s.smoke() <= before.smoke() + 1e-9 && s.rumble() <= before.rumble() + 1e-9, "fades at " + day);
            assertTrue(before.smoke() - s.smoke() < 0.05, "no jump");
            before = s;
        }
        assertTrue(before.smoke() < 0.02);
    }
}
