package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Whether some rule leaves a kind of place out of the overhangs (G1.9.34). Counts, per place, the 8-block cells where erosion and rock would make
 * a rock overhang (the blocks fall steeply, the rock is bare, and a hard layer on a softer one comes out there), judged from the ground alone, and
 * how many of them have one. gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.OverhangPlaces --args="squares seed ...".
 */
public final class OverhangPlaces {
    static final int BEND = 0, RIVER = 1, SEA = 2, FOREST = 3, OPEN = 4;
    static final String[] PLACE = {"river bend", "other riverside", "sea cliff", "forest cliff", "open ground"};

    public static void main(String[] a) {
        int squares = Integer.parseInt(a[0]);
        for (int i = 1; i < a.length; i++) scan(Long.parseLong(a[i]), squares);
    }

    static void scan(long seed, int squares) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        ColumnSampler cs = new ColumnSampler(src);
        RockField rf = new RockField(src.wn);
        ColumnSampler.Column c = new ColumnSampler.Column(), o = new ColumnSampler.Column();
        // Per place: steep cells, bare ones, ones with a contact too, of those with a rock lip, gentle on the map; lips by kind.
        long[][] n = new long[5][5], kinds = new long[5][3];
        List<List<String>> spots = new ArrayList<>(), missed = new ArrayList<>();
        for (int k = 0; k < 5; k++) { spots.add(new ArrayList<>()); missed.add(new ArrayList<>()); }
        for (int sq = 0; sq < squares; sq++) {
            int x0 = (int) (Simplex.hash01(seed, sq, 1) * 16384 - 8192) & -16, z0 = (int) (Simplex.hash01(seed, sq, 2) * 16384 - 8192) & -16;
            cs.sampleGround(x0 + 32, z0 + 32, c);
            if (c.waterTop == ColumnSampler.SEA_TOP && c.surfaceY < 50) continue;
            cs.prepareRivers(x0 - 40, z0 - 40, x0 + 103, z0 + 103);
            Overhangs ov = new Overhangs(cs);
            for (int tz = 0; tz < 64; tz += 16) for (int tx = 0; tx < 64; tx += 16) {
                Overhangs.Lip[] lips = ov.lips(Math.floorDiv(x0 + tx, 16), Math.floorDiv(z0 + tz, 16));
                for (Overhangs.Lip l : lips) {
                    if (Math.floorDiv(l.x, 16) != Math.floorDiv(x0 + tx, 16) || Math.floorDiv(l.z, 16) != Math.floorDiv(z0 + tz, 16)) continue;
                    cs.sampleGround(l.x, l.z, c);
                    int p = place(cs, o, l.x, l.z, c);
                    kinds[p][l.kind]++;
                    if (l.kind == Overhangs.LEDGE) spots.get(p).add(l.x + "," + l.z);
                }
                for (int q = 0; q < 4; q++) {
                    int x = x0 + tx + 4 + 8 * (q & 1), z = z0 + tz + 4 + 8 * (q >> 1);
                    cs.sampleGround(x, z, c);
                    if (c.waterTop != Integer.MIN_VALUE || c.surfaceY <= ColumnSampler.SEA_TOP) continue;
                    int y = c.surfaceY, low = y;
                    for (int d = 0; d < 8; d++) {
                        double r = d * Math.PI / 4;
                        cs.sampleGround(x + (int) Math.round(5 * Math.cos(r)), z + (int) Math.round(5 * Math.sin(r)), o);
                        low = Math.min(low, Math.max(o.surfaceY, o.waterTop));
                    }
                    if ((y - low) / 5.0 < 1.05) continue;
                    int p = place(cs, o, x, z, c);
                    n[p][0]++;
                    if (!SlopeCover.bare(c, 0.25)) continue;
                    n[p][1]++;
                    rf.column(x, z);
                    if (Overhangs.contact(rf, y - 4, y + 4, y) == Integer.MIN_VALUE) continue;
                    n[p][2]++;
                    if (cs.mapSlope(x, z) < 0.8) n[p][4]++;
                    boolean has = false;
                    for (Overhangs.Lip l : lips) has |= l.kind != Overhangs.BANK && Math.abs(l.x - x) <= 8 && Math.abs(l.z - z) <= 8;
                    if (has) n[p][3]++; else missed.get(p).add(x + "," + z);
                }
            }
        }
        System.out.printf("seed %d, %d squares%n", seed, squares);
        for (int p = 0; p < 5; p++) {
            System.out.printf("  %-16s steep %5d, bare %5d, hard on soft %5d (map slope < 0.8: %d), of those with a lip %5d (%.0f%%); lips: ledge %d, sea notch %d, turf %d%n",
                    PLACE[p], n[p][0], n[p][1], n[p][2], n[p][4], n[p][3], 100.0 * n[p][3] / Math.max(1, n[p][2]), kinds[p][0], kinds[p][1], kinds[p][2]);
            System.out.println("      ledges at " + spots.get(p).stream().limit(8).toList() + ", none at " + missed.get(p).stream().limit(8).toList());
        }
    }

    /** What kind of place a dry column is; {@code c} is its ground. */
    private static int place(ColumnSampler cs, ColumnSampler.Column o, int x, int z, ColumnSampler.Column c) {
        if (c.surfaceY < ColumnSampler.SEA_TOP + 60) for (int d = 0; d < 16; d++) {
            double r = (d & 7) * Math.PI / 4, far = d < 8 ? 12 : 24;
            cs.sampleGround(x + (int) Math.round(far * Math.cos(r)), z + (int) Math.round(far * Math.sin(r)), o);
            if (o.waterTop == ColumnSampler.SEA_TOP && !o.river && !o.lake) return SEA;
        }
        cs.sampleGround(x, z, o);
        if (cs.riverDistance() <= 24) {
            cs.riverWithin(x, z, 40);
            for (int dz = -20; dz <= 20; dz += 4) for (int dx = -20; dx <= 20; dx += 4) {
                double[] b = cs.outerBank(x + dx + 0.5, z + dz + 0.5);
                if (b != null && b[3] >= 0.5 && -dx * b[0] - dz * b[1] >= -4 && Math.abs(dx * b[1] - dz * b[0]) <= 8) return BEND;
            }
            return RIVER;
        }
        return SlopeCover.forested(c.biome) ? FOREST : OPEN;
    }
}
