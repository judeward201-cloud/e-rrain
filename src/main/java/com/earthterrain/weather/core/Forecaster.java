package com.earthterrain.weather.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Keeps the forecasts of the stations people look at (G2.4.2). {@link #get} only copies the weather there (well under a
 * millisecond); the runs go to the executor, one forecast at a time, and the answer is there at a later call.
 */
public final class Forecaster {
    /** A forecast is made anew after this long, days (1 minute). */
    static final double REFRESH_DAYS = 60 / Season.DAY_SECONDS;
    /** Past this age it is not shown any more (a night slept through, /tc season set). */
    static final double TOO_OLD_DAYS = 0.25;
    private static final int MOST = 16, CELL = 256;

    private record Place(int x, int z) {}

    private record Made(Forecast forecast, int changes) {}

    private final Executor executor;
    /** Guarded by this. */
    private final Map<Place, Made> made = new LinkedHashMap<>();
    private boolean busy;
    private volatile boolean stopped;
    /** Time the last forecast took on its thread, and the last copy on the caller's, µs. */
    public volatile long lastRunMicros, lastCopyMicros;

    public Forecaster(Executor executor) {
        this.executor = executor;
    }

    /**
     * The forecast for (x, y, z), or null while there is none yet; starts a new one when it is time. {@code changes}: a number that
     * is another one after a command changed the weather, which makes older forecasts wrong. Call only while nobody steps {@code now}.
     */
    public synchronized Forecast get(WeatherGrids now, double x, double y, double z, int changes) {
        Place at = new Place((int) Math.floor(x / CELL), (int) Math.floor(z / CELL));
        Made m = made.get(at);
        double age = m == null ? 0 : now.day() - m.forecast.madeAt();
        boolean valid = m != null && m.changes == changes && Math.abs(age) <= TOO_OLD_DAYS;
        if ((!valid || Math.abs(age) >= REFRESH_DAYS) && !busy && !stopped) {
            long t0 = System.nanoTime(), seed = t0;
            WeatherGrids copy = now.copyAt(x, z, seed);
            lastCopyMicros = (System.nanoTime() - t0) / 1000;
            if (copy != null) {
                busy = true;
                executor.execute(() -> make(copy, at, x, y, z, changes, seed));
            }
        }
        return valid ? m.forecast : null;
    }

    private void make(WeatherGrids copy, Place at, double x, double y, double z, int changes, long seed) {
        long t0 = System.nanoTime();
        Forecast f = null;
        try {
            f = Forecast.run(copy, x, y, z, Forecast.DAYS, Forecast.RUNS, seed, () -> stopped);
        } catch (RuntimeException | Error e) {
            stopped = true; // it would fail again every time
            throw e;
        } finally {
            lastRunMicros = (System.nanoTime() - t0) / 1000;
            synchronized (this) {
                busy = false;
                if (f != null) {
                    made.remove(at);
                    made.put(at, new Made(f, changes));
                    if (made.size() > MOST) made.remove(made.keySet().iterator().next());
                }
            }
        }
    }

    /** No more forecasts; a running one ends after its current run. */
    public void stop() {
        stopped = true;
    }

    /** True after {@link #stop} or an error. */
    public boolean stopped() {
        return stopped;
    }
}
