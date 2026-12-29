package com.earthterrain.weather.core;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * The two atmosphere grids together (spec "Atmosphere grid"): a fine active grid around the players inside a coarse
 * background grid. The background owns the weather systems and feeds the active grid's edges, so lows and fronts form
 * out of sight and drift in.
 */
public final class WeatherWorld {
    public final AtmosphereGrid background, active;

    public WeatherWorld(ClimateSource climate, WeatherSettings activeSettings, WeatherSettings backgroundSettings,
                        int centreX, int centreZ, long seed, double day) {
        background = new AtmosphereGrid(climate, backgroundSettings, centreX, centreZ, seed, day);
        active = new AtmosphereGrid(climate, activeSettings, centreX, centreZ, seed + 1, day);
        active.setParent(background);
    }

    public WeatherWorld(ClimateSource climate, int centreX, int centreZ, long seed, double day) {
        this(climate, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, centreX, centreZ, seed, day);
    }

    private WeatherWorld(AtmosphereGrid background, AtmosphereGrid active) {
        this.background = background;
        this.active = active;
        active.setParent(background);
    }

    /** Writes both grids' live state. */
    public void save(DataOutputStream out) throws IOException {
        background.save(out);
        active.save(out);
    }

    /** Restores the weather written by {@link #save} at the place it was saved. */
    public static WeatherWorld load(ClimateSource climate, WeatherSettings activeSettings, WeatherSettings backgroundSettings,
                                    long seed, DataInputStream in) throws IOException {
        AtmosphereGrid b = AtmosphereGrid.load(climate, backgroundSettings, seed, in);
        return new WeatherWorld(b, AtmosphereGrid.load(climate, activeSettings, seed + 1, in));
    }

    /**
     * Test tool: puts a small, very deep low (like a tropical cyclone) beside (x, z), so a gale and rain pass over within minutes. It moves and fills
     * like any other low.
     */
    public void addStorm(double x, double z) {
        clearForStorm(background, x, z);
        addStorm(background, x, z);
    }

    /** Other lows make room for the test storm. */
    static void clearForStorm(AtmosphereGrid g, double x, double z) {
        g.lows.removeIf(o -> Math.hypot(o.x - x, o.z - z) < 1.5 * STORM_RADIUS * g.cs);
    }

    static void addStorm(AtmosphereGrid g, double x, double z) {
        double r = STORM_RADIUS * g.cs;
        // The low's wind is its pressure slope turned by the Coriolis angle. Straight upwind (as before G2.1.26) its
        // inflow blew against the wind it travels with: calm as it came, ~12 m/s only once it had passed. Now its track
        // passes STORM_PASS radii to the side where its turned wind blows along its motion (its strongest wind), and it
        // starts STORM_BEHIND radii back along that track.
        double uu = g.sampleAt(g.uUp, x, z), vv = g.sampleAt(g.vUp, x, z), s = Math.hypot(uu, vv);
        if (s < 1e-3) { uu = 1; vv = 0; s = 1; }
        uu /= s; vv /= s;
        double su = g.settings.spin() * vv, sv = -g.settings.spin() * uu; // the motion turned 90° against the spin
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(x + (su * STORM_PASS - uu * STORM_BEHIND) * r,
                z + (sv * STORM_PASS - vv * STORM_BEHIND) * r, 55, r, true);
        l.age = 0.6;
        l.hu = 1.2 * uu; l.hv = 1.2 * vv;
        g.lows.add(l);
    }

    /** Radius of the test storm in background cells: smaller than a normal low (6), so its pressure falls off steeply. */
    static final double STORM_RADIUS = 3;
    /** Test storm track: how far beside the player it passes and how far back it starts, in radii. */
    static final double STORM_PASS = 0.45, STORM_BEHIND = 0.7;

    /** Gives both grids the seed's jet stream. */
    public void setJet(JetStream jet) {
        background.jet = jet;
        active.jet = jet;
    }

    /** True when {@link #recentre} would move either grid. */
    public boolean needsRecentre(int x, int z) {
        return background.needsRecentre(x, z) || active.needsRecentre(x, z);
    }

    /** Half the width of the area the grids cover around their centre, blocks (with a cell of margin). */
    public double reach() {
        return (background.n / 2 + 1) * background.cs;
    }

    /** Keeps both grids around (x, z). */
    public void recentre(int x, int z) {
        background.recentre(x, z);
        active.recentre(x, z);
    }

    /** Longest piece both grids take before they look at each other again, days (1 minute). */
    static final double PIECE = 60 / Season.DAY_SECONDS;

    /**
     * Steps the background first, then the active grid that reads it. A jump is taken in pieces: in one go, the active
     * grid spent the whole jump under the lows and the surrounding air of the jump's last moment.
     */
    public void step(double day) {
        double from = active.day;
        int pieces = (int) Math.max(1, Math.ceil((day - from) / PIECE - 1e-6));
        for (int i = 1; i <= pieces; i++) {
            double d = i == pieces ? day : from + (day - from) * i / pieces;
            background.step(d, day);
            active.step(d, day);
        }
    }
}
