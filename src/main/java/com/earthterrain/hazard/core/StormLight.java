package com.earthterrain.hazard.core;

import com.earthterrain.weather.core.CloudField;
import com.earthterrain.weather.core.SurfaceWeather;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * When and where a thundercloud lights up from inside, as each client sees it. How often follows the simulated storm, by the
 * same strength as the strikes ({@link Strikes#rate}); the moments themselves come from the world's time and the place, so
 * players side by side see the same.
 * <p>
 * Safety, fixed on purpose: swells of light begin at least {@link #SLOT} ticks apart, all storms and real strikes together,
 * so there are never more than 3 in any second. Each rises over {@link #RISE} ticks and falls over {@link #FALL}.
 */
public final class StormLight {
    public static final int SLOT = 7;
    public static final double RISE = 2.5, FALL = 9;
    /** Blocks per storm cell, and slots in which a cell makes at most one series of swells (6.3 s). */
    static final int CELL = 1024, WINDOW = 18;
    /** For so many ticks after a real strike nothing else lights up: the game makes the whole sky flicker then. */
    static final int AFTER_STRIKE = 20;

    /** The strongest place of a storm cell. {@code power} 0..1. */
    public record Storm(int cellX, int cellZ, double x, double z, double power) {}

    /** One swell of light. {@code bright} 0..1 before it is dimmed for the distance; {@code last}: the end of a series, thunder follows. */
    public record Swell(double x, double z, double high, double radius, double bright, boolean last, long start) {
        /** Its light {@code now} (ticks of the clock given to {@link StormLight#tick}), 0..{@link #bright}. */
        public double at(double now) {
            double t = now - start;
            if (t <= 0 || t >= RISE + FALL) return 0;
            return bright * smooth(t < RISE ? t / RISE : 1 - (t - RISE) / FALL);
        }
    }

    private final List<Swell> running = new ArrayList<>();
    private long clock, lastStart = -1000, lastStrike = -1000, lastSlot = Long.MIN_VALUE;
    private Swell strike;

    /** The storms of a field in which it thunders, one per cell of {@link #CELL} blocks. */
    public static List<Storm> storms(CloudField f) {
        Map<Long, Storm> out = new HashMap<>();
        for (int j = 0; j < CloudField.SIZE; j++) for (int i = 0; i < CloudField.SIZE; i++) {
            int k = j * CloudField.SIZE + i;
            double instab = (f.instab[k] & 255) / 255.0 * CloudField.MAX_INSTAB, rain = (f.rain[k] & 255) / 255.0 * CloudField.MAX_RAIN;
            // Where it snows nothing strikes either.
            if (!SurfaceWeather.thunders(instab, rain) || (f.snow[k] & 255) > 127) continue;
            int x = f.originX + i * CloudField.STEP, z = f.originZ + j * CloudField.STEP;
            int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
            double power = StormPower.lightning(instab, rain);
            out.merge((long) cx << 32 | cz & 0xFFFFFFFFL, new Storm(cx, cz, x, z, power), (a, b) -> b.power > a.power ? b : a);
        }
        return new ArrayList<>(out.values());
    }

    /** Share of the windows in which a storm of this strength lights up: in proportion to its strikes. */
    static double chance(double power) {
        return 0.9 * Strikes.rate(power) / Strikes.MOST;
    }

    /** What this storm does in this slot of the world's time, or null. */
    static Swell swell(Storm s, long slot, long start) {
        long window = Math.floorDiv(slot, WINDOW);
        int at = (int) Math.floorMod(slot, WINDOW);
        long h = mix(mix(s.cellX * 341873128712L + s.cellZ * 132897987541L) + window);
        if (unit(h, 0) >= chance(s.power)) return null;
        int count = 2 + (int) (unit(h, 1) * 4), next = (int) (unit(h, 2) * 5);
        for (int n = 0; n < count && next < WINDOW; n++) {
            int gap = 1 + (int) (unit(h, 10 + n) * 3);
            boolean last = n == count - 1 || next + gap >= WINDOW;
            if (next == at) return new Swell(s.x + 500 * (unit(h, 3) - 0.5) + 160 * (unit(h, 20 + n) - 0.5), s.z + 500 * (unit(h, 4) - 0.5) + 160 * (unit(h, 30 + n) - 0.5),
                    90 + 260 * unit(h, 5), 300 + 280 * unit(h, 6), last ? 1 : 0.35 + 0.4 * unit(h, 40 + n), last, start);
            next += gap;
        }
        return null;
    }

    /** A real bolt came down here: the cloud over it lights up in the next free slot. */
    public void strike(double x, double z) {
        strike = new Swell(x, z, 60, 380, 1, false, 0);
        lastStrike = clock;
    }

    /** Once per client tick. {@code time}: the world's. Of storms that light up at once the one that shows most does. Returns the new swell or null. */
    public Swell tick(long time, List<Storm> storms, double eyeX, double eyeZ) {
        clock++;
        running.removeIf(s -> clock - s.start > RISE + FALL);
        long slot = Math.floorDiv(time, SLOT);
        // The world's time may jump when the server corrects it: the client's own count keeps the distance.
        if (clock - lastStart < SLOT) return null;
        Swell best = null;
        if (strike != null) {
            best = new Swell(strike.x, strike.z, strike.high, strike.radius, strike.bright, false, clock);
            strike = null;
        } else if (slot != lastSlot && clock - lastStrike >= AFTER_STRIKE) {
            double most = 0;
            for (Storm s : storms) {
                Swell n = swell(s, slot, clock);
                double shows = n == null ? 0 : n.bright / (1 + Math.hypot(n.x - eyeX, n.z - eyeZ) / 2000);
                if (shows > most) { most = shows; best = n; }
            }
        }
        lastSlot = slot;
        if (best == null) return null;
        lastStart = clock;
        running.add(best);
        return best;
    }

    public List<Swell> running() {
        return running;
    }

    /** The clock of {@link #tick}, for {@link Swell#at}. */
    public double now(double partial) {
        return clock + partial;
    }

    /** How much of a glow is left for an eye this far away: near by it fills the view, so there it stays under a quarter of full brightness. */
    public static double dim(double distance) {
        return 0.025 + 0.975 * smooth((distance - 300) / 1700);
    }

    /** Share of the way to the eye that a glow is moved: deep in a tower it would hardly reach the side that is seen. At most 350 blocks. */
    public static double forward(double distance) {
        return Math.min(0.25, 350 / Math.max(1, distance));
    }

    static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private static long mix(long h) {
        h ^= h >>> 30; h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27; h *= 0x94D049BB133111EBL;
        return h ^ h >>> 31;
    }

    private static double unit(long h, int k) {
        return (mix(h + k * 0x9E3779B97F4A7C15L) >>> 11) / (double) (1L << 53);
    }
}
