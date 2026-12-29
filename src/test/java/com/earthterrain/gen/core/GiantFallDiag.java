package com.earthterrain.gen.core;

/** Lists the giant falls of the four plan tiles round the origin: args seeds (a,b,c) [all: also the sites left out]. */
public final class GiantFallDiag {
    public static void main(String[] a) {
        for (String sd : a[0].split(",")) {
            WorldNoise wn = new WorldNoise(Long.parseLong(sd), GenSettings.DEFAULT);
            for (int tz = -1; tz <= 0; tz++) for (int tx = -1; tx <= 0; tx++) {
                System.out.printf("seed %s tile %d,%d%n", sd, tx, tz);
                GiantFalls.WHY = l -> { if (a.length > 1 || l.startsWith("fall")) System.out.println("  " + l); };
                wn.plan(tx, tz);
            }
        }
    }
}
