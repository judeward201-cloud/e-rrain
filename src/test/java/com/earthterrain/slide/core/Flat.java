package com.earthterrain.slide.core;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.WorldNoise;
import java.util.HashMap;
import java.util.Map;

/** Made-up regions: an even slope along x, or any height by block, of one rock and one climate. */
final class Flat implements RegionSource {
    interface Height {
        double at(double x, double z);
    }

    static final WorldNoise WN = new WorldNoise(42, GenSettings.DEFAULT);
    private final Height height;
    private final double hardness, rain;
    private final Map<Long, RegionMaps> maps = new HashMap<>();

    Flat(double hardness, double rain, Height height) {
        this.hardness = hardness;
        this.rain = rain;
        this.height = height;
    }

    public long seed() { return 42; }
    public GenSettings settings() { return GenSettings.DEFAULT; }
    public WorldNoise noise() { return WN; }

    public RegionMaps region(int rx, int rz) {
        return maps.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, k -> {
            GenSettings s = settings();
            RegionMaps m = new RegionMaps(rx, rz, s.cellsPerRegion(), s.marginCells(), s.cellSize());
            for (int c = 0; c < m.height.length; c++) {
                m.height[c] = (float) height.at((m.globalI(c) + 0.5) * m.cellSize, (m.globalJ(c) + 0.5) * m.cellSize);
                m.rock[c] = (float) (0.55 + 0.5 * hardness);
                m.rain[c] = (float) rain;
                m.temp[c] = 0.5f;
                m.flow[c] = (float) (2 * rain);
                m.hand[c] = 60;
                m.biome[c] = (byte) BiomeId.MEADOW.ordinal();
            }
            Grid.slope(m.height, m.n, m.cellSize, m.slope);
            return m;
        });
    }
}
