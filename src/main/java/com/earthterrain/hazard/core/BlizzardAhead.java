package com.earthterrain.hazard.core;

import com.earthterrain.weather.core.Season;
import com.earthterrain.weather.core.SurfaceWeather;
import com.earthterrain.weather.core.WeatherGrids;

/**
 * The first blizzard of the next minutes at one place: how strong it gets (0 if none comes) and in how many seconds it begins (0: it is here). Blizzards form on the
 * spot at least as often as they drift in, so looking up the wind finds few of them in time; a copy of the simulation run ahead finds them (G2.5.1.3).
 */
public record BlizzardAhead(double power, double seconds) {
    public static final BlizzardAhead NONE = new BlizzardAhead(0, 0);
    /** How far ahead is looked, and the steps, seconds. */
    public static final int SECONDS = 240, STEP = 15;
    /** Weaker ones are not worth a warning. */
    public static final double WORTH = 0.1;

    /**
     * @param copy from {@link WeatherGrids#copyAt}; it is run ahead, on any thread, for some hundredths of a second
     * @param sea  height of the sea, blocks
     */
    public static BlizzardAhead look(WeatherGrids copy, int x, int y, int z, int sea) {
        double start = copy.day(), most = 0, begins = 0;
        for (int s = 0; s <= SECONDS; s += STEP) {
            if (s > 0) copy.step(start + s / Season.DAY_SECONDS);
            double p = BlizzardRules.power(new SurfaceWeather.Snapshots(copy.actives()), x, y, z, sea);
            if (p >= WORTH && most == 0) begins = s;
            if (p >= WORTH) most = Math.max(most, p);
        }
        return most == 0 ? NONE : new BlizzardAhead(most, begins);
    }

    /** What sky and wind show of it already, 0 to its strength, more as it comes nearer. */
    public double signs(double secondsLater) {
        double left = Math.max(0, seconds - secondsLater);
        return power * Math.max(0, 1 - left / SECONDS);
    }
}
