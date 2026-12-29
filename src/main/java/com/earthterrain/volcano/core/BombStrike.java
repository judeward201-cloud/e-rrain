package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Simplex;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * What a volcanic bomb does to the blocks where it comes down (G4.1.1.10): a small ragged pit, its glowing rock in it, stones thrown round, fires. Where a
 * build must be spared ({@link Kind#SPARED}) near the pit nothing changes at all. Laid a few blocks a tick; blocks are looked at again then.
 */
public final class BombStrike {
    /** {@code SOFT}: air's place can be taken, such as grass; {@code SOLID}: can be dug; {@code HARD}: stays; {@code SPARED}: a build that must stay. */
    public enum Kind { AIR, SOFT, SOLID, WATER, HARD, SPARED }

    public enum Put { NOTHING, HOT, ROCK, FIRE }

    public interface Blocks {
        Kind kind(int x, int y, int z);

        void put(int x, int y, int z, Put what);
    }

    /** Blocks beyond the pit where stones and fires land, and beyond those looked at for builds. */
    static final int ROUND = 4, BESIDE = 2;

    private record Change(int x, int y, int z, Put what) {}

    private final ArrayDeque<Change> left = new ArrayDeque<>();
    /** Places that will be empty, and those that will hold a stone. */
    private final Set<Long> dug = new HashSet<>(), taken = new HashSet<>();

    /** x, y, z: the block it hit. {@code fires}: whether it may set fire to things. */
    public BombStrike(Blocks b, int x, int y, int z, double size, long seed, boolean fires) {
        double r = pit(size), deep = 0.6 * r + 0.3;
        int far = (int) Math.ceil(r) + ROUND + BESIDE;
        boolean wet = b.kind(x, y, z) == Kind.WATER;
        if (wet) return;
        for (int j = -far; j <= far; j++) for (int i = -far; i <= far; i++) for (int h = -far; h <= far; h++) {
            Kind k = b.kind(x + i, y + h, z + j);
            if (k == Kind.SPARED) return;
            // A pit beside a stream would let it out.
            wet |= k == Kind.WATER && Math.max(Math.abs(i), Math.abs(j)) <= r + 2;
        }
        int w = (int) Math.ceil(r);
        if (!wet && b.kind(x, y, z) != Kind.HARD) for (int h = w; h >= -w; h--) for (int j = -w; j <= w; j++) for (int i = -w; i <= w; i++) {
            double rough = 0.25 * EruptionClock.random(Simplex.mix(seed + i * 31L + j * 1009L), 0), v = h > 0 ? h / (r + 1) : (h - 0.3) / deep;
            Kind k = b.kind(x + i, y + h, z + j);
            if ((i * i + j * j) / (r * r) + v * v > 1 - rough || k != Kind.SOLID && k != Kind.SOFT) continue;
            left.add(new Change(x + i, y + h, z + j, Put.NOTHING));
            dug.add(key(x + i, y + h, z + j));
        }
        // The rock itself: one block, or a few with the big ones.
        int[][] parts = {{0, 0}, {1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        int n = size < 0.9 ? 1 : size < 1.4 ? 3 : 5;
        for (int k = 0; k < n; k++) lie(b, x + parts[k][0], y, z + parts[k][1], w + 2, k == 0 || k == 3 ? Put.HOT : Put.ROCK);
        if (n == 5) lie(b, x, y, z, w + 2, Put.ROCK);
        for (int k = 0; k < 2 + (int) (2 * size); k++) round(b, x, y, z, r, seed + 7 * k, Put.ROCK);
        if (fires) for (int k = 0; k < 2 + (int) (3 * size); k++) round(b, x, y, z, r, seed + 1000 + 7 * k, Put.FIRE);
    }

    /** Radius of the pit of a bomb. */
    static double pit(double size) {
        return 1 + 1.4 * size;
    }

    private void round(Blocks b, int x, int y, int z, double r, long seed, Put what) {
        long s = Simplex.mix(seed);
        double a = 2 * Math.PI * EruptionClock.random(s, 0), d = r + 0.5 + (ROUND - 1.5) * EruptionClock.random(s, 1);
        lie(b, x + (int) Math.round(Math.cos(a) * d), y, z + (int) Math.round(Math.sin(a) * d), ROUND, what);
    }

    /** Puts something on the highest ground of a column near y, if there is room on it. */
    private void lie(Blocks b, int x, int y, int z, int reach, Put what) {
        for (int h = y + reach; h >= y - reach; h--) {
            Kind k = taken.contains(key(x, h, z)) ? Kind.SOLID : dug.contains(key(x, h, z)) ? Kind.AIR : b.kind(x, h, z);
            if (k == Kind.AIR || k == Kind.SOFT) continue;
            if (k == Kind.WATER || h == y + reach) return;
            left.add(new Change(x, h + 1, z, what));
            if (what != Put.FIRE) taken.add(key(x, h + 1, z));
            return;
        }
    }

    private static long key(int x, int y, int z) {
        return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
    }

    /** Changes at most so many blocks; returns how many. */
    public int lay(Blocks b, int budget) {
        int n = 0;
        while (n < budget && !left.isEmpty()) {
            Change c = left.poll();
            Kind k = b.kind(c.x, c.y, c.z);
            if (k != Kind.SOFT && k != (c.what == Put.NOTHING ? Kind.SOLID : Kind.AIR)) continue;
            b.put(c.x, c.y, c.z, c.what);
            n++;
        }
        return n;
    }

    public boolean done() {
        return left.isEmpty();
    }
}
