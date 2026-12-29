package com.earthterrain.flood.core;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What a quarter second of flood costs with few and many moving tiles, and the first steps after a restart: several rivers flood at once until
 * the limit of 200 tiles; the flood is saved, and a second run of this tool reads it and goes on.
 * --args="seed file strength minutes x z [x z ...]"
 */
public final class FloodSpeed {
    public static void main(String[] a) throws Exception {
        FloodDrain.Kept ground = new FloodDrain.Kept(Long.parseLong(a[0]));
        Path file = Path.of(a[1]);
        if (Files.exists(file)) {
            long t0 = System.nanoTime();
            Flood f = Flood.read(Files.readAllBytes(file), ground);
            StringBuilder s = new StringBuilder(String.format("read %d tiles, %d move, in %.0f ms; then a step each:", f.sim.tileCount(), f.sim.awakeTiles(), (System.nanoTime() - t0) / 1e6));
            FloodShot shot = null;
            for (int i = 0; i < 40; i++) {
                t0 = System.nanoTime();
                f.advance();
                shot = f.sim.shot(shot);
                s.append(String.format(" %.0f", (System.nanoTime() - t0) / 1e6));
            }
            System.out.println(s);
            System.exit(0);
        }
        Flood f = new Flood(ground);
        for (int i = 4; i < a.length; i += 2) f.add(ground.source(Integer.parseInt(a[i]), Integer.parseInt(a[i + 1]), Double.parseDouble(a[2])));
        int next = 30, n = 0, parts = 0;
        double ms = 0, worst = 0;
        FloodShot shot = null;
        for (int i = 0; i < Double.parseDouble(a[3]) * 240; i++) {
            for (FloodTile t : f.sim.tiles.values()) if (t.awake()) for (int d = 0; d < 9; d++) ground.tile(t.tx + d % 3 - 1, t.tz + d / 3 - 1); // not in the time
            long t0 = System.nanoTime();
            parts += f.advance();
            shot = f.sim.shot(shot);
            double took = (System.nanoTime() - t0) / 1e6;
            int moving = f.sim.awakeTiles();
            if (moving < next) continue;
            ms += took;
            worst = Math.max(worst, took);
            if (n == 0) parts = 0;
            if (++n < 80) continue;
            System.out.printf("%.1f min, %d tiles move: %.1f ms (worst %.1f) a quarter second, %.1f parts%n", i / 240.0, moving, ms / n, worst, parts / (n - 1.0));
            next = next == 30 ? 80 : next == 80 ? 140 : 200;
            n = 0;
            ms = worst = 0;
            if (moving >= 200) break;
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, f.write());
        System.exit(0);
    }
}
