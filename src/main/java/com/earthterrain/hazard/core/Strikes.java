package com.earthterrain.hazard.core;

import java.util.ArrayDeque;

/** How often lightning strikes, and the shortest time between two strikes that the same player can see. Server thread. */
public final class Strikes {
    /** Strikes compared with the game's flat chance (about one in 10 s within 10 chunks): in the weakest and in the strongest storm. */
    public static final double LEAST = 0.5, MOST = 4;
    /** At least so many ticks between two strikes closer together than {@link #NEAR} blocks: every strike lights up the whole sky. */
    public static final int GAP = 60, NEAR = 1024;

    private record Strike(int x, int z, long time) {}

    private final ArrayDeque<Strike> recent = new ArrayDeque<>();
    private long count;

    public static double rate(double power) {
        return LEAST + (MOST - LEAST) * Math.max(0, Math.min(1, power));
    }

    /** Whether a strike may fall here now; if so it counts. */
    public boolean allow(int x, int z, long time) {
        recent.removeIf(s -> time - s.time >= GAP || time < s.time);
        for (Strike s : recent) if (Math.hypot(s.x - x, s.z - z) < NEAR) return false;
        recent.add(new Strike(x, z, time));
        count++;
        return true;
    }

    public long count() {
        return count;
    }

    public void clear() {
        recent.clear();
    }
}
