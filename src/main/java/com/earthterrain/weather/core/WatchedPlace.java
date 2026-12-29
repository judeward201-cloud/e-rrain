package com.earthterrain.weather.core;

import java.util.List;

/**
 * Keeps the weather going while no player is in the overworld (G2.6.5): a weather command from the server console asks for
 * a place, which then counts as a player until a real one turns up. One thread.
 */
public final class WatchedPlace {
    private static final String ID = "watched place";
    /** Commands this close (blocks) to the watched place leave it where it is; its grid covers 4 km each way. */
    static final int NEAR = 2048;

    private WeatherGrids.Player place;

    /** Watches (x, z). */
    public void ask(int x, int z) {
        if (place == null || Math.max(Math.abs((double) x - place.x()), Math.abs((double) z - place.z())) > NEAR) place = new WeatherGrids.Player(ID, x, z);
    }

    /** Where the weather has to be: at the players, else at the watched place, if any. */
    public List<WeatherGrids.Player> where(List<WeatherGrids.Player> players) {
        if (!players.isEmpty()) place = null;
        return place == null ? players : List.of(place);
    }
}
