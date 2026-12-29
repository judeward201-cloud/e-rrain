package com.earthterrain.flood.core;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.zip.CRC32;

/**
 * Whether a large flood keeps up with the game (250 ms a step), and whether two builds give the same water: a line a minute with the time a quarter second takes
 * (mean, 95 of 100, worst), how much of it this thread really worked, and a checksum of all water and speeds. Same checksum: the same to the last bit.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.flood.core.FloodPace --args="seed x z strength minutes priority threads"
 */
public final class FloodPace {
    public static void main(String[] a) throws Exception {
        FloodDrain.Kept ground = new FloodDrain.Kept(Long.parseLong(a[0]));
        Thread t = new Thread(() -> {
            try {
                run(ground, a);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, "flood");
        t.setPriority(Integer.parseInt(a[5]));
        t.start();
        t.join();
        System.exit(0);
    }

    private static void run(FloodDrain.Kept ground, String[] a) throws Exception {
        Flood f = new Flood(ground);
        f.add(ground.source(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Double.parseDouble(a[3])));
        int threads = Integer.parseInt(a[6]);
        var pool = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r);
            t.setPriority(Integer.parseInt(a[5]));
            return t;
        });
        f.sim.setHelpers(pool, threads - 1);
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        FloodShot shot = null;
        double[] ms = new double[240];
        long cpu = 0, parts = 0, made = 0;
        for (int i = 0; i < Double.parseDouble(a[4]) * 240; i++) {
            for (FloodTile t : f.sim.tiles.values()) if (t.awake()) for (int d = 0; d < 9; d++) ground.tile(t.tx + d % 3 - 1, t.tz + d / 3 - 1); // not in the time
            long c0 = mx.getCurrentThreadCpuTime(), b0 = mx.getCurrentThreadAllocatedBytes(), t0 = System.nanoTime();
            parts += f.advance();
            shot = f.sim.shot(shot);
            ms[i % 240] = (System.nanoTime() - t0) / 1e6;
            cpu += mx.getCurrentThreadCpuTime() - c0;
            made += mx.getCurrentThreadAllocatedBytes() - b0;
            if (i % 240 != 239) continue;
            double sum = Arrays.stream(ms).sum();
            Arrays.sort(ms);
            System.out.printf("%2d min, %d tiles, %d move: %.0f ms (95%% %.0f, worst %.0f), this thread worked %.0f ms, %.1f parts, %.1f MB made, water %.0f, sum %08x%n", (i + 1) / 240, f.sim.tileCount(),
                    f.sim.awakeTiles(), sum / 240, ms[227], ms[239], cpu / 240e6, parts / 240.0, made / 240e6, f.sim.volume(), sum(f.sim));
            cpu = parts = made = 0;
        }
    }

    /** Of ground, water, speeds and flows of every tile, in their order. */
    static long sum(FloodSim s) {
        CRC32 c = new CRC32();
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(4 * FloodTile.CELLS);
        for (FloodTile t : s.tiles.values()) {
            for (int[] v : t.awake() ? new int[][] {{t.tx, t.tz, t.quiet}, t.water, t.now.moveX, t.now.moveZ} : new int[][] {{t.tx, t.tz}, t.water}) {
                b.clear().asIntBuffer().put(v);
                c.update(b.array(), 0, 4 * v.length);
            }
            if (t.awake()) for (float[] v : new float[][] {t.now.u, t.now.v}) {
                b.clear().asFloatBuffer().put(v);
                c.update(b.array(), 0, 4 * v.length);
            }
        }
        return c.getValue();
    }
}
