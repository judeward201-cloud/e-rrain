package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.underground.CaveRivers;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * One number per chunk over all its blocks and surface biomes ({@link HeadlessChunks}), to compare two versions of the code that should make the same
 * world (G5.2.8): run it with the classes of each and compare the two outputs. --args="seed cells spread [regions dir]": the chunks with an underground
 * river in the cells up to that many from the origin, and spread x spread chunks over 24 x 24 km. A fifth argument (a number) makes the
 * chunks with a fresh generator in an order shuffled by it, biomes first, so underground rivers are planned in the background (G5.2.10).
 */
public final class BlockPrint {
    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        int r = Integer.parseInt(a[1]), spread = Integer.parseInt(a[2]), n = CaveRivers.CELL / 16;
        HeadlessChunks first = new HeadlessChunks(seed, Path.of(a.length > 3 ? a[3] : "build/slopeview-" + seed));
        CaveRivers rivers = first.generator().caveRivers();
        List<int[]> at = new ArrayList<>();
        for (int cz = -r; cz < r; cz++) for (int cx = -r; cx < r; cx++) {
            if (rivers.at(cx, cz) == null) continue;
            for (int i = 0; i < n * n; i++) if (rivers.near(16 * (cx * n + i % n), 16 * (cz * n + i / n)) != null) at.add(new int[]{cx * n + i % n, cz * n + i / n});
        }
        int with = at.size();
        for (int i = 0; i < spread * spread; i++) at.add(new int[]{(i % spread) * 1500 / spread - 750, (i / spread) * 1500 / spread - 750});
        String[] out = new String[at.size()];
        List<Integer> order = new ArrayList<>(IntStream.range(0, out.length).boxed().toList());
        boolean ahead = a.length > 4;
        HeadlessChunks hc = ahead ? new HeadlessChunks(seed, Path.of(a[3])) : first;
        if (ahead) java.util.Collections.shuffle(order, new java.util.Random(Long.parseLong(a[4])));
        order.parallelStream().forEach(i -> {
            int cx = at.get(i)[0], cz = at.get(i)[1];
            if (ahead) hc.biomes(cx, cz);
            ProtoChunk c = hc.carve(hc.fill(cx, cz));
            long h = 0;
            for (LevelChunkSection s : c.getSections()) {
                h = 31 * h + 7;
                if (!s.hasOnlyAir()) for (int q = 0; q < 4096; q++) h = 31 * h + s.getBlockState(q & 15, q >> 8, q >> 4 & 15).toString().hashCode();
            }
            BiomeId[] b = new BiomeId[16];
            new ColumnSampler(hc.generator().manager()).chunkBiomes(16 * cx, 16 * cz, b);
            for (BiomeId id : b) h = 31 * h + id.name().hashCode();
            out[i] = cx + " " + cz + " " + Long.toHexString(h);
        });
        for (String s : out) System.out.println(s);
        System.out.println("seed " + seed + ": " + with + " chunks with a river, " + (out.length - with) + " spread");
    }
}
