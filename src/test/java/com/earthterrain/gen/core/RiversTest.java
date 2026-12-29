package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The river-network level solver: no uphill water, one level per node, never above the ground cap. */
class RiversTest {
    private static final int P = 4, KP = P + 1;

    private static double[] lengths(int edges, double l) {
        double[] len = new double[edges * P];
        java.util.Arrays.fill(len, l);
        return len;
    }

    private static void assertNetwork(int[] next, double[] cap, double[] lv) {
        for (int e = 0; e < next.length; e++) {
            for (int k = 0; k <= P; k++) assertTrue(lv[e * KP + k] <= cap[e * KP + k] + 1e-9, "above cap at " + e + "/" + k);
            for (int k = 0; k < P; k++) assertTrue(lv[e * KP + k + 1] <= lv[e * KP + k] + 1e-9, "uphill in edge " + e);
            if (next[e] >= 0) assertEquals(lv[next[e] * KP], lv[e * KP + P], 1e-9, "edge " + e + " ends off its node");
        }
    }

    @Test
    void ridgeInTheWayIsCutThroughNotClimbed() {
        // One river, two edges: ground falls to 100, rises over a ridge to 140, then falls to 90.
        int[] next = {1, -1};
        double[] cap = {130, 115, 100, 120, 140, 140, 130, 110, 95, 90};
        double[] lv = Rivers.solve(next, cap, lengths(2, 10), P, 10, 100);
        assertNetwork(next, cap, lv);
        assertEquals(100, lv[KP], 1e-9, "water stays at the dip level through the ridge");
    }

    @Test
    void tributaryComesDownToTheRiverItJoins() {
        // Edge 0 (main) and edge 1 (high side stream) both flow into edge 2, which starts low.
        int[] next = {2, 2, -1};
        double[] cap = {
                60, 58, 56, 54, 52,
                112, 112, 112, 112, 112,
                40, 38, 36, 34, 32};
        double[] lv = Rivers.solve(next, cap, lengths(3, 10), P, 10, 100);
        assertNetwork(next, cap, lv);
        assertEquals(40, lv[1 * KP + P], 1e-9, "side stream ends at the river's level");
    }

    @Test
    void steepDropIsSpreadUpstreamWithinTheCutLimit() {
        int[] next = {-1};
        double[] cap = {100, 100, 100, 100, 80};
        double[] lv = Rivers.solve(next, cap, lengths(1, 5), P, 1.0, 8);
        assertNetwork(next, cap, lv);
        assertEquals(92, lv[3], 1e-9, "next to the drop: lowered, but at most maxCut below the ground");
        assertEquals(97, lv[2], 1e-9, "further up: at most maxSlope per block above the point below");
        assertEquals(100, lv[1], 1e-9, "far enough up: untouched");
    }

    /** G1.9.40: ground falling 60 blocks over 40 left 24 of them in the last 5 blocks, as steps of 3 and more. */
    @Test
    void groundTooSteepForTheCutLimitIsCutDeeperToAnEvenFall() {
        int[] next = {-1};
        double[] cap = {160, 160, 156, 135, 111}, len = lengths(1, 5);
        double[] old = Rivers.solve(next, cap, len, P, 0.8, 8);
        assertEquals(16, old[3] - old[4], 1e-9, "all that maxCut leaves falls in one piece");
        double[] lv = Rivers.solve(next, cap, len, P, 0.8, 8, null, null, 1.6, 24);
        assertNetwork(next, cap, lv);
        assertEquals(1.6 * 5, lv[3] - lv[4], 1e-9, "cut deeper, to the steepest fall");
        for (int k = 0; k < P; k++) assertTrue(lv[k] - lv[k + 1] <= Math.max(1.6 * 5, cap[k] - 24 - lv[k + 1]) + 1e-9, "piece " + k);
        double[] cliff = Rivers.solve(next, new double[]{160, 160, 160, 160, 100}, len, P, 0.8, 8, null, null, 1.6, 24);
        assertEquals(136, cliff[3], 1e-9, "never cut more than deepCut");
    }

    /** G1.9.43: a hillside falling 2.4 a block for 120 blocks took the whole 24-deep cut and was as steep as before, only in a trench. */
    @Test
    void longSteepHillsideIsNotCutToATrench() {
        int[] next = {1, 2, -1};
        double[] cap = new double[3 * KP], len = lengths(3, 10);
        for (int e = 0; e < 3; e++) for (int k = 0; k < KP; k++) cap[e * KP + k] = 100 + 24 * (P * (2 - e) + P - k) + (k % 2) * 6; // uneven ground
        double[] lv = Rivers.solve(next, cap, len, P, 0.8, 8, null, null, 1.6, 24);
        assertNetwork(next, cap, lv);
        double most = 0, was = 0;
        double[] shallow = Rivers.solve(next, cap, len, P, 0.8, 8);
        for (int e = 0; e < 3; e++) for (int k = 0; k < P; k++) {
            assertTrue(cap[e * KP + k] - lv[e * KP + k] <= 16, "cut " + (cap[e * KP + k] - lv[e * KP + k]) + " deep at " + e + "," + k);
            most = Math.max(most, lv[e * KP + k] - lv[e * KP + k + 1]);
            was = Math.max(was, shallow[e * KP + k] - shallow[e * KP + k + 1]);
        }
        assertTrue(most <= was + 1e-9, "no steeper than with the shallow cut: " + most + ", " + was);
        double rule = Rivers.HOPELESS, deepest = 0;
        try {
            Rivers.HOPELESS = 99;
            double[] trench = Rivers.solve(next, cap, len, P, 0.8, 8, null, null, 1.6, 24);
            for (int i = 0; i < cap.length; i++) deepest = Math.max(deepest, cap[i] - trench[i]);
        } finally {
            Rivers.HOPELESS = rule;
        }
        assertTrue(deepest > 22, "without the rule it is cut to the full depth: " + deepest);
    }
}
