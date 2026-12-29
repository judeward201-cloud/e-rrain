package com.earthterrain.flood.core;

import com.earthterrain.flood.write.FloodCells;
import com.earthterrain.flood.write.FloodWater;
import com.earthterrain.flood.write.FloodWriter;
import com.earthterrain.gen.chunk.HeadlessChunks;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * Writes a flood into real chunks ({@link HeadlessChunks}: with caves and overhangs, without plants) and lists the flood water that lies under solid blocks.
 * --args="seed x z strength minutes chunks-each-way"
 */
public final class FloodUnder {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int x0 = Integer.parseInt(a[1]), z0 = Integer.parseInt(a[2]), far = Integer.parseInt(a[5]);
        FloodDrain.Kept ground = new FloodDrain.Kept(seed);
        Flood f = new Flood(ground);
        f.add(ground.source(x0, z0, Double.parseDouble(a[3])));
        for (int i = 0; i < Double.parseDouble(a[4]) * 240; i++) f.advance();
        FloodShot shot = f.sim.shot(null);

        HeadlessChunks hc = new HeadlessChunks(seed, Path.of("build/scan-regions-" + seed));
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        Map<Long, int[]> sky = new HashMap<>();
        Map<BlockPos, Integer> water = new HashMap<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int cz = (z0 >> 4) - far; cz <= (z0 >> 4) + far; cz++) for (int cx = (x0 >> 4) - far; cx <= (x0 >> 4) + far; cx++) {
            if (!shot.wetPart(cx, cz)) continue;
            ProtoChunk c = hc.carve(hc.fill(cx, cz));
            int[] s = new int[256];
            for (int k = 0; k < 256; k++) {
                int y = 400;
                while (y > -60 && c.getBlockState(p.set(cx * 16 + k % 16, y - 1, cz * 16 + k / 16)).isAir()) y--;
                s[k] = y;
            }
            chunks.put(FloodSim.key(cx, cz), c);
            sky.put(FloodSim.key(cx, cz), s);
        }
        FloodCells world = new FloodCells() {
            @Override
            public int get(int x, int y, int z) {
                ProtoChunk c = chunks.get(FloodSim.key(x >> 4, z >> 4));
                if (c == null) return CLOSED;
                return c.getBlockState(new BlockPos(x, y, z)).isAir() ? water.getOrDefault(new BlockPos(x, y, z), 0) : CLOSED;
            }

            @Override
            public void put(int x, int y, int z, int eighths) {
                water.put(new BlockPos(x, y, z), eighths);
            }

            @Override
            public int skyFrom(int x, int z) {
                return sky.get(FloodSim.key(x >> 4, z >> 4))[(z & 15) << 4 | x & 15];
            }

            @Override
            public boolean ready(int cx, int cz) {
                return chunks.containsKey(FloodSim.key(cx, cz));
            }
        };
        FloodWriter w = new FloodWriter(world, new FloodWater() {
            @Override
            public double depth(int x, int z) {
                return shot.depth(x, z);
            }

            @Override
            public double ground(int x, int z) {
                return shot.ground(x, z);
            }

            @Override
            public boolean reaches(int cx, int cz) {
                return shot.wetPart(cx, cz);
            }
        });
        for (long k : chunks.keySet()) w.load((int) (k >> 32), (int) k);
        for (int i = 0; i < 400; i++) w.tick(1 << 30, 256 * chunks.size());
        System.out.printf("%d chunks, %d blocks of flood water%n", chunks.size(), water.values().stream().filter(v -> v > 0).count());
        int n = 0;
        Map<Integer, Integer> heights = new java.util.TreeMap<>();
        for (var e : water.entrySet()) {
            BlockPos q = e.getKey();
            if (e.getValue() == 0 || q.getY() >= world.skyFrom(q.getX(), q.getZ()) || world.get(q.getX(), q.getY() + 1, q.getZ()) > 0) continue;
            heights.merge(q.getY(), 1, Integer::sum); // the top water of a covered column
            int roof = q.getY() + 1;
            while (world.get(q.getX(), roof, q.getZ()) >= 0) roof++;
            BlockState over = chunks.get(FloodSim.key(q.getX() >> 4, q.getZ() >> 4)).getBlockState(new BlockPos(q.getX(), roof, q.getZ()));
            int out = 99; // how far the open sky is
            for (int j = -12; j <= 12; j++) for (int i = -12; i <= 12; i++) {
                int x = q.getX() + i, z = q.getZ() + j;
                if (chunks.containsKey(FloodSim.key(x >> 4, z >> 4)) && world.skyFrom(x, z) <= q.getY()) out = Math.min(out, Math.max(Math.abs(i), Math.abs(j)));
            }
            if (n++ < 60) System.out.printf("%d %d %d: %d eighths, flood %.2f on ground %.2f, roof at %d (%s), land top %d, open sky %d away%n", q.getX(), q.getY(), q.getZ(), e.getValue(),
                    shot.depth(q.getX(), q.getZ()), shot.ground(q.getX(), q.getZ()), roof, over.getBlock(), world.skyFrom(q.getX(), q.getZ()), out);
        }
        System.out.println(n + " covered columns, by height " + heights);
        System.exit(0);
    }
}
