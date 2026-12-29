package com.earthterrain.weather.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Lets the weather move only onto terrain regions that are ready, without blocking and without flooding the region
 * generator (G2.1.13): after a long teleport the background grid needs ~25 regions, and asking for all of them at once
 * queued them ahead of the chunks the player was waiting for. Regions are requested nearest first, at most
 * {@link #MAX_OUTSTANDING} at a time. Pure Java; call from one thread.
 */
public final class RegionGate {
    /** Asks for region (rx, rz); returns a future that completes when it is ready (may already be done). */
    public interface Requester {
        CompletableFuture<?> request(int rx, int rz);
    }

    public static int MAX_OUTSTANDING = 2;

    private final Requester requester;
    private final int regionBlocks;
    private final Map<Long, CompletableFuture<?>> asked = new HashMap<>();
    private long target = Long.MIN_VALUE;

    public RegionGate(Requester requester, int regionBlocks) {
        this.requester = requester;
        this.regionBlocks = regionBlocks;
    }

    /**
     * True when every region touching the square [minX, maxX] × [minZ, maxZ] is ready. Otherwise asks for a few more
     * (nearest to the square's centre first) and returns false; call again on the next update.
     */
    public boolean ready(double minX, double minZ, double maxX, double maxZ) {
        int r0 = Math.floorDiv((int) Math.floor(minX), regionBlocks), r1 = Math.floorDiv((int) Math.floor(maxX), regionBlocks);
        int s0 = Math.floorDiv((int) Math.floor(minZ), regionBlocks), s1 = Math.floorDiv((int) Math.floor(maxZ), regionBlocks);
        long key = ((long) (r0 + r1) << 32) ^ ((s0 + s1) & 0xFFFFFFFFL);
        if (key != target) { asked.clear(); target = key; } // a new place: forget the old wishes
        double cx = (r0 + r1) / 2.0, cz = (s0 + s1) / 2.0;
        List<int[]> all = new ArrayList<>();
        for (int rz = s0; rz <= s1; rz++) for (int rx = r0; rx <= r1; rx++) all.add(new int[] {rx, rz});
        all.sort((a, b) -> Double.compare(d2(a, cx, cz), d2(b, cx, cz)));
        int outstanding = 0;
        for (CompletableFuture<?> f : asked.values()) if (!f.isDone()) outstanding++;
        boolean allDone = true;
        for (int[] r : all) {
            long k = ((long) r[0] << 32) ^ (r[1] & 0xFFFFFFFFL);
            CompletableFuture<?> f = asked.get(k);
            if (f == null) {
                if (outstanding >= MAX_OUTSTANDING) { allDone = false; continue; }
                f = requester.request(r[0], r[1]);
                asked.put(k, f);
                if (!f.isDone()) outstanding++;
            }
            if (!f.isDone()) allDone = false;
        }
        return allDone;
    }

    private static double d2(int[] r, double cx, double cz) {
        return (r[0] - cx) * (r[0] - cx) + (r[1] - cz) * (r[1] - cz);
    }
}
