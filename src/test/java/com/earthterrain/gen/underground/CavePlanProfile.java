package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.RiverScan;
import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.*;

/**
 * What planning a cell's underground river costs, and where (G1.6.5.1, G5.2.8): --args="seed r [regions dir]". Prints mean, median, 95% and worst time of a
 * cell (wall and processor time, best of 3), the slowest cells, the share of the time per line of {@link CaveRivers} and per method, for all cells and for the
 * slowest 5%, and one number over every field of all rivers: the same number means the same rivers.
 */
public final class CavePlanProfile {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int r = Integer.parseInt(a[1]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of(a.length > 2 ? a[2] : "build/slopeview-" + seed));
        List<int[]> cells = new ArrayList<>();
        for (int z = -r; z < r; z++) for (int x = -r; x < r; x++) if (CaveRivers.tries(seed, x * CaveRivers.CELL, z * CaveRivers.CELL)) cells.add(new int[]{x, z});
        CaveRivers first = new CaveRivers(src);
        cells.parallelStream().forEach(c -> first.at(c[0], c[1])); // loads the regions, warms up
        long sum = 0, count = 0, fed = 0;
        for (int[] c : cells) {
            CaveRiver v = first.at(c[0], c[1]);
            sum = 31 * sum + (v == null ? 0 : print(v, 0));
            if (v != null) { count++; if (v.feed != null) fed++; }
        }
        List<Map<String, Integer>> lines = new ArrayList<>(), methods = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) { lines.add(new HashMap<>()); methods.add(new HashMap<>()); }
        int[] now = {-1};
        Thread me = Thread.currentThread();
        boolean[] stop = {false};
        int[] n = new int[cells.size()];
        Thread t = new Thread(() -> {
            while (!stop[0]) {
                int cell = now[0];
                StackTraceElement[] st = me.getStackTrace();
                if (cell < 0 || cell != now[0]) { Thread.onSpinWait(); continue; }
                Set<String> seen = new HashSet<>();
                for (StackTraceElement e : st) {
                    if (!e.getClassName().startsWith("com.earthterrain") || e.getClassName().contains("Profile")) continue;
                    if (e.getClassName().contains("CaveRivers$Planner") && seen.add("L" + e.getLineNumber())) lines.get(cell).merge(e.getMethodName() + ":" + e.getLineNumber(), 1, Integer::sum);
                    String m = e.getClassName().replaceAll(".*\\.", "") + "." + e.getMethodName();
                    if (seen.add(m)) methods.get(cell).merge(m, 1, Integer::sum);
                }
                n[cell]++;
                try { Thread.sleep(2); } catch (InterruptedException e) { return; }
            }
        });
        t.setDaemon(true);
        t.start();
        var cpu = java.lang.management.ManagementFactory.getThreadMXBean();
        double[] wall = new double[cells.size()], busy = new double[cells.size()];
        Arrays.fill(wall, 1e9);
        Arrays.fill(busy, 1e9);
        for (int round = 0; round < 3; round++) {
            CaveRivers again = new CaveRivers(src);
            for (int i = 0; i < cells.size(); i++) {
                now[0] = i;
                long c0 = cpu.getCurrentThreadCpuTime(), t0 = System.nanoTime();
                again.at(cells.get(i)[0], cells.get(i)[1]);
                wall[i] = Math.min(wall[i], (System.nanoTime() - t0) / 1e6);
                busy[i] = Math.min(busy[i], (cpu.getCurrentThreadCpuTime() - c0) / 1e6);
            }
        }
        now[0] = -1;
        stop[0] = true;
        t.join();
        Integer[] slow = java.util.stream.IntStream.range(0, cells.size()).boxed().sorted((x, y) -> Double.compare(wall[y], wall[x])).toArray(Integer[]::new);
        System.out.printf("seed %d: %d cells, %d rivers, %d fed, result %x%n  wall %s%n  processor %s%n  slowest:", seed, cells.size(), count, fed, sum, numbers(wall), numbers(busy));
        for (int k = 0; k < Math.min(6, slow.length); k++) System.out.printf(" (%d,%d) %.0f ms %s;", cells.get(slow[k])[0], cells.get(slow[k])[1], wall[slow[k]], first.at(cells.get(slow[k])[0], cells.get(slow[k])[1]) == null ? "none" : "river");
        System.out.println();
        for (int part = 0; part < 2; part++) {
            List<Integer> of = List.of(slow).subList(0, part == 0 ? slow.length : Math.max(1, slow.length / 20));
            double all = of.stream().mapToInt(i -> n[i]).sum();
            System.out.println(part == 0 ? "  all cells" : "  slowest 5%");
            for (List<Map<String, Integer>> m : List.of(lines, methods)) {
                Map<String, Integer> total = new HashMap<>();
                for (int i : of) m.get(i).forEach((k, v) -> total.merge(k, v, Integer::sum));
                StringBuilder s = new StringBuilder("  ");
                total.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(30).forEach(e -> s.append(String.format("%s %.0f%%, ", e.getKey(), 100.0 * e.getValue() / all)));
                System.out.println(s);
            }
        }
    }

    private static String numbers(double[] ms) {
        double[] s = ms.clone();
        Arrays.sort(s);
        int n = s.length;
        return String.format("mean %.1f, median %.1f, 95%% %.1f, worst %.1f ms", Arrays.stream(s).average().orElse(0), s[n / 2], s[Math.min(n - 1, (int) (0.95 * n))], s[n - 1]);
    }

    /** A number over every field of an object. */
    static long print(Object o, int depth) throws IllegalAccessException {
        long h = 17;
        for (Field f : o.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            Object v = f.get(o);
            long q = v == null ? 1 : v instanceof double[] d ? Arrays.hashCode(d) : v instanceof int[] d ? Arrays.hashCode(d) : v instanceof Number || v instanceof Boolean ? v.hashCode()
                    : v instanceof SinkStream && depth < 2 ? print(v, depth + 1) : 0;
            h = 31 * h + q;
        }
        return h;
    }
}
