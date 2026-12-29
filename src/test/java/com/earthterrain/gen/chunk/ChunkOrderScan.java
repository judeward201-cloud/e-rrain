package com.earthterrain.gen.chunk;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * Makes the same chunks twice in the real blocks ({@link HeadlessChunks}), one after the other and then backwards on several threads with a new
 * generator, and lists the blocks that differ (G1.6.1.5). gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.ChunkOrderScan
 * --args="seed cx0 cz0 chunks ..." (squares of chunks).
 */
public final class ChunkOrderScan {
    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        for (int i = 1; i + 2 < a.length; i += 3) {
            int cx = Integer.parseInt(a[i]), cz = Integer.parseInt(a[i + 1]), n = Integer.parseInt(a[i + 2]);
            List<String> d = differences(seed, Path.of("build/slopeview-" + seed), cx, cz, n);
            System.out.printf("seed %d chunks %d,%d to %d,%d: %d blocks differ %s%n", seed, cx, cz, cx + n - 1, cz + n - 1, d.size(), d.stream().limit(10).toList());
        }
    }

    static List<String> differences(long seed, Path dir, int cx, int cz, int n) {
        ProtoChunk[] one = new ProtoChunk[n * n], two = new ProtoChunk[n * n];
        HeadlessChunks a = new HeadlessChunks(seed, dir);
        for (int i = 0; i < n * n; i++) one[i] = a.carve(a.fill(cx + i % n, cz + i / n));
        HeadlessChunks b = new HeadlessChunks(seed, dir);
        // Fill and dig are apart, as in the game: other chunks come between.
        IntStream.range(0, n * n).parallel().forEach(k -> { int i = n * n - 1 - k; two[i] = b.fill(cx + i % n, cz + i / n); });
        IntStream.range(0, n * n).parallel().forEach(i -> b.carve(two[i]));
        List<String> out = new ArrayList<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < n * n; i++) for (int s = 0; s < one[i].getSectionsCount(); s++) {
            if (one[i].getSection(s).hasOnlyAir() && two[i].getSection(s).hasOnlyAir()) continue;
            int y0 = one[i].getMinBuildHeight() + 16 * s;
            for (int q = 0; q < 4096; q++) {
                BlockState u = one[i].getBlockState(p.set(q & 15, y0 + (q >> 8), q >> 4 & 15)), v = two[i].getBlockState(p);
                if (u != v) out.add((16 * (cx + i % n) + (q & 15)) + " " + p.getY() + " " + (16 * (cz + i / n) + p.getZ()) + ": " + u + " / " + v);
            }
        }
        return out;
    }
}
