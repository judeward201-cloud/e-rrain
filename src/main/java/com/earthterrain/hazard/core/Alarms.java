package com.earthterrain.hazard.core;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/** Who was warned of what: one warning per player and event, and a new one only after some quiet minutes. Not thread safe. */
public final class Alarms<P> {
    /** Ticks without danger after which the next danger counts as a new event. */
    public static final int REST = 6000;

    private final Map<Hazard, Map<P, Long>> last = new EnumMap<>(Hazard.class);

    /** Call now and then for each player in danger. True if they should be told now. */
    public boolean danger(P who, Hazard what, long time) {
        Map<P, Long> m = last.computeIfAbsent(what, h -> new HashMap<>());
        m.values().removeIf(t -> over(t, time));
        return m.put(who, time) == null;
    }

    public void clear() {
        last.clear();
    }

    /** Also when the clock was set back. */
    private static boolean over(long then, long now) {
        return now - then > REST || now < then;
    }
}
