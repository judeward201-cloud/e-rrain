package com.earthterrain.gen.core;

import java.util.Comparator;
import java.util.List;

/**
 * Lists the volcanoes of a square around 0,0 (G4.1.1.1), and how the largest look after erosion.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.VolcanoScan --args="half-size-in-blocks show seed ..."
 * --args="sea half-size seed ..." lists the volcanoes on the sea floor (G4.1.1.2) by their ground before erosion.
 * --args="across seed x,z ..." prints the worn ground (block Y) west to east through a point, every 64 blocks.
 * --args="time seed rx,rz ..." compares how long regions and their plan tiles take without and with volcanoes.
 */
public final class VolcanoScan {
    public static void main(String[] a) {
        if (a[0].equals("time")) { time(a); return; }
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
