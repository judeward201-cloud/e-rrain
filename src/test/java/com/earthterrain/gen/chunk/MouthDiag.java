package com.earthterrain.gen.chunk;

/** Diagnostic (G1.5.5.27): lake mouth steps DamTest counts round a spot. Args: seed x z. */
public class MouthDiag {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int x = Integer.parseInt(a[1]), z = Integer.parseInt(a[2]);
        if (a.length == 4) { shelf(seed, x, z); return; }
        if (a.length > 3) { line(seed, x, z, Integer.parseInt(a[3]), Integer.parseInt(a[4])); return; }
        DamScan.LIST_MOUTHS = true;
        DamScan.scan(new RiverScan.Source(seed, null), x - 100, z - 100, x + 100, z + 100, null);
        System.out.println(RiverScan.scan(new RiverScan.Source(seed, null), x - 100, z - 100, x + 100, z + 100, null));
        System.out.println("bits " + DamScan.last[0] + " mouth " + DamScan.last[1] + " ledges " + DamScan.last[2]);
    }

    /** Columns from x,z along dx,dz: surface, water top, lake/river flags, river level. */
    static void line(long seed, int x, int z, int dx, int dz) {
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, null));
        ColumnSampler.Column c = new ColumnSampler.Column();
        cs.prepareRivers(x - 16, z - 16, x + 16, z + 16);
        for (int k = -3; k <= 8; k++) {
            cs.sample(x + k * dx, z + k * dz, c);
            System.out.println(k + " @" + (x + k * dx) + "," + (z + k * dz) + " surf " + c.surfaceY + " water " + (c.waterTop == Integer.MIN_VALUE ? "-" : c.waterTop) + (c.lake ? " LAKE" : "") + (c.river ? " RIVER" : ""));
        }
    }

    /** Shallow (1-2 deep) columns of RiverEndsTest's window by kind, and a map every 2 blocks (. dry, s/r/l shallow, S/R/L deeper). */
    static void shelf(long seed, int px, int pz) {
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, null));
        ColumnSampler.Column c = new ColumnSampler.Column();
        cs.prepareRivers(px - 40, pz - 35, px + 40, pz + 35);
        int[] n = new int[3];
        StringBuilder sb = new StringBuilder();
        for (int z = pz - 35; z < pz + 35; z++) {
            for (int x = px - 40; x < px + 40; x++) {
                cs.sample(x, z, c);
                int d = c.waterTop == Integer.MIN_VALUE ? 0 : c.waterTop - c.surfaceY;
                int k = c.lake ? 2 : c.river ? 1 : 0;
                if (d == 1 || d == 2) n[k]++;
                if (z % 2 == 0 && x % 2 == 0) sb.append(d == 0 ? '.' : (d <= 2 ? "srl" : "SRL").charAt(k));
            }
            if (z % 2 == 0) sb.append('\n');
        }
        System.out.println(sb + "shallow sea " + n[0] + " river " + n[1] + " lake " + n[2]);
    }
}
