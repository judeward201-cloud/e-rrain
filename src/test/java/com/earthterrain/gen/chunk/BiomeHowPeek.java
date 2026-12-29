package com.earthterrain.gen.chunk;

/** Prints biome initials with how they were picked (0 own map, 1 other region, 2 between, r refined) around a point. */
public final class BiomeHowPeek {
    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]); int x0 = Integer.parseInt(a[1]), z0 = Integer.parseInt(a[2]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, null));
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int j = -6; j <= 6; j++) {
            StringBuilder sb = new StringBuilder();
            for (int i = -8; i <= 8; i++) {
                cs.sample(x0 + i * 16, z0 + j * 16, c);
                String n = c.biome.name();
                String ini = n.contains("_") ? "" + n.charAt(0) + n.charAt(n.indexOf('_') + 1) : n.substring(0, 1);
                sb.append(String.format("%-3s%s ", ini, c.biome != c.mapBiome ? "r" : "" + c.how));
            }
            System.out.println(sb);
        }
        System.out.println(java.util.Arrays.toString(cs.ownerRegion(x0, z0)));
    }
}
