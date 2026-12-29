package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionMaps;

/**
 * What the ground under a place does to shaking (G4.2.1).
 *
 * @param hardness of the rock (0.5 shale .. 1.6 sandstone, {@code RockField.HARDNESS})
 * @param loose    blocks of loose ground (river mud, sand) over that rock
 * @param wet      0 dry .. 1 full of water
 */
public record Site(double hardness, double loose, double wet) {
    /** Most loose ground a valley floor counts for (blocks). */
    static final double FILL = 30;
    /** Most that any ground adds. */
    public static final double MOST = 1.9;

    /** Added to the strength on firm rock: up to about 1.8 on deep wet mud, down to about -0.4 on the hardest rock. */
    public double adds() {
        double mud = 1 - Math.exp(-loose / 8);
        return Grid.clamp(1.2 * mud + 0.6 * mud * wet - 0.6 * (hardness - 1) * (1 - mud), -0.5, MOST);
    }

    /** The ground of a cell of finished region maps, only read: flat land just over its river is what the river laid down. */
    public static Site of(RegionMaps m, int c) {
        double low = 1 - Grid.smoothstep(3, 30, m.hand[c]), flat = 1 - Grid.smoothstep(0.05, 0.35, m.slope[c]);
        double wet = Grid.clamp((1 - Grid.smoothstep(0, 14, m.hand[c])) * (0.4 + m.rain[c]), 0, 1);
        return new Site(hardness(m, c), 1 + FILL * low * flat, wet);
    }

    /** The maps keep how steep the rock holds, which erosion sets to 0.55 + half its hardness. */
    public static double hardness(RegionMaps m, int c) {
        return Grid.clamp((m.rock[c] - 0.55) / 0.5, 0.3, 2);
    }
}
