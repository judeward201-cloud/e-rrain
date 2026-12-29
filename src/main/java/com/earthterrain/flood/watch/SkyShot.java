package com.earthterrain.flood.watch;

import java.util.HashMap;
import java.util.Map;

/** The weather over some gauges at one moment, kept so that another thread can read it. Where nothing was kept it is dry and freezing. */
public final class SkyShot implements Sky {
    private final Map<Long, float[]> kept = new HashMap<>();

    /** Keeps the weather at every point of a gauge. */
    public void keep(Gauge g, Sky sky) {
        Reading r = new Reading();
        for (int s = 0; s < g.sampleX().length; s++) {
            sky.read(g.sampleX()[s], g.sampleZ()[s], r);
            kept.put(Gauge.key(g.sampleX()[s], g.sampleZ()[s]), new float[] {(float) r.rain, (float) r.snow, (float) r.temp, (float) r.soil});
        }
    }

    @Override
    public void read(int x, int z, Reading out) {
        float[] v = kept.get(Gauge.key(x, z));
        out.rain = v == null ? 0 : v[0];
        out.snow = v == null ? 0 : v[1];
        out.temp = v == null ? 0 : v[2];
        out.soil = v == null ? 0 : v[3];
    }
}
