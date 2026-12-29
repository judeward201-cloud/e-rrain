package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A plan river's cell a little under sea level gets a channel where the drawn ground stands above the water (G1.5.5.2.5): inside
 * a small pocket the river goes on, and at the coast it reaches the sea.
 */
@Tag("slow")
class RiverMouthTest {
    /** Whether water joins the two blocks inside a square of {@code reach} blocks round the first. */
    static boolean joined(long seed, int ax, int az, int bx, int bz, int reach) {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(seed));
        cs.smallRelief = false;
        ColumnSampler.Column col = new ColumnSampler.Column();
        int w = 2 * reach + 1, x0 = ax - reach, z0 = az - reach;
        boolean[] wet = new boolean[w * w];
        cs.prepareRivers(x0, z0, x0 + w - 1, z0 + w - 1);
        for (int z = 0; z < w; z++) for (int x = 0; x < w; x++) {
            cs.sample(x0 + x, z0 + z, col);
            wet[z * w + x] = col.waterTop > col.surfaceY;
        }
        int from = reach * w + reach, to = (bz - z0) * w + bx - x0;
        assertTrue(wet[from] && wet[to], "no water at the ends " + wet[from] + " " + wet[to]);
        ArrayDeque<Integer> open = new ArrayDeque<>();
        open.add(from);
        wet[from] = false;
        while (!open.isEmpty()) {
            int i = open.poll(), x = i % w, z = i / w;
            if (i == to) return true;
            for (int k = 0; k < 4; k++) {
                int xx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), zz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (xx < 0 || zz < 0 || xx >= w || zz >= w || !wet[zz * w + xx]) continue;
                wet[zz * w + xx] = false;
                open.add(zz * w + xx);
            }
        }
        return false;
    }

    /** A river about 45 wide was cut by 18 blocks of dry land where its cells lie 0.6 under sea level. */
    @Test
    void riverGoesOnThroughAPocketUnderSeaLevel() {
        assertTrue(joined(6686600550379519916L, -909, -11819, -873, -11759, 70), "the river is cut in two");
    }

    /** Plan rivers are drawn along their planned path. Before: 95% of its length, up to 20 blocks beside it. */
    @Test
    void planRiversKeepTheirBends() {
        double[] r = LeftoverDiag.region(RiverScan.Source.shared(8675309L), 0, 0);
        assertTrue(r[0] > 100, "plan river cells " + r[0]);
        assertTrue(r[2] > 0.975 * r[1], "drawn " + r[2] + " of " + r[1] + " blocks");
    }

    /** The river stopped behind some blocks of sand before the sea. */
    @Test
    void riverReachesTheSea() {
        assertTrue(joined(8675309L, -4227, 5039, -4223, 4985, 100), "the river doesn't reach the sea");
    }
}
