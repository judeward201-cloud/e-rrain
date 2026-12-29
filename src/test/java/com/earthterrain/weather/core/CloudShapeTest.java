package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CloudShapeTest {
    private static CloudShape.Weather weather(double cover, double rain, double instab) {
        CloudShape.Weather w = new CloudShape.Weather();
        w.cover = cover; w.rain = rain; w.instab = instab; w.base = 400;
        return w;
    }

    /** {share of columns with cloud, highest top, mean underside brightness}. */
    private static double[] survey(CloudShape.Weather w) {
        CloudShape.Column c = new CloudShape.Column();
        int cloudy = 0, n = 0, high = 0;
        double under = 0;
        for (int z = 0; z < 8000; z += 40) for (int x = 0; x < 8000; x += 40) {
            CloudShape.column(x, z, w, c);
            n++;
            if (c.top > c.bottom) { cloudy++; under += c.under; }
            high = Math.max(high, Math.max(c.top, c.anvilTop));
        }
        return new double[] {cloudy / (double) n, high, under / Math.max(1, cloudy)};
    }

    @Test
    void coverDecidesHowMuchSkyIsCloud() {
        assertEquals(0, survey(weather(0.03, 0, 0))[0]);
        for (double cover : new double[] {0.2, 0.4, 0.6, 0.8}) assertEquals(cover, survey(weather(cover, 0, 2))[0], 0.1, "cover " + cover);
        assertEquals(1, survey(weather(1, 0, 2))[0]);
    }

    @Test
    void stormsAreTallAndDark() {
        double[] fair = survey(weather(0.4, 0, 3)), rain = survey(weather(1, 0.6, 1)), storm = survey(weather(1, 1.2, 14));
        assertTrue(fair[1] < 400 + 200, "fair cumulus stays low: " + fair[1]);
        assertTrue(rain[1] > 400 + 60 && rain[1] < 400 + 260, "rain cloud: " + rain[1]);
        assertTrue(storm[1] > 400 + 800, "storm tower: " + storm[1]);
        assertTrue(fair[2] > rain[2] && rain[2] > storm[2] && storm[2] > 0.1, "undersides darken: " + fair[2] + " " + rain[2] + " " + storm[2]);
    }

    @Test
    void weatherChangesAreGradual() {
        // A small change of cover only touches a small share of the columns, so clouds don't flicker between updates.
        CloudShape.Column a = new CloudShape.Column(), b = new CloudShape.Column();
        int changed = 0, n = 0;
        for (int z = 0; z < 4000; z += 40) for (int x = 0; x < 4000; x += 40) {
            CloudShape.column(x, z, weather(0.5, 0, 2), a);
            CloudShape.column(x, z, weather(0.52, 0, 2), b);
            if (a.empty() != b.empty()) changed++;
            n++;
        }
        assertTrue(changed < n * 0.05, changed + " of " + n);
    }

    private static CloudField field(double cover, double rain, double instab) {
        int c = CloudField.SIZE * CloudField.SIZE;
        byte[] cv = new byte[c], ra = new byte[c], in = new byte[c], ba = new byte[c];
        Arrays.fill(cv, (byte) Math.round(cover * 255));
        Arrays.fill(ra, (byte) Math.round(rain / 2 * 255));
        Arrays.fill(in, (byte) Math.round(instab / 20 * 255));
        Arrays.fill(ba, (byte) 50);
        int o = -CloudField.SIZE / 2 * CloudField.STEP;
        return new CloudField(o, o, 0, 0, cv, ra, in, ba);
    }

    /** Vertices of a mesh that stands still: {x, y, z, shade}. */
    private static List<float[]> mesh(CloudField f, int finest) {
        List<float[]> v = new ArrayList<>();
        CloudMesher.State s = new CloudMesher.State(f, 0, 0, 0, 0);
        new CloudMesher().build(s, s, finest, 4096, (x, y, z, shade, oldY, oldShade, toX, toZ, change) -> {
            assertEquals(y, oldY);
            assertEquals(CloudMesher.STEADY, change);
            v.add(new float[] {x, y, z, shade});
        });
        return v;
    }

    /** Lowest underside and highest top over 16-block cells of pattern space, as drawn at {@code morph}; 0 is clear. */
    private static float[] drawn(CloudMesher.State from, CloudMesher.State to, float morph) {
        int n = 160;
        float[] map = new float[2 * n * n];
        Arrays.fill(map, Float.NaN);
        List<float[]> v = new ArrayList<>();
        new CloudMesher().build(from, to, 16, 4096, (x, y, z, s, oldY, oldShade, toX, toZ, change) -> {
            float in = change == CloudMesher.STEADY ? 0 : change == CloudMesher.GROWS ? 1 - morph : morph;
            v.add(new float[] {to.x() + x + toX * in, oldY + (y - oldY) * morph, to.z() + z + toZ * in});
        });
        for (int q = 0; q < v.size(); q += 4) {
            float[] a = v.get(q), c = v.get(q + 2);
            if (a[1] != c[1] || a[0] == c[0] || a[2] == c[2]) continue; // a side, or a column that isn't there
            float x0 = Math.min(a[0], c[0]), x1 = Math.max(a[0], c[0]), z0 = Math.min(a[2], c[2]), z1 = Math.max(a[2], c[2]);
            for (int j = Math.max(0, (int) Math.ceil(z0 / 16 - 0.5) + n / 2); j < n && (j - n / 2 + 0.5) * 16 < z1; j++)
                for (int i = Math.max(0, (int) Math.ceil(x0 / 16 - 0.5) + n / 2); i < n && (i - n / 2 + 0.5) * 16 < x1; i++) {
                    int k = 2 * (j * n + i);
                    map[k] = Float.isNaN(map[k]) ? a[1] : Math.min(map[k], a[1]);
                    map[k + 1] = Float.isNaN(map[k + 1]) ? a[1] : Math.max(map[k + 1], a[1]);
                }
        }
        return map;
    }

    @Test
    void nothingJumpsWhenTheNextMeshTakesOver() {
        // Weather that differs from place to place, wind carrying the clouds across it, and a player flying at 60 blocks/s.
        CloudField f = field(0.5, 0.2, 6);
        for (int k = 0; k < f.cover.length; k++) f.cover[k] = (byte) (int) (127 + 110 * Math.sin(k * 0.4) * Math.cos(k / 41 * 0.5));
        CloudMesher.State[] s = new CloudMesher.State[4];
        for (int k = 0; k < s.length; k++) s[k] = new CloudMesher.State(f, k * 128, k * -64, k * 26, k * 10);
        int changing = 0;
        for (int k = 1; k + 1 < s.length; k++) {
            assertArrayEquals(drawn(s[k - 1], s[k], 1), drawn(s[k], s[k + 1], 0), "mesh " + k);
            changing += Arrays.equals(drawn(s[k], s[k + 1], 0), drawn(s[k], s[k + 1], 1)) ? 0 : 1;
        }
        assertEquals(2, changing, "the clouds do change");
    }

    @Test
    void walkingDoesNotChangeNearClouds() {
        CloudField f = field(0.5, 0, 4);
        CloudMesher.State a = new CloudMesher.State(f, 0, 0, 0, 0), b = new CloudMesher.State(f, 64, 0, 0, 0);
        float[] one = drawn(a, a, 1), two = drawn(a, b, 1);
        for (int j = 80 - 40; j < 80 + 40; j++) assertArrayEquals(Arrays.copyOfRange(one, 2 * (j * 160 + 40), 2 * (j * 160 + 120)),
                Arrays.copyOfRange(two, 2 * (j * 160 + 40), 2 * (j * 160 + 120)));
    }

    @Test
    void deckFollowsTheWeatherWithoutJumps() {
        CloudBase base = new CloudBase();
        CloudField f = field(0.5, 0, 4), up = field(0.5, 0, 4);
        base.follow(f, 0);
        assertEquals(400, base.at(10, 10), 0.01);
        Arrays.fill(up.base, (byte) 60);
        base.follow(up, 1 / 60.0);
        assertTrue(base.at(10, 10) > 400 && base.at(10, 10) < 401);
        for (int k = 0; k < 60 * 30; k++) base.follow(up, 1 / 60.0);
        assertEquals(480, base.at(10, 10), 1);
        // The map moved along with the player: the same place keeps its height.
        for (int k = 0; k < up.base.length; k++) up.base[k] = (byte) (40 + k % 41);
        base.reset();
        base.follow(up, 0);
        double before = base.at(700, 300);
        CloudField moved = new CloudField(up.originX + 256, up.originZ, 0, 0, up.cover, up.rain, up.instab, up.base);
        base.follow(moved, 0);
        assertEquals(before, base.at(700, 300), 1e-3);
        // Between two patches there is no step.
        assertEquals(base.patchAt(63.999, 20, 5, 5, 64), base.patchAt(64, 20, 5, 5, 64), 1e-2);
    }

    @Test
    void fieldInterpolatesAndClamps() {
        CloudField f = field(0.5, 1, 10);
        f.cover[CloudField.SIZE * 20 + 21] = (byte) 255;
        CloudShape.Weather w = new CloudShape.Weather();
        f.at(f.originX + 20.5 * 256, f.originZ + 20 * 256, w);
        assertEquals(0.75, w.cover, 0.01);
        assertEquals(1, w.rain, 0.01);
        assertEquals(400, w.base, 0.01);
        f.at(1e7, -1e7, w);
        assertEquals(0.5, w.cover, 0.01);
    }

    @Test
    void cloudsHangWithinSightOfTheGround() {
        assertTrue(CloudField.clearance(100) < 180 && CloudField.clearance(100) > 120);
        assertTrue(CloudField.clearance(1200) > CloudField.clearance(300) + 80);
        assertTrue(CloudField.clearance(5000) <= 390);
    }

    @Test
    void meshCoversTheSkyOnceAndStaysSmall() {
        assertEquals(0, mesh(field(0, 0, 0), 16).size());
        // Overcast: the undersides tile the whole square once, with no hole between the rings; each one only reaches
        // OVERLAP past its edges, so T-junctions don't crack (G2.3.1.5).
        double area = 0, grown = 0;
        List<float[]> v = mesh(field(1, 0, 0), 16);
        for (int q = 0; q < v.size(); q += 4) {
            float[] a = v.get(q), b = v.get(q + 1), c = v.get(q + 2);
            if (a[1] == c[1] && b[0] > a[0] && c[2] > a[2]) {
                double w = b[0] - a[0], h = c[2] - a[2], e = 2 * CloudMesher.OVERLAP;
                area += (w - e) * (h - e);
                grown += w * h;
            }
        }
        assertEquals(8192.0 * 8192, area, 1);
        assertTrue(grown < 8192.0 * 8192 * 1.01, "overlap stays small");
        for (double[] w : new double[][] {{0.5, 0, 4}, {0.9, 0.5, 4}, {1, 1.2, 14}}) {
            int quads = mesh(field(w[0], w[1], w[2]), 16).size() / 4;
            assertTrue(quads > 1000 && quads < 140_000, "quads " + quads);
        }
    }

    @Test
    void ringBordersHaveNoCrack() {
        // Points just either side of every face edge along a line through all rings, under an overcast deck: each lies
        // strictly inside an underside, not on its edge, so no pixel can fall between two faces.
        List<float[]> v = mesh(field(1, 0, 0), 16);
        List<float[]> under = new ArrayList<>();
        for (int q = 0; q < v.size(); q += 4) {
            float[] a = v.get(q), c = v.get(q + 2);
            if (a[1] == c[1] && v.get(q + 1)[0] > a[0] && c[2] > a[2]) under.add(new float[] {a[0], a[2], c[0], c[2]});
        }
        float m = CloudMesher.OVERLAP / 2;
        for (int x = -4096 + 64; x < 4096 - 64; x += 16) for (float z : new float[] {0, 768, 1536, 3072}) {
            float px = x, pz = z;
            boolean inside = under.stream().anyMatch(r -> r[0] < px - m && px + m < r[2] && r[1] < pz - m && pz + m < r[3]);
            assertTrue(inside, "crack at " + x + ", " + z);
        }
    }

    @Test
    void facesPointOutwards() {
        CloudMesher.State s = new CloudMesher.State(field(0.4, 0, 4), 0, 0, 0, 0);
        List<float[]> v = new ArrayList<>();
        new CloudMesher().build(s, s, 32, 4096, (x, y, z, shade, oldY, oldShade, toX, toZ, change) -> v.add(new float[] {x, y, z, toX, toZ}));
        int up = 0, down = 0;
        for (int q = 0; q < v.size(); q += 4) {
            float[] a = v.get(q), b = v.get(q + 1), d = v.get(q + 3);
            double nx = (b[1] - a[1]) * (double) (d[2] - a[2]) - (b[2] - a[2]) * (double) (d[1] - a[1]);
            double ny = (b[2] - a[2]) * (double) (d[0] - a[0]) - (b[0] - a[0]) * (double) (d[2] - a[2]);
            double nz = (b[0] - a[0]) * (double) (d[1] - a[1]) - (b[1] - a[1]) * (double) (d[0] - a[0]);
            if (ny > 0) up++;
            else if (ny < 0) down++;
            else assertTrue(nx * a[3] + nz * a[4] < 0, "a side faces its own column");
        }
        assertTrue(up > 100 && down > 100);
    }
}
