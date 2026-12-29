package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;
import java.util.ArrayList;
import java.util.Random;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G5.2.8: a sampler that keeps its columns ({@link ColumnSampler#keepLips}) and one that leaves far river pieces out answer as before. */
@Tag("slow")
class KeptColumnsTest {
    /** By the stream that runs into a sinkhole, beside a waterfall, in cliffs with overhangs: seed 42, cells (-3, 1) and (-4, 1) of the cave rivers. */
    private static final int[][] AT = {{-2470, 1840}, {-2380, 1892}, {-3308, 1121}, {-3296, 1336}};

    @Test
    void keptColumnsAreTheSame() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(42L);
        int wet = 0, lips = 0;
        for (int[] a : AT) {
            ColumnSampler kept = new ColumnSampler(src), plain = new ColumnSampler(src);
            kept.keepLips();
            kept.prepareRivers(a[0] - 80, a[1] - 80, a[0] + 80, a[1] + 80);
            List<int[]> at = new ArrayList<>();
            for (int z = -60; z <= 60; z += 3) for (int x = -60; x <= 60; x += 3) at.add(new int[]{a[0] + x, a[1] + z});
            for (int x = -20; x <= 20; x++) for (int z = -20; z <= 20; z++) at.add(new int[]{a[0] + x, a[1] + z});
            Collections.shuffle(at, new Random(5));
            ColumnSampler.Column c = new ColumnSampler.Column(), d = new ColumnSampler.Column();
            for (int[] p : at) {
                plain.prepareRivers(p[0], p[1], p[0], p[1]); // another set of pieces for each column
                plain.sample(p[0], p[1], c);
                for (int again = 0; again < 2; again++) {
                    kept.sample(p[0], p[1], d);
                    same(c, d, p[0] + " " + p[1]);
                }
                if (c.waterTop > c.surfaceY) wet++;
                if (c.lip != 0) lips++;
                plain.sampleCore(p[0], p[1], c);
                kept.sampleCore(p[0], p[1], d);
                same(c, d, "ground at " + p[0] + " " + p[1]);
                assertEquals(plain.riverDistance(), kept.riverDistance());
                assertEquals(plain.riverTop(), kept.riverTop());
                assertEquals(plain.waterNear(), kept.waterNear());
            }
            assertTrue(kept.coreSamples < plain.coreSamples / 2, kept.coreSamples + " columns worked out, " + plain.coreSamples + " without keeping them");
        }
        assertTrue(wet > 100, "only " + wet + " columns under water");
        System.err.println("KEPT " + wet + " wet, " + lips + " with a lip");
    }

    /** Fields that only mean something with another one are left over from an earlier column else (a filled strip is river without a channel, so without a kind). */
    private static void same(ColumnSampler.Column c, ColumnSampler.Column d, String at) throws IllegalAccessException {
        for (Field f : ColumnSampler.Column.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            if (f.getName().equals("barGravel") && !c.bar || f.getName().equals("floorY") && c.roofLo == Integer.MIN_VALUE
                    || f.getName().equals("debugKind") && c.channelBed == Integer.MAX_VALUE || f.getName().equals("waterBeside") && at.startsWith("ground")) continue;
            assertEquals(f.get(c), f.get(d), f.getName() + " of " + at);
        }
    }

    @Test
    void piecesInReachAreAllLookedAt() {
        RiverScan.Source src = RiverScan.Source.shared(42L);
        int left = 0, all = 0;
        for (int[] a : AT) {
            ColumnSampler cs = new ColumnSampler(src);
            cs.prepareRivers(a[0] - 80, a[1] - 80, a[0] + 80, a[1] + 80);
            List<double[]> pieces = cs.debugSegments();
            for (int tz = (a[1] - 80) >> 4; tz <= (a[1] + 80) >> 4; tz++) for (int tx = (a[0] - 80) >> 4; tx <= (a[0] + 80) >> 4; tx++) {
                boolean[] in = new boolean[pieces.size()];
                int last = -1;
                for (int i : cs.close(tx, tz)) {
                    assertTrue(i > last, "in their order");
                    in[last = i] = true;
                }
                left += in.length;
                for (int i = 0; i < in.length; i++) {
                    if (in[i]) { all++; continue; }
                    double[] s = pieces.get(i);
                    for (int k = 0; k < 256; k += 15) { // the corners and one diagonal
                        double px = tx * 16 + (k & 15) + 0.5, pz = tz * 16 + (k >> 4) + 0.5, dx = s[2] - s[0], dz = s[3] - s[1];
                        double t = Math.max(0, Math.min(1, ((px - s[0]) * dx + (pz - s[1]) * dz) / Math.max(1e-9, dx * dx + dz * dz)));
                        double d = Math.hypot(s[0] + dx * t - px, s[1] + dz * t - pz), hw = s[6] + (s[7] - s[6]) * t;
                        assertTrue(d - Math.max(1, hw + ColumnSampler.LOW_BAY_MAX) >= ColumnSampler.BANK_REACH, "piece " + i + " is in reach of " + px + " " + pz);
                    }
                }
            }
        }
        assertTrue(all < 0.7 * left, all + " of " + left + " pieces looked at");
    }
}
