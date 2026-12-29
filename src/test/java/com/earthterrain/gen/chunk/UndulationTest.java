package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.WorldNoise;
import org.junit.jupiter.api.Test;

/** G1.9.6: slope detail keeps its size but no longer repeats at one wavelength (peaks less evenly spaced). */
class UndulationTest {
    static double old(WorldNoise wn, double x, double z) {
        return wn.fineDetail.fbm(x / 48.0, z / 48.0, 3);
    }

    /** {coefficient of variation of the spacing between successive peaks along x, std dev}. */
    static double[] stats(WorldNoise wn, boolean neu) {
        int len = 4096, lines = 40;
        java.util.List<Integer> gaps = new java.util.ArrayList<>();
        double var = 0; long cnt = 0;
        for (int l = 0; l < lines; l++) {
            double z = l * 977.0, x0 = l * 613.0;
            double[] v = new double[len];
            for (int i = 0; i < len; i++) { v[i] = neu ? ColumnSampler.fineDetail(wn, x0 + i, z) : old(wn, x0 + i, z); var += v[i] * v[i]; cnt++; }
            int last = -1;
            for (int i = 1; i < len - 1; i++) {
                if (v[i] > v[i - 1] && v[i] >= v[i + 1]) { if (last >= 0) gaps.add(i - last); last = i; }
            }
        }
        double m = gaps.stream().mapToInt(Integer::intValue).average().orElse(0), sv = 0;
        for (int g : gaps) sv += (g - m) * (g - m);
        return new double[]{Math.sqrt(sv / gaps.size()) / m, Math.sqrt(var / cnt)};
    }

    @Test
    void lessRegularSameSize() {
        WorldNoise wn = new WorldNoise(8675309L, GenSettings.DEFAULT);
        double[] o = stats(wn, false), n = stats(wn, true);
        String m = String.format("old spacing cv %.3f sd %.3f, new cv %.3f sd %.3f", o[0], o[1], n[0], n[1]);
        System.out.println(m);
        assertTrue(n[0] > o[0] * 1.15, m);
        assertTrue(n[1] > o[1] * 0.8 && n[1] < o[1] * 1.3, m);
    }
}
