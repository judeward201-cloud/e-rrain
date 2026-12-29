package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;
import java.util.Arrays;

/** A box of the world with a river put into it the way {@link CaveCarver#carveRiver} does, in {@link CaveRiver}'s codes (rock is SOLID). */
final class RiverWorld {
    static final byte LAVA = 9;

    interface Ground {
        /** Fills a column from y = lo up with SOLID, AIR (caves too) and WATER; returns the highest solid block. */
        int fill(int x, int z, int lo, byte[] out);
    }

    final CaveRiver river;
    final CaveRiverTest.Blocks b;

    RiverWorld(CaveRiver r, int x0, int z0, int x1, int z1, Ground g) {
        river = r;
        b = new CaveRiverTest.Blocks(x0, z0, x1 - x0 + 1, z1 - z0 + 1, r.lo - 1, r.hi - r.lo + 4);
        CaveRiver.Reader rd = r.reader();
        byte[] col = new byte[b.h];
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
            Arrays.fill(col, CaveRiver.AIR);
            int top = g.fill(x, z, b.lo, col);
            if (rd.column(x, z)) rd.place(-500, top, new CaveRiver.Blocks() {
                @Override
                public boolean open(int y) {
                    return col[y - b.lo] >= CaveRiver.AIR;
                }

                @Override
                public void put(int y, byte what) {
                    col[y - b.lo] = what;
                }
            });
            for (int y = 0; y < b.h; y++) b.set(x, b.lo + y, z, col[y]);
        }
    }

    /** All of a river on made-up ground. */
    static RiverWorld whole(CaveRiver r, Ground g) {
        CaveRiverTest.Blocks a = new CaveRiverTest.Blocks(r);
        return new RiverWorld(r, a.x0, a.z0, a.x0 + a.w - 1, a.z0 + a.d - 1, g);
    }

    /** The sinkhole and the stream that runs into it on real ground, without caves. */
    static RiverWorld arm(CaveRiver r, ColumnSampler cs) {
        SinkStream f = r.feed;
        ColumnSampler.Column c = new ColumnSampler.Column();
        cs.prepareRivers(f.x0, f.z0, f.x0 + f.w, f.z0 + f.d);
        return new RiverWorld(r, f.x0, f.z0, f.x0 + f.w - 1, f.z0 + f.d - 1, (x, z, lo, out) -> {
            cs.sample(x, z, c);
            for (int k = 0; k < out.length; k++) {
                int y = lo + k;
                out[k] = c.gap(y) ? CaveRiver.AIR : y <= c.surfaceY ? CaveRiver.SOLID : y <= Math.max(c.waterTop, c.fallTop) ? CaveRiver.WATER : CaveRiver.AIR;
            }
            return c.surfaceY;
        });
    }

    /** Null, or what is wrong with the side arm: water that would run, or a channel that doesn't reach the stream. */
    String armWrong() {
        SinkStream f = river.feed;
        int[] dx = {1, -1, 0, 0}, dz = {0, 0, 1, -1};
        java.util.HashSet<Integer> reached = new java.util.HashSet<>();
        java.util.ArrayDeque<int[]> todo = new java.util.ArrayDeque<>();
        int fx = river.headX + f.axisX * SinkStream.MOUTH, fz = river.headZ + f.axisZ * SinkStream.MOUTH;
        if (b.at(fx - f.axisX, f.level, fz - f.axisZ) != CaveRiver.FLOW) return "no fall at the mouth";
        for (int z = f.z0 + 1; z < f.z0 + f.d - 1; z++) for (int x = f.x0 + 1; x < f.x0 + f.w - 1; x++) for (int y = f.level - 6; y <= f.level + 8 && y < b.lo + b.h; y++) {
            if (b.at(x, y, z) != CaveRiver.WATER) continue;
            boolean mine = f.touches(x, z);
            if (mine && b.at(x, y - 1, z) != CaveRiver.WATER && !CaveRiverTest.solid(b.at(x, y - 1, z))) return "open below at " + x + " " + y + " " + z;
            for (int k = 0; k < 4; k++) {
                // The stream's own steps are not ours to judge.
                if (!mine && !f.touches(x + dx[k], z + dz[k])) continue;
                if (b.at(x + dx[k], y, z + dz[k]) == CaveRiver.AIR) return "open side at " + x + " " + y + " " + z;
            }
        }
        // From the mouth up the channel to the stream, over still water of one level.
        todo.add(new int[]{fx, fz});
        while (!todo.isEmpty()) {
            int[] p = todo.poll();
            if (p[0] < f.x0 || p[1] < f.z0 || p[0] >= f.x0 + f.w || p[1] >= f.z0 + f.d) continue;
            if (b.at(p[0], f.level, p[1]) != CaveRiver.WATER || !reached.add((p[1] - f.z0) * f.w + p[0] - f.x0)) continue;
            if (!f.touches(p[0], p[1])) return null;
            for (int k = 0; k < 4; k++) todo.add(new int[]{p[0] + dx[k], p[1] + dz[k]});
        }
        return "the channel doesn't reach the stream";
    }
}
