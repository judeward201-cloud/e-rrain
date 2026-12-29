package com.earthterrain.gen.region;

import com.earthterrain.gen.core.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Prints region build times (G5.2.3). Not an assertion: run on demand with -Dprobe. */
@Tag("slow")
class RegionTimingProbe {
    @Test
    void time() throws Exception {
        if (System.getenv("PROBE") == null) return;
        WorldNoise wn = new WorldNoise(42, GenSettings.DEFAULT);
        RegionPipeline.generate(wn, GenSettings.DEFAULT, 5, 5); // warm-up
        for (int i = 0; i < 3; i++) {
            long t = System.nanoTime();
            RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, i, 0);
            Out.p("PROBE single " + i + ": " + (System.nanoTime() - t) / 1_000_000 + " ms " + m.stageMs);
        }
        int n = Math.max(1, Runtime.getRuntime().availableProcessors() - 2);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        long t = System.nanoTime();
        var fs = new java.util.ArrayList<java.util.concurrent.Future<?>>();
        for (int i = 0; i < 9; i++) { int k = i; fs.add(pool.submit(() -> RegionPipeline.generate(wn, GenSettings.DEFAULT, 10 + k % 3, 10 + k / 3))); }
        for (var f : fs) f.get();
        Out.p("PROBE 9 regions on " + n + " threads: " + (System.nanoTime() - t) / 1_000_000 + " ms");
        pool.shutdown();
    }
}

final class Out {
    static synchronized void p(String s) {
        try { java.nio.file.Files.writeString(java.nio.file.Path.of("build/probe.txt"), s + "\n",
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); } catch (java.io.IOException e) { throw new RuntimeException(e); }
    }
}
