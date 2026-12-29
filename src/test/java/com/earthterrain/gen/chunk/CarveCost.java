package com.earthterrain.gen.chunk;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * Processor time of digging chunks ({@link HeadlessChunks#carve}) with the chalk cliffs and without them, in turns in one process (G5.2.12):
 * --args="seed rounds x,z ...", the 6 x 6 chunks round each point ({@code -Donly=0}: only with them, 1: only without). Every round begins with new generators, so "first" is a player who comes there and
 * "again" the same chunks with everything about their coast known.
 */
public final class CarveCost {
    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        int rounds = Integer.parseInt(a[1]);
        var cpu = ManagementFactory.getThreadMXBean();
        for (int p = 2; p < a.length; p++) {
            String[] at = a[p].split(",");
            int x = Integer.parseInt(at[0]) >> 4, z = Integer.parseInt(at[1]) >> 4;
            double[][][] ms = new double[2][2][rounds]; // chalk or not, first or again, round
            long[] blocks = new long[2]; // to compare two builds
            for (int r = -1; r < rounds; r++) for (int turn = 0; turn < 2; turn++) {
                int v = (turn + r + 1) % 2;
                if (Integer.getInteger("only", v) != v) continue; // to profile one of them
                ChalkCoast.ENABLED = v == 0;
                HeadlessChunks hc = new HeadlessChunks(seed, Path.of("build/carvecost-" + seed));
                for (int again = 0; again < 2; again++) for (int k = 0; k < 36; k++) {
                    ProtoChunk c = hc.fill(x + k % 6 - 3, z + k / 6 - 3);
                    long t = cpu.getCurrentThreadCpuTime();
                    hc.carve(c);
                    if (r < 0 && again == 0) for (LevelChunkSection s : c.getSections()) {
                        blocks[v] = 31 * blocks[v] + 7;
                        if (!s.hasOnlyAir()) for (int q = 0; q < 4096; q++) blocks[v] = 31 * blocks[v] + s.getBlockState(q & 15, q >> 8, q >> 4 & 15).toString().hashCode();
                    }
                    if (r >= 0) ms[v][again][r] += (cpu.getCurrentThreadCpuTime() - t) / 1e6 / 36;
                }
                System.out.println("round " + r + (v == 0 ? " chalk" : " plain"));
            }
            System.out.printf("BLOCKS seed %d (%s) chalk %x, plain %x%n", seed, a[p], blocks[0], blocks[1]);
            for (int v = 0; v < 2; v++) for (int again = 0; again < 2; again++) {
                double[] s = ms[v][again].clone();
                Arrays.sort(s);
                System.out.printf(Locale.ROOT, "CARVE seed %d (%s) %s, %s: median %.2f, least %.2f, most %.2f ms a chunk%n", seed, a[p],
                        v == 0 ? "chalk cliffs" : "without", again == 0 ? "first" : "again", s[rounds / 2], s[0], s[rounds - 1]);
            }
        }
        System.exit(0);
    }
}
