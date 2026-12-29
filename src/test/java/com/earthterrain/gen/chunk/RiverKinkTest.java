package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import org.junit.jupiter.api.Test;

/**
 * Region river paths bend smoothly: the valley-floor snap must not zigzag them. Moving each point between two nodes
 * sideways on its own made 23.7% of the bends inside a river cell sharper than 40 degrees on seed 8675309 region 0,0
 * (the plain meander warp: 14.7%); moving them together as one bulge: ~9%.
 */
class RiverKinkTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    static double turn(double[] p, int a, int b, int c) {
        double ux = p[b] - p[a], uz = p[b + 1] - p[a + 1], vx = p[c] - p[b], vz = p[c + 1] - p[b + 1];
        double lu = Math.hypot(ux, uz), lv = Math.hypot(vx, vz);
        if (lu < 1e-6 || lv < 1e-6) return 0;
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (ux * vx + uz * vz) / (lu * lv)))));
    }

    @Test
    void riverCellsHaveFewSharpBends() {
        RegionMaps m = SRC.region(0, 0);
        RiverNetwork net = new ColumnSampler(SRC).network(m);
        int kp = RiverNetwork.PIECES + 1, n = 0, sharp = 0;
        for (int e = 0; e < net.edges(); e++) {
            if (net.plan[e]) continue;
            int o = e * 2 * kp;
            for (int k = 1; k < RiverNetwork.PIECES; k++) {
                n++;
                if (turn(net.path, o + 2 * k - 2, o + 2 * k, o + 2 * k + 2) > 40) sharp++;
            }
        }
        double share = (double) sharp / n;
        assertTrue(n > 1000, "bends " + n);
        assertTrue(share < 0.12, String.format("%.1f%% of bends sharper than 40 degrees", 100 * share));
    }

    /** Bends at the nodes, along the main river: 47% are sharper than 40 degrees without the smoothing (G1.5.5.9). */
    @Test
    void riversBendSmoothlyThroughNodes() {
        double after = nodeShare();
        assertTrue(after < 0.12, String.format("%.1f%% of node bends sharper than 40 degrees", 100 * after));
    }

    static double nodeShare() {
        RegionMaps m = SRC.region(0, 0);
        RiverNetwork net = new ColumnSampler(SRC).network(m);
        int kp = RiverNetwork.PIECES + 1, n = 0, sharp = 0;
        int[] up = RiverNetwork.mainUpstream(m, net);
        for (int e = 0; e < net.edges(); e++) {
            if (net.plan[e] || up[e] < 0 || net.plan[up[e]]) continue;
            int o = e * 2 * kp, u = up[e] * 2 * kp + 2 * (RiverNetwork.PIECES - 1);
            n++;
            if (turn(net.path, u, o, o + 2) > 40) sharp++;
        }
        assertTrue(n > 300, "nodes " + n);
        return (double) sharp / n;
    }
}
