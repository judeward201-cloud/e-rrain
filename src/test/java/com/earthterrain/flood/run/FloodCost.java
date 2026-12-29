package com.earthterrain.flood.run;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodShot;
import com.earthterrain.flood.write.FloodCells;
import com.earthterrain.flood.write.FloodWater;
import com.earthterrain.flood.write.FloodWriter;
import com.earthterrain.gen.chunk.RiverScan;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * What {@code /tc flood start river} costs: a flood at the river nearest to a place, over the mod's own ground, as the game runs it, with
 * the block writer on a stand-in world (an array, so faster than the game's chunks) of 21 x 21 chunks round the source.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.flood.run.FloodCost --args="seed x z strength [minutes]"
 */
public final class FloodCost {
    private static final int CHUNKS = 21, HIGH = 256;

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int x = Integer.parseInt(a[1]), z = Integer.parseInt(a[2]);
        double minutes = a.length > 4 ? Double.parseDouble(a[4]) : 10;
        FloodLand land = FloodLand.of(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)), (x0, z0, x1, z1) -> CompletableFuture.completedFuture(null));
        long t0 = System.nanoTime();
        FloodLand.River r = land.nearestRiver(x, z).join();
        System.out.printf("river at %d %d after %.1f s: %.0f wide, %.1f deep, carries %.0f blocks³/s%n", r.x(), r.z(), (System.nanoTime() - t0) / 1e9, r.width(), r.depth(), r.carries());
        t0 = System.nanoTime();
        int made = 0;
        for (int i = 0; i < 20; i++) if (!land.fill(1000 + i, 0, new float[4096])) made++;
        while (land.waiting() > 0) Thread.sleep(1);
        System.out.printf("ground of a tile: %.0f ms%n", (System.nanoTime() - t0) / 1e6 / made);

        int cx0 = (r.x() >> 4) - CHUNKS / 2, cz0 = (r.z() >> 4) - CHUNKS / 2, wide = CHUNKS * 16;
        byte[] blocks = new byte[wide * wide * HIGH];
        int[] top = new int[wide * wide];
        for (int tz = Math.floorDiv(cz0, 8); tz <= Math.floorDiv(cz0 + CHUNKS - 1, 8); tz++) for (int tx = Math.floorDiv(cx0, 8); tx <= Math.floorDiv(cx0 + CHUNKS - 1, 8); tx++) {
            float[] h = new float[4096];
            while (!land.fill(tx, tz, h)) Thread.sleep(1);
            for (int k = 0; k < 128 * 128; k++) {
                int bx = tx * 128 + k % 128 - cx0 * 16, bz = tz * 128 + k / 128 - cz0 * 16;
                if (bx < 0 || bz < 0 || bx >= wide || bz >= wide) continue;
                top[bz * wide + bx] = Math.round(h[k / 256 * 64 + k % 128 / 2]);
            }
        }
        int[] put = {0};
        FloodCells world = new FloodCells() {
            private int at(int x, int y, int z) {
                int bx = x - cx0 * 16, bz = z - cz0 * 16;
                return bx < 0 || bz < 0 || bx >= wide || bz >= wide || y < 0 || y >= HIGH || y < top[bz * wide + bx] ? -1 : (bz * wide + bx) * HIGH + y;
            }

            @Override
            public int get(int x, int y, int z) {
                int k = at(x, y, z);
                return k < 0 ? CLOSED : blocks[k];
            }

            @Override
            public void put(int x, int y, int z, int eighths) {
                blocks[at(x, y, z)] = (byte) eighths;
                put[0]++;
            }

            @Override
            public int skyFrom(int x, int z) {
                return top[(z - cz0 * 16) * wide + x - cx0 * 16];
            }

            @Override
            public boolean ready(int chunkX, int chunkZ) {
                return true;
            }
        };
        FloodShot[] shot = {FloodShot.EMPTY};
        FloodWriter writer = new FloodWriter(world, new FloodWater() {
            @Override
            public double depth(int x, int z) {
                return shot[0].depth(x, z);
            }

            @Override
            public double ground(int x, int z) {
                return shot[0].ground(x, z);
            }

            @Override
            public boolean reaches(int chunkX, int chunkZ) {
                return shot[0].wetPart(chunkX, chunkZ);
            }
        });
        for (int k = 0; k < CHUNKS * CHUNKS; k++) writer.load(cx0 + k % CHUNKS, cz0 + k / CHUNKS);

        Flood f = new Flood(land);
        f.add(r.source(Double.parseDouble(a[3]), Floods.MOST));
        int turns = (int) (minutes * 60 / Flood.STEP);
        double sim = 0, copy = 0, write = 0, simWorst = 0, copyWorst = 0, writeWorst = 0;
        int parts = 0, n = 0, before = 0;
        for (int i = 1; i <= turns; i++) {
            long t1 = System.nanoTime();
            parts += f.advance();
            long t2 = System.nanoTime();
            shot[0] = f.sim.shot(shot[0]);
            long t3 = System.nanoTime();
            for (int t = 0; t < 5; t++) {
                long t4 = System.nanoTime();
                writer.tick(1500, 4096);
                double ms = (System.nanoTime() - t4) / 1e6;
                write += ms;
                writeWorst = Math.max(writeWorst, ms);
            }
            n++;
            sim += (t2 - t1) / 1e6;
            copy += (t3 - t2) / 1e6;
            simWorst = Math.max(simWorst, (t2 - t1) / 1e6);
            copyWorst = Math.max(copyWorst, (t3 - t2) / 1e6);
            if (i % 480 == 0 || i == turns) {
                long t5 = System.nanoTime();
                int bytes = f.write().length;
                double save = (System.nanoTime() - t5) / 1e6;
                System.out.printf("%4.1f min: %d tiles, %d move%s, water %.0f, gone %.0f | simulation %.1f ms (worst %.1f, %.1f parts), copy %.2f ms (worst %.1f) per 0.25 s | "
                                + "writer %.2f ms a tick (worst %.1f), %.0f blocks a tick | saving %.0f ms, %d KB%n", i * Flood.STEP / 60, f.sim.tileCount(), f.sim.awakeTiles(),
                        f.sim.full() ? " (limit)" : "", f.sim.volume(), f.sim.removed(), sim / n, simWorst, (double) parts / n, copy / n, copyWorst, write / n / 5, writeWorst,
                        (put[0] - before) / 5.0 / n, save, bytes / 1024);
                sim = copy = write = simWorst = copyWorst = writeWorst = 0;
                parts = n = 0;
                before = put[0];
            }
        }
        System.exit(0);
    }
}
