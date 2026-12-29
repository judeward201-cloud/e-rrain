package com.earthterrain.weather.core;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.RegionMaps;

/** Climate read from the saved region maps (nearest cell). */
public final class RegionClimateSource implements ClimateSource {
    /** Returns the finished maps of region (rx, rz); may block while it generates. */
    public interface Regions {
        RegionMaps region(int rx, int rz);
    }

    private final Regions regions;
    private final int cellSize, cellsPerRegion;

    public RegionClimateSource(Regions regions, int cellSize, int cellsPerRegion) {
        this.regions = regions;
        this.cellSize = cellSize;
        this.cellsPerRegion = cellsPerRegion;
    }

    @Override
    public void sample(int x, int z, Sample out) {
        int gi = Math.floorDiv(x, cellSize), gj = Math.floorDiv(z, cellSize);
        RegionMaps r = regions.region(Math.floorDiv(gi, cellsPerRegion), Math.floorDiv(gj, cellsPerRegion));
        int c = r.index(gi, gj);
        out.tempC = r.temp[c] * 50 - 15;
        out.rain = r.rain[c];
        out.sun = r.sun[c];
        out.height = r.height[c];
        out.windU = r.windU[c];
        out.windV = r.windV[c];
        out.water = r.height[c] <= 0 || r.isLake(c);
        BiomeId b = BiomeId.byId(r.biome[c]);
        String name = b.name();
        out.forest = name.contains("FOREST") || name.contains("JUNGLE") || name.contains("TAIGA") ? 1f
                : name.contains("SAVANNA") || name.contains("GROVE") ? 0.4f : 0f;
    }
}
