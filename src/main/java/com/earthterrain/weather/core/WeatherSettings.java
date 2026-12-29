package com.earthterrain.weather.core;

/** Runtime weather settings (server config, may change any time). */
public record WeatherSettings(int cellBlocks, int cells, double yearDays, double coriolisDeg, int spin) {
    /** 256-block cells, 32 × 32 = 8,192 blocks, 96-day year, 45° Coriolis turning to the right. */
    public static final WeatherSettings DEFAULT = new WeatherSettings(256, 32, 96, 45, 1);
    /** Background grid: 1,024-block cells, 32 × 32 = 32,768 blocks, where systems form out of sight. */
    public static final WeatherSettings BACKGROUND = new WeatherSettings(1024, 32, 96, 45, 1);

    /** The same grid with another year length (config). */
    public WeatherSettings withYearDays(double days) {
        return new WeatherSettings(cellBlocks, cells, days, coriolisDeg, spin);
    }

    public WeatherSettings withCells(int cellBlocks, int cells) {
        return new WeatherSettings(cellBlocks, cells, yearDays, coriolisDeg, spin);
    }
}
