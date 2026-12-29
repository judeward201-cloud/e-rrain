package com.earthterrain.hazard.core;

import com.earthterrain.weather.core.PrecipKind;
import com.earthterrain.weather.core.SurfaceWeather;
import com.earthterrain.weather.core.WindExposure;

/**
 * When snow, wind and cold make a blizzard, what the cold does to a player, and where the wind piles the snow up (G2.5.1.3). Plain numbers. {@code power} is
 * 0 (none) to 1. Everything is asked of the simulated weather at the place and height itself, nothing of the biome or the season.
 */
public final class BlizzardRules {
    private BlizzardRules() {}

    /** The setting now; the forecast, which has no settings of its own, asks it too. */
    public static volatile BlizzardRate rate = BlizzardRate.NORMAL;

    /** Wind (m/s) at which falling snow starts to drive along the ground, and at which the storm is at its worst. */
    static final double WIND_FROM = 11, WIND_FULL = 20;
    /** Snowfall (the simulation's precipitation, 0 to 2) that fills the air; with less the wind has less to carry. */
    static final double SNOW_FULL = 0.4;
    /** Colder than this (°C) the snow is dry and drives fully; at 0 °C it is wet, heavy and sticks. */
    static final double DRY = -4;

    /** @param snowfall precipitation that falls as snow at the place, else 0 */
    public static double power(double windMs, double snowfall, double tempC) {
        return power(windMs, snowfall, tempC, rate);
    }

    public static double power(double windMs, double snowfall, double tempC, BlizzardRate rate) {
        if (rate == BlizzardRate.NEVER || snowfall <= SurfaceWeather.FALLS || tempC >= 0.5) return 0;
        double wind = clamp((windMs / rate.wind - WIND_FROM) / (WIND_FULL - WIND_FROM));
        double snow = Math.sqrt(clamp(snowfall / SNOW_FULL)), dry = clamp(0.4 + 0.6 * tempC / DRY);
        return wind <= 0 ? 0 : Math.max(0.05, wind * snow * dry);
    }

    /** The power over a block, whatever shelters it; {@code sea} is the height of the sea. */
    public static double power(SurfaceWeather.Snapshots weather, int x, int y, int z, int sea) {
        if (weather.kindAt(x, y - sea, z) != PrecipKind.SNOW) return 0;
        SurfaceWeather.Wind w = weather.windAt(x, y, z);
        SurfaceWeather.Column c = weather.at(x, y - sea, z);
        return w == null || c == null ? 0 : power(Math.hypot(w.u(), w.v()), c.precip(), c.tempC());
    }

    // ---- sight ----

    /** Mist of the client's weather (1 = 24 blocks of sight) in a blizzard: even a weak one takes most of the view. */
    public static double mist(double power) {
        return clamp(power * 8) * (0.7 + 0.3 * clamp(power));
    }

    // ---- cold ----

    /** Seconds in the open at full power, without warm clothes, until the cold hurts; and seconds of shelter until one is warm again. */
    static final double FREEZES = 60, WARMS = 25;
    /** Less wind chill than this does nothing: a house, a cave, the foot of a wall. */
    static final double SHELTERED = 0.08;
    /** Seconds between two hits of the cold, half a heart each. */
    public static final int HURT_EVERY = 6;

    /**
     * How cold a player is after {@code seconds} more, 0 (warm) to 1 (frozen: it hurts).
     *
     * @param exposure share of the wind that reaches them, 0 to 1
     * @param warm     pieces of warm clothing, 0 to 4; with four the cold does nothing
     * @param fire     a campfire or something like it is close
     */
    public static double chill(double chill, double power, double exposure, int warm, boolean fire, double seconds) {
        double cold = power * exposure;
        if (fire || cold < SHELTERED || warm >= 4) return Math.max(0, chill - seconds / WARMS);
        return Math.min(1, chill + seconds / FREEZES * cold * (1 - warm / 4.0));
    }

    /** Blocks upwind within which a wall under a roof makes it indoors. */
    static final int INDOORS = 16;

    /**
     * {@link WindExposure} for the cold: under a roof with a wall upwind none of the wind gets in. Its own value there falls only
     * with the distance to the wall, so that a player in the middle of their own house would still freeze.
     */
    public static double exposure(WindExposure.Ground g, double x, double y, double z, double dirX, double dirZ) {
        int by = (int) Math.floor(y);
        if (g.top((int) Math.floor(x), (int) Math.floor(z)) > by)
            for (int d = 1; d <= INDOORS; d++)
                if (g.solid((int) Math.floor(x - dirX * d), by, (int) Math.floor(z - dirZ * d))) return 0;
        return WindExposure.at(g, x, y, z, dirX, dirZ);
    }

    // ---- drifts ----

    /** Columns upwind in which a wall, a tree or a house makes a lee; blocks around a player in which snow drifts; columns tried per tick at full power. */
    public static final int LEE = 8, RADIUS = 40;
    static final double TRIES = 8;

    public static double tries(double power) {
        return TRIES * power;
    }

    /**
     * Snow layers a column gets behind what stands upwind, 0 if nothing does.
     *
     * @param rise blocks that the column at distance 1, 2, ... {@link #LEE} upwind stands higher than this one
     * @param most layers of the deepest drift
     */
    public static int drift(int[] rise, int most) {
        double best = 0;
        for (int d = 1; d <= rise.length; d++) {
            double h = Math.min(4, rise[d - 1]);
            if (h <= 0) continue;
            // Deepest at the foot, down to nothing at about three times the height of the obstacle.
            best = Math.max(best, (0.5 + h / 8) * (1 - (d - 1) / (3 * h)));
        }
        return (int) Math.round(most * clamp(best));
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }
}
