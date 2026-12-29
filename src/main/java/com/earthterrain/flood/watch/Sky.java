package com.earthterrain.flood.watch;

import com.earthterrain.weather.core.AtmosphereGrid;

/** The weather over a catchment, as the flood watch reads it once an hour of the game. */
public interface Sky {
    /** Millimetres of water an hour that fall at precipitation 1: the snow of the weather engine is 2 cm an hour, and 1 cm of snow is 1 mm of water. */
    double MM_PER_HOUR = 2;

    /** Fills {@code out} with the weather over block (x, z). */
    void read(int x, int z, Reading out);

    final class Reading {
        /** Rain that isn't snow, mm of water an hour. */
        public double rain;
        /** Snow on the ground, cm. */
        public double snow;
        /** Air temperature, °C; how wet the soil is, 0 to 1. */
        public double temp, soil;
    }

    /** The weather of one grid (the background one: it reaches over whole catchments). Read it only while no step runs. */
    static Sky of(AtmosphereGrid g) {
        return (x, z, out) -> {
            out.temp = g.sampleAt(g.t, x, z);
            out.snow = g.sampleAt(g.snow, x, z);
            out.soil = g.sampleAt(g.soil, x, z);
            int k = g.cellAt(x, z);
            boolean dry = k >= 0 && (g.ptype[k] == AtmosphereGrid.SNOW || g.ptype[k] == AtmosphereGrid.NONE);
            out.rain = dry ? 0 : MM_PER_HOUR * g.sampleAt(g.precip, x, z);
        };
    }
}
