package com.earthterrain.gen.core;

/** Stage 3: sun, temperature, pressure, wind, heat transport and rain on a coarse grid ({@link AirTiles}), then on the region's ground. */
public final class ClimateModel {
    private ClimateModel() {}

    /** Pressure gradient (per 1,000 blocks) that maps to wind speed 1. Tuned with GenTool. */
    public static final double WIND_GRADIENT_FULL = 0.2;
    /** Scales the terrain gradient in the windward-rain factor (tuned so land rain q90 is near 0.62). */
    public static final double WINDWARD_SCALE = 0.4;

    /** How far past a plan tile its coarse climate grid reaches (continentality saturates at 2500 blocks). */
    static final double HALO_BLOCKS = 3000;

    /** Rain values below this are stretched a little drier, above it squeezed (see {@link #calibrate}). */
    static final double RAIN_KNEE = 0.4;

    /**
     * How fast air over land takes moisture back up (evaporation from soil and plants), per 64 blocks of travel. Kept
     * low so the lee side of ranges and deep interiors stay dry (rain q10 near 0.15). Was 0.004 before G1.9.1 and 0.002 until the regions shared
     * their air (G1.4.12): that air knows no lakes, which gave much of the moisture inland (without this land rain fell from 0.36 to 0.22).
     */
    static final double LAND_RECHARGE = 0.011;
    /** Hot ground is dried out and gives this share less back (from 7.5 C at sea level, in full from 27.5 C): the deserts. */
    static final double HOT_RECHARGE = 1;
    /**
     * Blocks inland at which the shared air is as continental as it gets. The plan's ice keeps 2500; the regions had 2500 too, but
     * from the nearest lake, not only from the sea.
     */
    static final double INLAND = 5500;
    /**
     * Turns transported rain into the 0..1 rain value. Retuned with {@link #LAND_RECHARGE} after G1.9.1's long ranges
     * put more land high and in rain shadows (land median fell to 0.31); 1.9 before. 2.4 until the plateaus (G1.9.4), whose steps add windward rain; 2.2 until G1.9.20 (rift shoulders and fault ridges add windward rain, land q90 rose to 0.68), 2.0 until G1.4.12. Calibrated by ClimateCalibrationTest.
     */
    static final double RAIN_SCALE = 2.1;

    /**
     * Maps raw land rain to the spec's calibrated spread (q10 0.15, median 0.37, q90 0.62, q98 0.86): raw values had the
     * right median but a long wet tail that hit the 1.2 clamp on wet coasts and windward slopes (G5.5.5). Always rising,
     * so wetter places stay wetter.
     */
    static double calibrate(double r) {
        double v = r < RAIN_KNEE ? RAIN_KNEE - 1.25 * (RAIN_KNEE - r) : RAIN_KNEE + 0.75 * (1 - Math.exp(-(r - RAIN_KNEE) / 1.05));
        return Grid.clamp(v, 0.02, 1.2);
    }

    /** Sea-level temperature, sun, pressure, wind and rain (before the windward slopes; null if not asked for) on a square grid. */
    record Air(float[] tsl, float[] sun, float[] pressure, float[] windU, float[] windV, float[] windSpeed, float[] rain) {
        float[][] fields() {
            return new float[][]{tsl, sun, pressure, windU, windV, windSpeed, rain};
        }
    }

    /**
     * The region's climate on its ground as it is now: the air every region shares ({@link AirTiles}), the lapse rate and the rain of
     * windward slopes. The air is read once per region; erosion only moves the ground under it.
     */
    public static void run(RegionMaps m, GenSettings s, WorldNoise wn) {
        if (m.airRain == null) wn.air.fill(m);
        final int n = m.n;
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                if (m.idle != null && m.idle[c]) continue;
                double h = m.height[c], r = m.airRain[c];
                if (h > 0) {
                    // Air moving up-slope (ground rises along the wind direction) is the windward side.
                    double ww = Grid.clamp((Grid.gradX(m.height, n, i, j, m.cellSize) * m.windU[c]
                            + Grid.gradZ(m.height, n, i, j, m.cellSize) * m.windV[c]) * WINDWARD_SCALE, -1, 1);
                    r = calibrate(r * (1 + 0.9 * ww));
                }
                m.rain[c] = (float) r;
                m.temp[c] = (float) (m.tsl[c] - Math.max(h, 0) / 1000 * s.lapseRate());
            }
        }
    }

    /** Sea-level temperature and temperature of a plan tile's coarse map ({@link Fjords}), from its own ground and {@link #HALO_BLOCKS} around it. */
    static void plan(RegionMaps m, GenSettings s, WorldNoise wn) {
        final int n = m.n;
        final int f = Math.max(1, n / 128);
        final int gr = n / f; // coarse cells over the tile's own map
        final double cb = (double) m.cellSize * f; // blocks per coarse cell
        final int hc0 = (int) Math.ceil(HALO_BLOCKS / cb);
        final int g = gr + 2 * hc0;
        final double ox = m.originX - hc0 * cb, oz = m.originZ - hc0 * cb;
        float[] hc = new float[g * g];
        boolean[] water = new boolean[g * g];
        Helpers.rows(g, cj -> {
            for (int ci = 0; ci < g; ci++) {
                int cc = cj * g + ci, ri = ci - hc0, rj = cj - hc0;
                if (ri < 0 || rj < 0 || ri >= gr || rj >= gr) {
                    hc[cc] = (float) Terrain.heightAt(wn, s, ox + (ci + 0.5) * cb, oz + (cj + 0.5) * cb, 0);
                    water[cc] = hc[cc] <= 0;
                    continue;
                }
                double sum = 0;
                int ocean = 0;
                for (int dj = 0; dj < f; dj++) for (int di = 0; di < f; di++) {
                    float h = m.height[(rj * f + dj) * n + ri * f + di];
                    sum += h;
                    if (h <= 0) ocean++;
                }
                hc[cc] = (float) (sum / (f * f));
                water[cc] = ocean * 2 > f * f;
            }
        });
        float[] tsl = solve(s, wn, g, cb, ox, oz, hc, water, false).tsl();
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int c = j * n + i;
            m.tsl[c] = (float) Grid.sample(tsl, g, (i + 0.5) / f - 0.5 + hc0, (j + 0.5) / f - 0.5 + hc0);
            m.temp[c] = (float) (m.tsl[c] - Math.max((double) m.height[c], 0) / 1000 * s.lapseRate());
        }
    }

    /** The sun's warmth (temperature units of 50 C) at a place in sun zone units. */
    static double sun(WorldNoise wn, GenSettings s, double x, double z) {
        return Grid.clamp(0.86 + s.globalWarmth() + 1.15 * wn.sun.fbm(x, z, 3), -0.15, 1.0);
    }

    /** {Sun, pressure noise} on a square grid of g cells of cb blocks a side from (ox, oz). */
    static float[][] sky(GenSettings s, WorldNoise wn, int g, double cb, double ox, double oz) {
        float[] sun = new float[g * g], pn = new float[g * g];
        for (int cj = 0; cj < g; cj++) {
            for (int ci = 0; ci < g; ci++) {
                double bx = ox + (ci + 0.5) * cb, bz = oz + (cj + 0.5) * cb;
                double z = s.sunZoneSize();
                sun[cj * g + ci] = (float) sun(wn, s, bx / z, bz / z);
                pn[cj * g + ci] = (float) wn.pressure.fbm(bx / (z * 0.6), bz / (z * 0.6), 3);
            }
        }

        return new float[][]{sun, pn};
    }

    /** The air over a square grid of g cells of cb blocks a side from (ox, oz), from its heights and water. */
    static Air solve(GenSettings s, WorldNoise wn, int g, double cb, double ox, double oz, float[] hc, boolean[] water, boolean withRain) {
        return solve(s, wn, g, cb, sky(s, wn, g, cb, ox, oz), hc, water, withRain);
    }

    /** As above with the {@link #sky} already known; 1. in it is the sun. */
    static Air solve(GenSettings s, WorldNoise wn, int g, double cb, float[][] sky, float[] hc, boolean[] water, boolean withRain) {
        final int gc = g * g;
        float[] sun = sky[0], pn = sky[1];
        // 2. Continentality.
        float[] dist = Grid.chamfer(water, g);
        // 3. Sea-level temperature.
        float[] tsl = new float[gc];
        for (int c = 0; c < gc; c++) {
            double cont = Grid.smoothstep(0, withRain ? INLAND : 2500, dist[c] * cb);
            tsl[c] = (float) (sun[c] + (sun[c] - 0.55) * s.oceanModeration() * (cont - 0.35) * 0.9);
        }

        // 4. Pressure -> wind -> heat transport, 3 rounds.
        float[] p = new float[gc], du = new float[gc], dv = new float[gc], spd = new float[gc], tmp = new float[gc];
        int blurR = Math.max(1, (int) Math.round(1500 / cb));
        double baseAngle = Math.toRadians(s.coriolisStrength()) * wn.coriolisSign;
        // Deflect right = clockwise when looking down (+X east, +Z south): rotate by -angle in screen space.
        double seaCos = Math.cos(-baseAngle * 1), seaSin = Math.sin(-baseAngle * 1), landCos = Math.cos(-baseAngle * 0.6), landSin = Math.sin(-baseAngle * 0.6);
        for (int round = 0; round < 3; round++) {
            for (int c = 0; c < gc; c++) p[c] = (float) (-(tsl[c] - 0.55) * (water[c] ? 0.7 : 1.3) + 0.12 * pn[c]);
            Grid.boxBlur(p, g, blurR, 2);
            for (int cj = 0; cj < g; cj++) {
                for (int ci = 0; ci < g; ci++) {
                    int c = cj * g + ci;
                    double gx = Grid.gradX(p, g, ci, cj, cb) * 1000, gz = Grid.gradZ(p, g, ci, cj, cb) * 1000;
                    double wu = -gx, wv = -gz;
                    double cos = water[c] ? seaCos : landCos, sin = water[c] ? seaSin : landSin;
                    double ru = wu * cos - wv * sin, rv = wu * sin + wv * cos;
                    double mag = Math.hypot(ru, rv);
                    if (mag > 1e-12) { du[c] = (float) (ru / mag); dv[c] = (float) (rv / mag); } else { du[c] = 1; dv[c] = 0; }
                    spd[c] = (float) Grid.clamp(mag / WIND_GRADIENT_FULL, 0, 1);
                }
            }
            double a = s.windCarriesHeat();
            for (int cj = 0; cj < g; cj++) {
                for (int ci = 0; ci < g; ci++) {
                    int c = cj * g + ci;
                    double d = 1500 * (0.4 + spd[c]) / cb;
                    double up = Grid.sample(tsl, g, ci - du[c] * d, cj - dv[c] * d);
                    tmp[c] = (float) ((1 - a) * tsl[c] + a * up);
                }
            }
            System.arraycopy(tmp, 0, tsl, 0, gc);
        }

        return new Air(tsl, sun, p, du, dv, spd, withRain ? rain(s, g, cb, hc, tsl, du, dv, water) : null);
    }

    /** Rain on the coarse grid (g cells of cb blocks a side) from its heights, sea-level temperature, wind direction and water. */
    private static float[] rain(GenSettings s, int g, double cb, float[] hc, float[] tsl, float[] du, float[] dv, boolean[] water) {
        final int gc = g * g;
        // 5. Rain (moisture transport), on a half-resolution grid: the halo makes the coarse grid ~4x larger and this
        // loop costs cells x grid width. Steps keep the same length in blocks, so the rates are unchanged.
        final int h2 = (g + 1) / 2, hc2n = h2 * h2;
        float[] hc2 = new float[hc2n], tsl2 = new float[hc2n], du2 = new float[hc2n], dv2 = new float[hc2n];
        boolean[] water2 = new boolean[hc2n];
        for (int cj = 0; cj < h2; cj++) {
            for (int ci = 0; ci < h2; ci++) {
                double sh = 0, st = 0, su = 0, sv = 0; int k = 0, w = 0;
                for (int dj = 0; dj < 2; dj++) for (int di = 0; di < 2; di++) {
                    int ii = Math.min(g - 1, 2 * ci + di), jj = Math.min(g - 1, 2 * cj + dj), c = jj * g + ii;
                    sh += hc[c]; st += tsl[c]; su += du[c]; sv += dv[c]; k++; if (water[c]) w++;
                }
                int c2 = cj * h2 + ci;
                hc2[c2] = (float) (sh / k); tsl2[c2] = (float) (st / k);
                double l = Math.hypot(su, sv);
                du2[c2] = (float) (l > 1e-9 ? su / l : 1); dv2[c2] = (float) (l > 1e-9 ? sv / l : 0);
                water2[c2] = w * 2 >= k;
            }
        }
        float[] moist = new float[hc2n], next = new float[hc2n], rain2 = new float[hc2n];
        java.util.Arrays.fill(moist, 0.75f);
        final double step = 0.75, stepBlocks = step * 2 * cb;
        int iters = (int) (1.15 * h2 / step) + 6;
        // Per cell what every step needs: where its air comes from (-1: from outside the grid), and the share of its water that
        // falls (over water: the moisture the air there tends to).
        int[] from = new int[hc2n];
        double[] fx = new double[hc2n], fz = new double[hc2n], rate = new double[hc2n], back = new double[hc2n];
        for (int c = 0; c < hc2n; c++) back[c] = LAND_RECHARGE * (1 - HOT_RECHARGE * Grid.smoothstep(0.45, 0.85, tsl2[c])) * (stepBlocks / 64);
        for (int cj = 0; cj < h2; cj++) for (int ci = 0; ci < h2; ci++) {
            int c = cj * h2 + ci;
            double px = ci - du2[c] * step, pz = cj - dv2[c] * step;
            if (px < 0 || pz < 0 || px > h2 - 1 || pz > h2 - 1) from[c] = -1;
            else {
                int i = Math.min((int) px, h2 - 2), j = Math.min((int) pz, h2 - 2);
                from[c] = j * h2 + i;
                fx[c] = px - i;
                fz[c] = pz - j;
            }
            if (water2[c]) rate[c] = 0.5 + 0.5 * Grid.clamp(tsl2[c], 0, 1);
            else rate[c] = Math.min(0.6, 0.014 * (stepBlocks / 64) + Math.max(0, hc2[c] - Grid.sample(hc2, h2, px, pz)) / stepBlocks * 0.9);
        }
        // Air comes from at most one row away, so a row whose three rows stood still in the last step stands still in this one,
        // and the older of the two arrays already holds it.
        boolean[] moved = new boolean[h2], moves = new boolean[h2];
        java.util.Arrays.fill(moved, true);
        for (int it = 1; it < iters; it++) {
            boolean any = false;
            for (int cj = 0; cj < h2; cj++) {
                moves[cj] = false;
                if (!moved[cj] && !moved[Math.max(0, cj - 1)] && !moved[Math.min(h2 - 1, cj + 1)]) continue;
                boolean row = false;
                for (int c = cj * h2, end = c + h2; c < end; c++) {
                    double mUp = from[c] < 0 ? 0.75 : Grid.between(moist, h2, from[c], fx[c], fz[c]), mNew;
                    if (water2[c]) mNew = mUp + 0.25 * (rate[c] - mUp);
                    else {
                        mNew = mUp - mUp * rate[c];
                        mNew += (1 - mNew) * back[c];
                    }
                    float v = (float) mNew;
                    row |= v != moist[c];
                    next[c] = v;
                }
                any |= moves[cj] = row;
            }
            float[] t = moist; moist = next; next = t;
            boolean[] b = moved; moved = moves; moves = b;
            if (!any) break;
        }
        for (int c = 0; c < hc2n; c++) {
            double mUp = from[c] < 0 ? 0.75 : Grid.between(moist, h2, from[c], fx[c], fz[c]);
            rain2[c] = (float) (mUp * (water2[c] ? 0.012 : rate[c]));
        }
        float[] rainC = new float[gc];
        for (int cj = 0; cj < g; cj++) for (int ci = 0; ci < g; ci++) rainC[cj * g + ci] = (float) Grid.sample(rain2, h2, (ci + 0.5) / 2 - 0.5, (cj + 0.5) / 2 - 0.5);
        Grid.boxBlur(rainC, g, 1, 1);
        for (int c = 0; c < gc; c++) rainC[c] = (float) (0.03 + RAIN_SCALE * Math.sqrt(Math.max(0, rainC[c]) * 3 * s.oceanHumidity()));
        return rainC;
    }
}
