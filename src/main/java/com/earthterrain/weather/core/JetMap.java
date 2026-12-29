package com.earthterrain.weather.core;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.Terrain;
import com.earthterrain.gen.core.WorldNoise;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/**
 * Headless jet stream maps for a seed at the four seasons (spec "Jet stream", Debug):
 * gradlew runWeatherTool --args="--jet 1 --seed 42 [--x 0 --z 0 --size 64000] --out maps/jet".
 */
public final class JetMap {
    private JetMap() {}

    /** The maps show the middle of each season. */
    public static final String[] SEASONS = {"spring", "summer", "autumn", "winter"};

    public static void write(long seed, double cx, double cz, double size, double yearDays, File out) throws IOException {
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(seed, s);
        JetStream jet = JetStream.of(wn, s);
        int w = 512, st = 2, m = w / st;
        double px = size / w, x0 = cx - size / 2, z0 = cz - size / 2;
        boolean[] water = new boolean[m * m];
        for (int j = 0; j < m; j++)
            for (int i = 0; i < m; i++)
                water[j * m + i] = Terrain.heightAt(wn, s, x0 + (i * st + 0.5) * px, z0 + (j * st + 0.5) * px, 0) <= 0;
        for (int q = 0; q < 4; q++) {
            double day = (q + 0.5) * yearDays / 4;
            BufferedImage img = new BufferedImage(w, w, BufferedImage.TYPE_INT_RGB);
            JetStream.Sample[] sm = new JetStream.Sample[m * m];
            int strong = 0;
            double maxSpeed = 0;
            for (int j = 0; j < m; j++) {
                for (int i = 0; i < m; i++) {
                    JetStream.Sample sa = jet.sample(x0 + (i * st + 0.5) * px, z0 + (j * st + 0.5) * px, day, yearDays);
                    sm[j * m + i] = sa;
                    if (sa.speed > 1) strong++;
                    maxSpeed = Math.max(maxSpeed, sa.speed);
                }
            }
            for (int y = 0; y < w; y++) {
                for (int x = 0; x < w; x++) {
                    int c = (y / st) * m + x / st;
                    img.setRGB(x, y, WeatherMapExport.jetColor(water[c], sm[c].speed, sm[c].distance, px * st));
                }
            }
            for (int j = 8; j < m; j += 16) {
                for (int i = 8; i < m; i += 16) {
                    JetStream.Sample sa = sm[j * m + i];
                    if (sa.speed > 0.5) WeatherMapExport.arrow(img, i * st, j * st, sa.u / sa.speed, sa.v / sa.speed, 0x101010);
                }
            }
            File f = new File(out, String.format("jet_%d_%s.png", seed, SEASONS[q]));
            f.getAbsoluteFile().getParentFile().mkdirs();
            ImageIO.write(img, "png", f);
            System.out.printf("%s (day %.0f): threshold %.2f, jet over 10 m/s on %d%% of the map, max %.0f m/s -> %s%n",
                    SEASONS[q], day, JetStream.threshold(day, yearDays), 100 * strong / (m * m), maxSpeed * 10, f.getPath());
        }
    }
}
