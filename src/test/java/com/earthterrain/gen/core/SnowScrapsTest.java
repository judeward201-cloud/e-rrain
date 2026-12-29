package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Scraps of green inside a snowfield too small to read as a place are snowed over; real valleys are not (G1.4.8.6). */
class SnowScrapsTest {
    static final int N = 40;

    /** A snowfield with a w x w square of meadow and hills in it; the biome in the middle afterwards. */
    private static BiomeId middle(int w, double tsl, double height, BiomeId right) {
        byte[] b = new byte[N * N];
        for (int c = 0; c < b.length; c++) b[c] = (byte) (c % N >= 20 ? right : SNOWY_SLOPES).ordinal();
        for (int j = 20 - w / 2; j < 20 - w / 2 + w; j++) for (int i = 20 - w / 2; i < 20 - w / 2 + w; i++) b[j * N + i] = (byte) (i % 2 == 0 ? MEADOW : WINDSWEPT_HILLS).ordinal();
        float[] h = new float[N * N], t = new float[N * N];
        Arrays.fill(h, (float) height);
        Arrays.fill(t, (float) tsl);
        Biomes.snowScraps(b, N, h, t);
        return BiomeId.byId(b[20 * N + 20]);
    }

    @Test
    void mixedScrapIsSnowedOver() {
        assertEquals(SNOWY_SLOPES, middle(6, 0.21, 300, SNOWY_SLOPES));
        assertEquals(SNOWY_SLOPES, middle(6, 0.5, 720, SNOWY_SLOPES), "a dip just under the snow line");
    }

    @Test
    void realPlacesStay() {
        assertEquals(MEADOW, middle(12, 0.21, 300, SNOWY_SLOPES), "144 cells are a place");
        assertEquals(MEADOW, middle(6, 0.3, 300, SNOWY_SLOPES), "too warm for snow");
        assertEquals(MEADOW, middle(6, 0.5, 600, SNOWY_SLOPES), "a valley far below the snow line");
        assertEquals(MEADOW, middle(6, 0.21, 300, ALPINE_TUNDRA), "part of the green land beside the snow");
    }
}
