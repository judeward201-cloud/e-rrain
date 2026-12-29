package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.EruptionClock.Stage;
import java.util.Map;
import java.util.TreeMap;

/**
 * What volcanoes do: the {@link EruptionClock}'s eruptions, plus those somebody started early, which are all that has to be
 * remembered. While a started one runs it takes the place of the clock's.
 */
public final class Eruptions {
    private final EruptionClock clock;
    /** By {@link Volcano#key}, one each. */
    private final Map<Long, Eruption> started;

    /** @param clock null if volcanoes do not erupt by themselves */
    public Eruptions(EruptionClock clock, Map<Long, Eruption> started) {
        this.clock = clock;
        this.started = started;
    }

    /** The eruption under way at a day, or else the next one; null if there is none to come. */
    public Eruption next(Volcano v, double day) {
        Eruption s = started.get(v.key()), n = null;
        if (s != null && day >= s.cold()) s = null;
        if (s != null && day >= s.smoke()) return s;
        if (clock != null) n = clock.current(v, day);
        return s == null || n != null && n.smoke() <= s.smoke() ? n : s;
    }

    public Stage stage(Volcano v, double day) {
        Eruption e = next(v, day);
        return e == null ? Stage.QUIET : e.stage(day);
    }

    /** What is seen and felt of a volcano at a day: of its eruption, or of magma that gets stuck on its way up. */
    public Signs signs(Volcano v, double day) {
        Eruption e = next(v, day);
        return Signs.of(e, day, clock == null ? 0 : clock.push(v, day));
    }

    /** Lets a volcano's next eruption by {@code like} happen now, beginning with a stage. Null if it is dead. */
    public static Eruption start(EruptionClock like, Volcano v, Stage from, double day) {
        Eruption e = like.next(v, day);
        return e == null ? null : e.later(day - e.starts(from) - 1e-6); // a moment ago, so rounding does not leave it waiting
    }

    /** The eruptions of a list that are not over at a day. */
    public static Map<Long, Eruption> notOver(Map<Long, Eruption> all, double day) {
        Map<Long, Eruption> out = new TreeMap<>(all);
        out.values().removeIf(e -> day >= e.cold());
        return out;
    }
}
