package com.earthterrain.weather.core;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/** Processor time of a weather step (background and active grid, 2 s) with so many lows with fronts (G2.1.18). Not a test. */
final class StepCost {
    private static final ThreadMXBean CPU = ManagementFactory.getThreadMXBean();

    public static void main(String[] a) {
        for (int round = 0; round < 2; round++) for (int lows : new int[] {0, 1, 3, 6, 10}) {
            WeatherGrids w = HeldWeatherTest.running(AtmosphereGridTest.COAST, 3, HeldWeatherTest.A);
            AtmosphereGrid b = w.backgroundAt(0, 0), g = w.activeAt(0, 0);
            long step = 0, fronts = 0, best = Long.MAX_VALUE;
            int blocks = 30, per = 50;
            for (int i = 0; i < blocks; i++) {
                lows(b, lows);
                long t0 = CPU.getCurrentThreadCpuTime();
                for (int k = 0; k < per; k++) HeldWeatherTest.step(w, false, HeldWeatherTest.A);
                long t = CPU.getCurrentThreadCpuTime() - t0;
                step += t; best = Math.min(best, t);
                lows(b, lows);
                t0 = CPU.getCurrentThreadCpuTime();
                for (int k = 0; k < per; k++) { b.computeFronts(); g.computeFronts(); }
                fronts += CPU.getCurrentThreadCpuTime() - t0;
            }
            if (round == 1) System.out.printf("STEP COST %d lows: step %.2f ms (best 50: %.2f), of which fronts %.2f ms%n", lows, step / 1e6 / blocks / per, best / 1e6 / per, fronts / 1e6 / blocks / per);
        }
    }

    /** So many grown lows spread over the middle of the background. */
    private static void lows(AtmosphereGrid b, int n) {
        b.lows.clear();
        for (int i = 0; i < n; i++) {
            double t = 2.4 * i, r = 3000 * Math.sqrt(i);
            AtmosphereGrid.Low l = new AtmosphereGrid.Low(r * Math.cos(t), r * Math.sin(t), 18, 6 * b.cs, false);
            l.age = 1; l.hu = 1.5; l.hv = 0.4;
            b.lows.add(l);
        }
    }
}
