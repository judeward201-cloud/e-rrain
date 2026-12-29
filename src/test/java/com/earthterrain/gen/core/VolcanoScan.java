package com.earthterrain.gen.core;

import java.util.Comparator;
import java.util.List;

/**
 * Lists the volcanoes of a square around 0,0 (G4.1.1.1), and how the largest look after erosion.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.VolcanoScan --args="half-size-in-blocks show seed ..."
 * --args="sea half-size seed ..." lists the volcanoes on the sea floor (G4.1.1.2) by their ground before erosion.
 * --args="across seed x,z ..." prints the worn ground (block Y) west to east through a point, every 64 blocks.
 * --args="list half-size seed ..." prints every volcano in full, to compare two versions.
 * --args="hot half-size seed ..." lists the hotspot volcanoes on land (G4.1.1.4), counts their lines and what they do to the coast.
 * --args="draw seed x,z size out.png" draws the worn land from the south, heights doubled: above without hotspots under land, below with them.
 * --args="time seed rx,rz ..." compares how long regions and their plan tiles take without and with volcanoes.
 */
public final class VolcanoScan {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("time")) { time(a); return; }
        if (a[0].equals("list")) {
            double half = Double.parseDouble(a[1]);
            for (int i = 2; i < a.length; i++) for (Volcanoes.Volcano v : new WorldNoise(Long.parseLong(a[i]), GenSettings.DEFAULT).volcanoes.in(-half, -half, half, half)) System.out.println(a[i] + " " + v);
            return;
        }
        if (a[0].equals("draw")) { draw(a); return; }
        if (a[0].equals("hot")) { hot(a); return; }
        if (a[0].equals("sea")) { sea(a); return; }
        if (a[0].equals("across")) { across(a); return; }
        double half = Double.parseDouble(a[0]);
        int show = Integer.parseInt(a[1]);
        for (int i = 2; i < a.length; i++) {
            WorldNoise wn = new WorldNoise(Long.parseLong(a[i]), GenSettings.DEFAULT);
            int land = 0, all = 0;
            for (double z = -half; z < half; z += 1024) for (double x = -half; x < half; x += 1024) {
                all++;
                if (Terrain.ground(wn, GenSettings.DEFAULT, x, z, 0) > 0) land++;
            }
            List<Volcanoes.Volcano> vs = wn.volcanoes.in(-half, -half, half, half).stream().filter(v -> !v.sea()).toList();
            double km2 = 4 * half * half / 1e6 * land / all;
            System.out.printf("seed %s: %d volcanoes on %.0f km2 of land (one per %.0f): %d on arcs, %d on rifts; %d shields%n", a[i], vs.size(), km2, km2 / Math.max(1, vs.size()),
                    vs.stream().filter(v -> !v.rift()).count(), vs.stream().filter(Volcanoes.Volcano::rift).count(), vs.stream().filter(Volcanoes.Volcano::shield).count());
            vs.stream().sorted(Comparator.comparingDouble(v -> Math.hypot(v.x(), v.z()))).limit(show).forEach(v -> {
                double[] p = RangeField.beltCoords(wn, v.x(), v.z());
                int rx = Math.floorDiv((int) v.x(), 8192), rz = Math.floorDiv((int) v.z(), 8192);
                RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, rx, rz);
                double top = -999, floor = 9999;
                for (int c = 0; c < m.height.length; c++) {
                    double r = Math.hypot((m.globalI(c) + 0.5) * m.cellSize - v.x(), (m.globalJ(c) + 0.5) * m.cellSize - v.z());
                    if (r < v.crater() * 1.6) top = Math.max(top, m.height[c]);
                    if (r < v.crater() * 0.5) floor = Math.min(floor, m.height[c]);
                }
                System.out.printf("  %.0f, %.0f %s %s age %.2f, radius %.0f, height %.0f on ground %.0f, crater %.0f wide %.0f deep; worn: top %.0f, crater floor %.0f; %.1f km from the border%n",
                        v.x(), v.z(), v.rift() ? "rift" : "arc", v.shield() ? "shield" : "steep", v.age(), v.radius(), v.height(), v.base(), 2 * v.crater(), v.depth(), top, floor, wn.plates.borderDistance(p[0], p[1]) * 8.192);
            });
        }
    }

    private static void draw(String[] a) throws Exception {
        long seed = Long.parseLong(a[1]);
        String[] q = a[2].split(",");
        int size = Integer.parseInt(a[3]), x0 = Integer.parseInt(q[0]) - size / 2, z0 = Integer.parseInt(q[1]) - size / 2;
        int w = 1100, d = 1100, tall = 640;
        var img = new java.awt.image.BufferedImage(w, 2 * tall, java.awt.image.BufferedImage.TYPE_INT_RGB);
        double px = size / (double) w;
        for (int on = 0; on < 2; on++) {
            Volcanoes.LAND_HOTSPOTS = on == 1;
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            java.util.Map<Long, RegionMaps> known = new java.util.HashMap<>();
            float[][] h = new float[d + 1][w + 1];
            int[][] water = new int[d + 1][w + 1];
            for (int j = 0; j <= d; j++) for (int i = 0; i <= w; i++) {
                double x = x0 + i * px, z = z0 + j * px;
                int rx = Math.floorDiv((int) x, 8192), rz = Math.floorDiv((int) z, 8192);
                RegionMaps m = known.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, k -> RegionPipeline.generate(wn, GenSettings.DEFAULT, rx, rz));
                double u = x / m.cellSize - 0.5, v = z / m.cellSize - 0.5;
                int ci = (int) Math.floor(u), cj = (int) Math.floor(v), c = m.index(ci, cj);
                double fx = u - ci, fz = v - cj;
                h[j][i] = (float) Grid.lerp(Grid.lerp(m.height[c], m.height[c + 1], fx), Grid.lerp(m.height[c + m.n], m.height[c + m.n + 1], fx), fz);
                if (h[j][i] <= 0 || m.isLake(c)) water[j][i] = 1;
                else if (m.river[c] != 0) water[j][i] = 2;
            }
            for (int i = 0; i < w; i++) {
                int top = tall;
                for (int j = d - 1; j >= 1 && top > 0; j--) {
                    double y = Math.max(0, h[j][i]) * 2 / px, sy = 80 + j * 0.48 + 30 - y * 0.88;
                    int from = Math.max(0, (int) sy);
                    if (from >= top) continue;
                    double light = Grid.clamp(1 + ((h[j][i] - h[j][Math.max(0, i - 1)]) + (h[j][i] - h[j - 1][i])) / px * 1.6, 0.35, 1.5), t = Grid.clamp(h[j][i] / 700, 0, 1);
                    int r = (int) Math.min(255, (105 + 130 * t) * light), g = (int) Math.min(255, (145 + 60 * t) * light), b = (int) Math.min(255, (80 + 110 * t) * light);
                    int rgb = water[j][i] == 1 ? 0x2F6FB0 : water[j][i] == 2 ? 0x3F86C8 : r << 16 | g << 8 | b;
                    for (int y1 = from; y1 < top; y1++) img.setRGB(i, on * tall + y1, rgb);
                    top = from;
                }
                for (int y1 = 0; y1 < top; y1++) img.setRGB(i, on * tall + y1, 0xDCE8F2);
            }
        }
        Volcanoes.LAND_HOTSPOTS = true;
        javax.imageio.ImageIO.write(img, "png", new java.io.File(a[4]));
    }

    private static void hot(String[] a) {
        double half = Double.parseDouble(a[1]);
        for (int i = 2; i < a.length; i++) {
            WorldNoise wn = new WorldNoise(Long.parseLong(a[i]), GenSettings.DEFAULT);
            int land = 0, all = 0, lines = 0, k = 0;
            for (double z = -half; z < half; z += 4096) for (double x = -half; x < half; x += 4096) {
                all++;
                if (Terrain.ground(wn, GenSettings.DEFAULT, x, z, 0) > 0) land++;
            }
            List<Volcanoes.Volcano> vs = wn.volcanoes.in(-half, -half, half, half).stream().filter(v -> !v.sea() && v.source() == Volcanoes.Source.HOTSPOT).toList();
            StringBuilder b = new StringBuilder();
            for (int from = 0, to = 1; from < vs.size(); to++) if (to == vs.size() || Math.hypot(vs.get(to).x() - vs.get(to - 1).x(), vs.get(to).z() - vs.get(to - 1).z()) > 30000) {
                long t = System.nanoTime();
                double shut = wn.volcanoes.dammed(vs.subList(from, to).toArray(new Volcanoes.Volcano[0]));
                b.append(String.format("  line from %.0f, %.0f shuts in %.1f km2 (%.0f ms)%n", vs.get(from).x(), vs.get(from).z(), shut, (System.nanoTime() - t) / 1e6));
                from = to;
            }
            Volcanoes.Volcano last = null;
            for (Volcanoes.Volcano v : vs) {
                if (last == null || v.age() < last.age() || Math.hypot(v.x() - last.x(), v.z() - last.z()) > 30000) { lines++; b.append(String.format("  line, %.0f km from 0,0%n", Math.hypot(v.x(), v.z()) / 1000)); }
                last = v;
                int coast = 0;
                Volcanoes.LAND_HOTSPOTS = false;
                WorldNoise without = new WorldNoise(Long.parseLong(a[i]), GenSettings.DEFAULT);
                java.util.BitSet sea = new java.util.BitSet();
                int at = 0;
                for (double z = -2.5 * v.radius(); z < 2.5 * v.radius(); z += 100) for (double x = -2.5 * v.radius(); x < 2.5 * v.radius(); x += 100)
                    sea.set(at++, Terrain.heightAt(without, GenSettings.DEFAULT, v.x() + x, v.z() + z, 0) <= 0);
                Volcanoes.LAND_HOTSPOTS = true;
                at = 0;
                double most = 0;
                for (double z = -2.5 * v.radius(); z < 2.5 * v.radius(); z += 100) for (double x = -2.5 * v.radius(); x < 2.5 * v.radius(); x += 100) {
                    double g = Terrain.ground(wn, GenSettings.DEFAULT, v.x() + x, v.z() + z, 0), h = Terrain.heightAt(wn, GenSettings.DEFAULT, v.x() + x, v.z() + z, 0);
                    if (sea.get(at++) && h > 0) coast++;
                    if (Math.hypot(x, z) < v.radius()) most = Math.max(most, g);
                }
                double[] p = RangeField.beltCoords(wn, v.x(), v.z());
                b.append(String.format("    %.0f, %.0f %s age %.2f radius %.0f height %.0f on %.0f (ground up to %.0f), %.1f km from a border, sea filled %.2f km2%n", v.x(), v.z(), v.shield() ? "shield" : "steep",
                        v.age(), v.radius(), v.height(), v.base(), most, wn.plates.borderDistance(p[0], p[1]) * 8.192, coast * 0.01));
            }
            double km2 = 4 * half * half / 1e6 * land / all;
            System.out.printf("seed %s: %d lines, %d volcanoes on %.0f km2 of land, one line per %.0f km2%n%s", a[i], lines, vs.size(), km2, km2 / Math.max(1, lines), b);
        }
    }

    private static void across(String[] a) {
        WorldNoise wn = new WorldNoise(Long.parseLong(a[1]), GenSettings.DEFAULT);
        for (int i = 2; i < a.length; i++) {
            String[] q = a[i].split(",");
            int x = Integer.parseInt(q[0]), z = Integer.parseInt(q[1]);
            RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, Math.floorDiv(x, 8192), Math.floorDiv(z, 8192));
            StringBuilder b = new StringBuilder(a[i] + ":");
            for (int d = -704; d <= 704; d += 64) b.append(' ').append(Math.round(63 + m.height[m.index(Math.floorDiv(x + d, m.cellSize), Math.floorDiv(z, m.cellSize))]));
            System.out.println(b);
        }
    }

    private static void sea(String[] a) {
        double half = Double.parseDouble(a[1]);
        for (int i = 2; i < a.length; i++) {
            WorldNoise wn = new WorldNoise(Long.parseLong(a[i]), GenSettings.DEFAULT);
            int sea = 0, all = 0;
            for (double z = -half; z < half; z += 1024) for (double x = -half; x < half; x += 1024) {
                all++;
                if (Terrain.ground(wn, GenSettings.DEFAULT, x, z, 0) <= 0) sea++;
            }
            List<Volcanoes.Volcano> vs = wn.volcanoes.in(-half, -half, half, half).stream().filter(Volcanoes.Volcano::sea).toList();
            StringBuilder list = new StringBuilder();
            int islands = 0, flat = 0, craters = 0;
            for (Volcanoes.Volcano v : vs) {
                double top = -999, area = 0, step = 40;
                for (double z = -v.radius(); z <= v.radius(); z += step) for (double x = -v.radius(); x <= v.radius(); x += step) {
                    double h = Terrain.heightAt(wn, GenSettings.DEFAULT, v.x() + x, v.z() + z, 0);
                    if (Math.hypot(x, z) < 1.6 * v.crater()) top = Math.max(top, h);
                    if (h > 0 && Terrain.ground(wn, GenSettings.DEFAULT, v.x() + x, v.z() + z, 0) <= 0) area += step * step / 1e6;
                }
                if (area > 0) islands++;
                else if (v.flat()) flat++;
                else craters++;
                list.append(String.format("  %.0f, %.0f %s %s%s age %.2f radius %.0f height %.0f on %.0f crater %.0f/%.0f: top %.0f, island %.2f km2%n", v.x(), v.z(), v.source(),
                        v.shield() ? "shield" : "steep", v.flat() ? " flat" : "", v.age(), v.radius(), v.height(), v.base(), 2 * v.crater(), v.depth(), top, area));
            }
            double km2 = 4 * half * half / 1e6 * sea / all;
            System.out.printf("seed %s: %d sea volcanoes on %.0f km2 of sea: %d arc, %d rift, %d hotspot; %d islands, %d flat-topped, %d with a crater under water%n%s", a[i], vs.size(), km2,
                    vs.stream().filter(v -> v.source() == Volcanoes.Source.ARC).count(), vs.stream().filter(Volcanoes.Volcano::rift).count(),
                    vs.stream().filter(v -> v.source() == Volcanoes.Source.HOTSPOT).count(), islands, flat, craters, list);
        }
    }

    /** CPU time of this thread, the best of two runs each, so other work on the PC counts little. */
    private static void time(String[] a) {
        var clock = java.lang.management.ManagementFactory.getThreadMXBean();
        long seed = Long.parseLong(a[1]);
        for (int i = 2; i < a.length; i++) {
            String[] q = a[i].split(",");
            int rx = Integer.parseInt(q[0]), rz = Integer.parseInt(q[1]);
            double[] region = {1e9, 1e9}, first = {1e9, 1e9};
            for (int run = 0; run < 4; run++) {
                Volcanoes.ENABLED = run % 2 == 1;
                WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
                long t = clock.getCurrentThreadCpuTime();
                RegionPipeline.generate(wn, GenSettings.DEFAULT, rx, rz);
                long u = clock.getCurrentThreadCpuTime();
                RegionPipeline.generate(wn, GenSettings.DEFAULT, rx, rz);
                long w = clock.getCurrentThreadCpuTime();
                first[run % 2] = Math.min(first[run % 2], (u - t) / 1e6);
                region[run % 2] = Math.min(region[run % 2], (w - u) / 1e6);
            }
            System.out.printf("region %s: %.0f -> %.0f ms CPU; with its plan tiles %.0f -> %.0f%n", a[i], region[0], region[1], first[0], first[1]);
        }
        Volcanoes.ENABLED = true;
    }
}
