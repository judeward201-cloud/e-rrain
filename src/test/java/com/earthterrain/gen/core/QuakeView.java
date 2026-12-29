package com.earthterrain.gen.core;

import com.earthterrain.quake.core.Faults;
import com.earthterrain.quake.core.Quake;
import com.earthterrain.quake.core.QuakeRate;
import com.earthterrain.quake.core.QuakeWatch;
import com.earthterrain.quake.core.Quakes;
import com.earthterrain.quake.core.Shaking;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Comparator;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Faults and earthquakes on a map (G4.2.1), and how often they are felt.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.QuakeView --args="map seed out.png half-size days" draws the land before erosion,
 * the faults by kind and all quakes of that many days, the strongest with the lines its shaking reaches.
 * --args="rates years seed ..." counts the same per setting, and times what the server does.
 * --args="often years seed ..." counts, on land by distance from the nearest fault, how often a player feels a quake.
 */
public final class QuakeView {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("often")) often(a);
        else if (a[0].equals("rates")) rates(a);
        else map(a);
    }

    /** Per setting: how often a player on land notices a quake in a year, over all places and beside faults; and what the server pays (G4.2.2). */
    private static void rates(String[] a) {
        int years = Integer.parseInt(a[1]);
        double[] from = {3, 5, 6, 8};
        for (QuakeRate rate : QuakeRate.values()) {
            if (rate == QuakeRate.NEVER || System.getProperty("rate") != null && !rate.name().equals(System.getProperty("rate"))) continue;
            double[][] n = new double[3][4];
            int[] places = new int[3];
            List<Integer> each = new java.util.ArrayList<>();
            for (int i = 2; i < a.length; i++) {
                WorldNoise wn = new WorldNoise(Long.parseLong(a[i]), GenSettings.DEFAULT);
                Quakes quakes = new Quakes(wn, rate.times);
                for (int z = -40_000; z <= 40_000; z += 8000) for (int x = -40_000; x <= 40_000; x += 8000) {
                    if (Terrain.ground(wn, GenSettings.DEFAULT, x, z, 0) <= 0) continue;
                    double d = quakes.faults.distance(x, z, 20_000);
                    int k = d <= 2000 ? 0 : d <= 8000 ? 1 : 2, felt = 0;
                    places[k]++;
                    for (Quake q : quakes.between(0, years * 96, x, z, 3)) {
                        felt++;
                        for (int t = 0; t < 4; t++) if (Shaking.at(q, x, z, 0) >= from[t]) n[k][t] += 1.0 / years;
                    }
                    each.add(felt);
                }
            }
            each.sort(null);
            int all = each.size();
            System.out.printf("%s: a year (96 days), firm rock, strength 3+, 5+, 6+, 8+; middle place feels %.1f%n", rate, each.get(all / 2) / (double) years);
            String[] names = {"fault within 2000", "2000 to 8000", "further"};
            double[] sum = new double[4];
            for (int k = 0; k < 3; k++) {
                int p = Math.max(1, places[k]);
                System.out.printf("  %-18s %3d places: %.2f  %.2f  %.2f  %.3f%n", names[k], places[k], n[k][0] / p, n[k][1] / p, n[k][2] / p, n[k][3] / p);
                for (int t = 0; t < 4; t++) sum[t] += n[k][t] / all;
            }
            System.out.printf("  %-18s %3d places: %.2f  %.2f  %.2f  %.3f%n", "all land", all, sum[0], sum[1], sum[2], sum[3]);
        }
        // Ten players far apart for 20 minutes: what the server thread does, and what the background does.
        Quakes quakes = new Quakes(new WorldNoise(42, GenSettings.DEFAULT), QuakeRate.OFTEN.times);
        long[] back = new long[3];
        QuakeWatch w = new QuakeWatch((f, t, p) -> {
            long t0 = System.nanoTime();
            List<Quake> got = quakes.near(f, t, p);
            long took = System.nanoTime() - t0;
            back[0]++; back[1] += took; back[2] = Math.max(back[2], took);
            return java.util.concurrent.CompletableFuture.completedFuture(got);
        });
        List<double[]> places = new java.util.ArrayList<>();
        for (int k = 0; k < 10; k++) places.add(new double[] {k * 9000 - 40_000, k * 5000 % 23_000});
        long t0 = System.nanoTime();
        int ticks = 24_000;
        for (int t = 0; t < ticks; t++) w.tick(100 + t / 24000.0, places);
        System.out.printf("10 players: server thread %.2f us a tick; background %d questions, first (longest) %.0f ms, others %.2f ms each%n",
                (System.nanoTime() - t0 - back[1]) / 1e3 / ticks, back[0], back[2] / 1e6, (back[1] - back[2]) / 1e6 / Math.max(1, back[0] - 1));
    }

    private static final Color[] KINDS = {new Color(0xD0201C), new Color(0xE07A1A), new Color(0xE8C800), new Color(0x2060E8)};

    private static void map(String[] a) throws Exception {
        WorldNoise wn = new WorldNoise(Long.parseLong(a[1]), GenSettings.DEFAULT);
        int half = Integer.parseInt(a[3]), px = 1000, days = Integer.parseInt(a[4]);
        double step = 2.0 * half / px;
        float[] h = new float[px * px];
        java.util.stream.IntStream.range(0, px).parallel().forEach(j -> {
            for (int i = 0; i < px; i++) h[j * px + i] = (float) Terrain.heightAt(wn, GenSettings.DEFAULT, (i + 0.5) * step - half, (j + 0.5) * step - half, 0);
        });
        BufferedImage img = new BufferedImage(px, px + 60, BufferedImage.TYPE_INT_RGB);
        for (int j = 0; j < px; j++) for (int i = 0; i < px; i++) {
            double v = h[j * px + i], shade = Grid.clamp(0.9 - 0.5 * (Grid.gradX(h, px, i, j, step) + Grid.gradZ(h, px, i, j, step)), 0.5, 1.15);
            int g = (int) Grid.clamp((v <= 0 ? 0 : 175 + 60 * Math.min(1, v / 900)) * shade, 0, 255);
            img.setRGB(i, j, v <= 0 ? 0xB4C8DC : g << 16 | g << 8 | (int) (g * 0.94));
        }
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Quakes quakes = new Quakes(wn, 1);
        int c0 = Math.floorDiv(-half, Faults.CELL), c1 = Math.floorDiv(half, Faults.CELL);
        for (int cz = c0; cz <= c1; cz++) for (int cx = c0; cx <= c1; cx++) for (Faults.Piece p : quakes.faults.in(cx, cz)) {
            g.setColor(KINDS[p.kind().ordinal()]);
            g.setStroke(new BasicStroke((float) (1 + 2 * p.speed())));
            g.drawLine(at(p.x0(), half, step), at(p.z0(), half, step), at(p.x1(), half, step), at(p.z1(), half, step));
        }
        List<Quake> all = quakes.between(0, days, 0, 0, 0).stream().filter(q -> Math.max(Math.abs(q.x()), Math.abs(q.z())) < half).toList();
        g.setStroke(new BasicStroke(1.2f));
        for (Quake q : all) {
            int r = (int) Math.round(1 + Math.pow(q.magnitude() - 2.5, 1.6) * 1.6), x = at(q.x(), half, step), z = at(q.z(), half, step);
            g.setColor(new Color(120, 0, 120, 90));
            g.fillOval(x - r, z - r, 2 * r, 2 * r);
            g.setColor(new Color(60, 0, 60));
            g.drawOval(x - r, z - r, 2 * r, 2 * r);
        }
        Quake top = all.stream().max(Comparator.comparingDouble(Quake::magnitude)).orElseThrow();
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        for (int s = 8; s >= 3; s--) {
            double reach = Shaking.reach(top.magnitude(), s);
            if (reach <= top.top()) continue;
            double r = Math.sqrt(reach * reach - top.top() * top.top()), hx = top.alongX() * top.length() / 2, hz = top.alongZ() * top.length() / 2;
            java.awt.geom.Path2D line = new java.awt.geom.Path2D.Double();
            double dir = Math.atan2(top.alongZ(), top.alongX());
            for (int k = 0; k <= 120; k++) {
                double b = dir - Math.PI / 2 + 2 * Math.PI * k / 120, side = k <= 60 ? 1 : -1;
                double x = (top.x() + side * hx + r * Math.cos(b) + half) / step, z = (top.z() + side * hz + r * Math.sin(b) + half) / step;
                if (k == 0) line.moveTo(x, z); else line.lineTo(x, z);
            }
            line.closePath();
            g.setColor(new Color(20, 20, 20));
            g.draw(line);
            g.drawString("" + s, at(top.x() + r * 0.7, half, step) + 3, at(top.z() - r * 0.7, half, step));
        }
        g.setColor(Color.WHITE);
        g.fillRect(0, px, px, 60);
        String[] names = {"one plate dives", "plates fold up", "plates slide past", "plates part"};
        for (int k = 0; k < 4; k++) {
            g.setColor(KINDS[k]);
            g.fillRect(12 + 165 * k, px + 12, 26, 6);
            g.setColor(Color.BLACK);
            g.drawString(names[k], 44 + 165 * k, px + 20);
        }
        g.drawString(String.format("Circles: all %d quakes of %d days. Lines: how strongly the biggest (magnitude %.1f) is felt. Map %d km wide, seed %s.",
                all.size(), days, top.magnitude(), 2 * half / 1000, a[1]), 12, px + 44);
        g.dispose();
        ImageIO.write(img, "png", new File(a[2]));
        System.out.printf("%d quakes in %d days; strongest %.1f at %.0f, %.0f on day %.1f (%s)%n", all.size(), days, top.magnitude(), top.x(), top.z(), top.day(), top.cause());
    }

    private static int at(double v, int half, double step) {
        return (int) Math.round((v + half) / step);
    }

    private static void often(String[] a) {
        double[] edge = {500, 2000, 4000, 8000, 1e9};
        int years = Integer.parseInt(a[1]);
        double[][] n = new double[edge.length][4];
        int[] places = new int[edge.length];
        for (int i = 2; i < a.length; i++) {
            WorldNoise wn = new WorldNoise(Long.parseLong(a[i]), GenSettings.DEFAULT);
            Quakes quakes = new Quakes(wn, 1);
            for (int z = -40_000; z <= 40_000; z += 8000) for (int x = -40_000; x <= 40_000; x += 8000) {
                if (Terrain.ground(wn, GenSettings.DEFAULT, x, z, 0) <= 0) continue;
                double d = quakes.faults.distance(x, z, 20_000);
                int k = 0;
                while (d > edge[k] && k < edge.length - 1) k++;
                places[k]++;
                for (Quake q : quakes.between(0, years * 96, x, z, 3)) {
                    double s = Shaking.at(q, x, z, 0);
                    for (int t = 0; t < 4; t++) if (s >= new double[] {3, 5, 6, 8}[t]) n[k][t] += 1.0 / years;
                }
            }
        }
        System.out.println("Times a year (96 days) on firm rock: felt (3+), strong (5+), rocks fall (6+), damage (8+)");
        for (int k = 0; k < edge.length; k++) {
            int p = Math.max(1, places[k]);
            System.out.printf("  fault within %.0f: %d places: %.2f  %.2f  %.2f  %.3f%n", edge[k], places[k], n[k][0] / p, n[k][1] / p, n[k][2] / p, n[k][3] / p);
        }
        long t0 = System.nanoTime();
        Quakes fresh = new Quakes(new WorldNoise(42, GenSettings.DEFAULT), 1);
        fresh.between(100, 100.01, 0, 0, 3);
        long t1 = System.nanoTime();
        for (int i = 0; i < 1000; i++) fresh.between(100 + i * 1e-3, 100 + (i + 1) * 1e-3, 0, 0, 3);
        System.out.printf("first question %.1f ms, later ones %.1f us each%n", (t1 - t0) / 1e6, (System.nanoTime() - t1) / 1e6);
    }
}
