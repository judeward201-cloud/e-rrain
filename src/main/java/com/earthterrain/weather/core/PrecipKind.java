package com.earthterrain.weather.core;

/**
 * What a column shows on the client (G2.3.2): rain or snow decided by the simulated precipitation type and the
 * temperature at that column's height, never by the biome. Dry biomes (desert, savanna) show rain when the weather rains.
 */
public final class PrecipKind {
    public static final int NONE = 0, RAIN = 1, SNOW = 2;
    /** Temperature drop with height, °C per block: 32.5 °C per 1,000 blocks: GenSettings.lapseRate 0.65 x the 50 °C temperature range. */
    public static double LAPSE = 0.0325;

    private PrecipKind() {}

    /** The per-column hash for {@link #at}, the same on the server and the client. */
    public static int column(int x, int z) {
        return x * 31 + z * 17;
    }

    /**
     * @param ptype  synced precipitation type ({@link AtmosphereGrid} NONE/RAIN/SNOW/SLEET/FREEZING_RAIN/HAIL)
     * @param tempC  synced air temperature at the player, °C
     * @param dy     the column's ground height minus the player's height, blocks
     * @param column a per-column hash, used to mix rain and snow for sleet
     */
    public static int at(byte ptype, double tempC, double dy, int column) {
        if (ptype == AtmosphereGrid.NONE) return NONE;
        double t = tempC - dy * LAPSE;
        return switch (ptype) {
            case AtmosphereGrid.SNOW -> t > 3 ? RAIN : SNOW;              // snow melts to rain well above freezing
            case AtmosphereGrid.SLEET -> (column & 1) == 0 ? RAIN : SNOW; // mixed
            default -> t < -1 ? SNOW : RAIN;                               // rain, freezing rain, hail; snow up high
        };
    }
}
