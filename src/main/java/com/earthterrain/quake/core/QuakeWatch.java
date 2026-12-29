package com.earthterrain.quake.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Says each tick which quakes start now near the players (G4.2.2). It asks a few seconds ahead, so the answer can be worked out on another thread.
 * All times are game days. Used by one thread.
 */
public final class QuakeWatch {
    /** Works out the quakes that start after {@code from}, up to and with {@code to}, and are noticed at any of the places. */
    @FunctionalInterface
    public interface Asker {
        CompletableFuture<List<Quake>> ask(double from, double to, List<double[]> places);
    }

    /** How far ahead it asks: 3 seconds. What is this late (12 seconds) was slept through. */
    static final double AHEAD = 60 / 24000.0, LATE = 240 / 24000.0;
    /** A longer jump of the clock is a command, not a night: what lies in it is forgotten. */
    static final double NIGHT = 1.1;
    /** Weakest shaking that still counts when it was slept through. */
    static final double WAKES = 5;

    private final Asker asker;
    private final List<Quake> coming = new ArrayList<>();
    private CompletableFuture<List<Quake>> asked;
    private double last = Double.NaN, upTo;

    public QuakeWatch(Asker asker) {
        this.asker = asker;
    }

    /** Forgets what is to come and begins anew at the next tick. */
    public void reset() {
        coming.clear();
        asked = null;
        last = Double.NaN;
    }

    /** The quakes that start now. Of those a night was slept through only the strongest, if it was strong enough to wake somebody. */
    public List<Quake> tick(double day, List<double[]> places) {
        if (!(day >= last && day <= last + NIGHT)) {
            reset();
            upTo = day;
        }
        last = day;
        if (places.isEmpty()) {
            coming.clear();
            asked = null;
            upTo = day;
            return List.of();
        }
        take();
        if (asked == null && upTo < day + AHEAD / 2) {
            double from = upTo;
            upTo = day + AHEAD;
            asked = asker.ask(from, upTo, places);
            take();
        }
        if (coming.isEmpty()) return List.of();
        List<Quake> now = new ArrayList<>();
        Quake missed = null;
        double most = WAKES;
        for (Quake q : coming) {
            if (q.day() > day) continue;
            if (q.day() >= day - LATE) {
                now.add(q);
                continue;
            }
            for (double[] p : places) {
                double s = Shaking.at(q, p[0], p[1], 0);
                if (s >= most) {
                    most = s;
                    missed = q;
                }
            }
        }
        coming.removeIf(q -> q.day() <= day);
        if (missed != null) now.add(missed);
        return now;
    }

    private void take() {
        if (asked == null || !asked.isDone()) return;
        coming.addAll(asked.join());
        asked = null;
    }
}
