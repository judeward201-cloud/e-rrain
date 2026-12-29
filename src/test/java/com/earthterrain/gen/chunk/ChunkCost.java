package com.earthterrain.gen.chunk;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Time to work out the columns of chunks, each with its own sampler as the chunk fill does: --args="seed x,z ..." for the 6 x 6
 * chunks round each point, and for 400 spread over 16 x 16 km. Uses only {@link ColumnSampler}, so the same class runs on two branches.
 */
public final class ChunkCost {
    public static void main(String[] a) {
        if (Boolean.getBoolean("nofloodplains")) Floodplains.ENABLED = false;
        ColumnSampler.RIVER_WATER = !Boolean.getBoolean("noriverwater");
        if (Boolean.getBoolean("nobars")) RiverBars.ENABLED = Splays.ENABLED = false;
        if (Boolean.getBoolean("nooldcoast")) OldCoast.ENABLED = SeaCliffs.ENABLED = false; // the coast before G1.7.2.1.10
        if (Boolean.getBoolean("nochalk")) ChalkCoast.ENABLED = false;
        long seed = Long.parseLong(a[0]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        List<int[]> at = new ArrayList<>(), spread = new ArrayList<>();
        for (int i = 1; i < a.length; i++) {
            String[] p = a[i].split(",");
            for (int k = 0; k < 36; k++) at.add(new int[]{(Integer.parseInt(p[0]) >> 4) + k % 6 - 3, (Integer.parseInt(p[1]) >> 4) + k / 6 - 3});
        }
        for (int k = 0; k < 400; k++) spread.add(new int[]{(k % 20 - 10) * 51, (k / 20 - 10) * 51});
        // Round 0 loads the regions and warms up; the spread chunks go first so the coast is new in its first round.
        StringBuilder s = new StringBuilder("seed " + seed + ", ms per chunk, spread:");
        for (int r = 0; r < 5; r++) s.append(String.format(" %.2f", time(src, spread)));
        s.append("; at the points:");
        for (int r = 0; r < 4; r++) s.append(String.format(" %.2f", time(src, at)));
        s.append("; biome stage at the points:");
        for (int r = 0; r < 4; r++) s.append(String.format(" %.2f", biomes(src, at)));
        s.append("; spread:");
        for (int r = 0; r < 4; r++) s.append(String.format(" %.2f", biomes(src, spread)));
        System.out.println(s);
    }

    /** The biome stage: the 16 surface biomes of a chunk, then the ground height for the cave biomes of every section under the sea, in the
     * order the game asks. {@code -Dstored=map}: the rule before G1.4.13 (map biome, or the checked one where waves made sea). */
    private static double biomes(RiverScan.Source src, List<int[]> chunks) {
        boolean map = "map".equals(System.getProperty("stored"));
        long t0 = System.nanoTime();
        for (int[] q : chunks) {
            ColumnSampler cs = new ColumnSampler(src);
            for (int k = 0; k < 16; k++) {
                int x = q[0] * 16 + k % 4 * 4 + 2, z = q[1] * 16 + k / 4 * 4 + 2;
                if (map && !cs.wornToSea(x, z)) cs.biomeAt(x, z); else cs.surfaceBiomeAt(x, z);
            }
            for (int s = -32; s < 4; s++) for (int k = 0; k < 64; k++) cs.surfaceYAt(q[0] * 16 + k / 16 * 4 + 2, q[1] * 16 + k % 4 * 4 + 2);
        }
        return (System.nanoTime() - t0) / 1e6 / chunks.size();
    }

    private static double time(RiverScan.Source src, List<int[]> chunks) {
        ColumnSampler.Column c = new ColumnSampler.Column();
        long t0 = System.nanoTime();
        for (int[] q : chunks) {
            ColumnSampler cs = new ColumnSampler(src);
            cs.prepareRivers(q[0] * 16, q[1] * 16, q[0] * 16 + 15, q[1] * 16 + 15);
            for (int k = 0; k < 256; k++) cs.sample(q[0] * 16 + k % 16, q[1] * 16 + k / 16, c);
        }
        return (System.nanoTime() - t0) / 1e6 / chunks.size();
    }
}
