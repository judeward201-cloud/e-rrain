package com.earthterrain.quake.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** G4.2.2: each quake starts once and in time, and what a player notices of it. */
class QuakeWatchTest {
    private static final double TICK = 1 / 24000.0;
    private static final List<double[]> HERE = List.of(new double[] {0, 0});

    private static Quake quake(double day, double z, double m) {
        Quake q = Quakes.made(5, day, 0, z, m).get(0);
        return new Quake(Double.doubleToLongBits(day + z), day, q.x(), q.z(), q.depth(), q.top(), m, q.cause(), 1, 0, q.length(), 0);
    }

    private static CompletableFuture<List<Quake>> of(List<Quake> all, double from, double to) {
        return CompletableFuture.completedFuture(all.stream().filter(q -> q.day() > from && q.day() <= to).toList());
    }

    @Test
    void eachStartsOnceInItsTick() {
        List<Quake> all = new ArrayList<>();
        for (int k = 0; k < 40; k++) all.add(quake(10 + 0.013 * k + 1e-7, 500, 4));
        QuakeWatch w = new QuakeWatch((a, b, p) -> of(all, a, b));
        List<Quake> got = new ArrayList<>();
        for (int t = 0; t < 20_000; t++) for (Quake q : w.tick(10 + t * TICK, HERE)) {
            assertTrue(q.day() <= 10 + t * TICK && q.day() > 10 + (t - 1.01) * TICK, "late or early " + q.day());
            got.add(q);
        }
        assertEquals(all, got);
    }

    @Test
    void slowAnswersLoseNone() {
        List<Quake> all = List.of(quake(1 + 30 * TICK, 500, 4), quake(1 + 100 * TICK, 500, 4), quake(1 + 300 * TICK, 500, 4));
        List<Runnable> work = new ArrayList<>();
        QuakeWatch w = new QuakeWatch((a, b, p) -> {
            CompletableFuture<List<Quake>> f = new CompletableFuture<>();
            work.add(() -> f.complete(of(all, a, b).join()));
            return f;
        });
        List<Quake> got = new ArrayList<>();
        for (int t = 0; t < 500; t++) {
            got.addAll(w.tick(1 + t * TICK, HERE));
            if (t % 50 == 49) { work.forEach(Runnable::run); work.clear(); }
        }
        assertEquals(all, got);
    }

    @Test
    void afterANightOnlyTheStrongest() {
        List<Quake> all = List.of(quake(5.2, 500, 3), quake(5.3, 500, 5.5), quake(5.31, 500, 5));
        QuakeWatch w = new QuakeWatch((a, b, p) -> of(all, a, b));
        assertTrue(w.tick(5, HERE).isEmpty());
        assertEquals(List.of(all.get(1)), w.tick(5.6, HERE));
        assertTrue(w.tick(5.6 + TICK, HERE).isEmpty());

        w = new QuakeWatch((a, b, p) -> of(all.subList(0, 1), a, b));
        w.tick(5, HERE);
        assertTrue(w.tick(5.6, HERE).isEmpty(), "a weak one wakes nobody");

        w = new QuakeWatch((a, b, p) -> of(all, a, b));
        w.tick(2, HERE);
        assertTrue(w.tick(5.6, HERE).isEmpty(), "a jump of days is a command");
        assertTrue(w.tick(5.1, HERE).isEmpty(), "back in time");
        assertEquals(1, w.tick(5.2 + TICK, HERE).size() + w.tick(5.2 + 2 * TICK, HERE).size());
    }

    @Test
    void nobodyThereAsksNothing() {
        QuakeWatch w = new QuakeWatch((a, b, p) -> fail("asked"));
        for (int t = 0; t < 500; t++) assertTrue(w.tick(1 + t * TICK, List.of()).isEmpty());
    }

    @Test
    void rumbleThenShakingThatEnds() {
        Felt f = new Felt(quake(1, 3000, 6), 0, 1000);
        assertTrue(f.shakeAt(0, 0) - f.rumbleAt(0, 0) > 20 * 3, "warning of over 3 seconds at 3 km");
        assertEquals(0, f.shake(0, 0, f.shakeAt(0, 0) - 1));
        double most = 0;
        for (double t = f.shakeAt(0, 0); t < f.shakeAt(0, 0) + 400; t++) {
            double after = t - f.shakeAt(0, 0); // magnitude 6 shakes for 12 seconds
            if (after > 1 && after < 239) assertTrue(f.shake(0, 0, t) > 0 && !f.over(0, 0, t), "at " + t);
            if (after > 241) assertTrue(f.shake(0, 0, t) == 0 && f.over(0, 0, t), "at " + t);
            most = Math.max(most, f.shake(0, 0, t));
        }
        assertTrue(most > 0.1 && most < 1, "degrees " + most);
        Felt weak = new Felt(quake(1, 20_000, 3), 0, 0);
        for (int t = 0; t < 3000; t += 5) assertEquals(0, weak.shake(0, 0, t));
        // The strongest quake there is, right here, ends soon enough.
        assertTrue(new Felt(quake(1, 0, 7.2), 2, 0).over(0, 0, 20 * 17.5));
    }

    @Test
    void madeByHandWithAftershocks() {
        List<Quake> all = Quakes.made(99, 12.5, 100, -200, 6.5);
        Quake main = all.get(0);
        assertEquals(6.5, main.magnitude());
        assertEquals(12.5, main.day());
        assertFalse(main.aftershock());
        assertTrue(all.size() > 5);
        for (Quake q : all.subList(1, all.size())) assertTrue(q.main() == main.id() && q.day() >= 12.5 && q.day() <= 20.5 && q.magnitude() < 6);
        assertEquals(1, Quakes.made(99, 12.5, 100, -200, 4).size());
    }
}
