package com.earthterrain.slide.run;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.slide.core.MudRun;
import com.earthterrain.slide.core.Slides;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The ground round a slide as it is in the world now (G4.3.4): heights, water and builds of all loaded chunks, a few chunks a tick on the server
 * thread; then read by the thread that works the slide out. Where nothing is loaded the generator says how the land lies.
 */
final class SlideScan {
    /** Side of the largest grid a slide is worked out on (blocks), and how far slides keep away from builds. */
    static final int SIDE = 1024;
    static final int CLEAR = 4;
    private static final int EACH_TICK = 8;

    private record Seen(short[] top, BitSet water, BitSet built) {}

    private final Map<Long, Seen> chunks = new HashMap<>();
    private final int cx0, cz0, side;
    /** Builds keep the slide away; else only water does. */
    private final boolean clear;
    private int next;

    SlideScan(Slides.Slide s, boolean clear) {
        side = SIDE / 16 + SIDE / 32; // the grid lies downhill of the slide, whichever way that is
        cx0 = Math.floorDiv((int) s.x(), 16) - side / 2;
        cz0 = Math.floorDiv((int) s.z(), 16) - side / 2;
        this.clear = clear;
    }

    /** Looks at some more chunks. True when all have been seen. */
    boolean step(SlideBlocks blocks) {
        for (int n = 0; n < EACH_TICK && next < side * side; next++) {
            int cx = cx0 + next % side, cz = cz0 + next / side;
            if (!blocks.ready(cx, cz)) continue;
            n++;
            Seen v = new Seen(new short[256], new BitSet(), new BitSet());
            for (int k = 0; k < 256; k++) {
                SlideBlocks.Look l = blocks.look(cx << 4 | k & 15, cz << 4 | k >> 4);
                v.top[k] = (short) l.top();
                if (l.water()) v.water.set(k);
                if (l.built()) v.built.set(k);
            }
            chunks.put(key(cx, cz), v);
        }
        return next == side * side;
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xffffffffL;
    }

    private boolean built(int x, int z) {
        Seen v = chunks.get(key(x >> 4, z >> 4));
        return v != null && v.built.get((z & 15) << 4 | x & 15);
    }

    private boolean builtNear(int x, int z, int far) {
        for (int j = -far; j <= far; j += 2) for (int i = -far; i <= far; i += 2) if (built(x + i, z + j) || built(x + i + 1, z + j)) return true;
        return false;
    }

    /** The slide without the cells on which something is built; null if nothing is left. */
    Slides.Slide clear(Slides.Slide s) {
        if (!clear) return s;
        List<Slides.Cell> left = new ArrayList<>();
        int size = s.cellSize();
        for (Slides.Cell c : s.cells()) {
            boolean free = true;
            for (int z = -8; z < size + 8 && free; z++) for (int x = -8; x < size + 8 && free; x++) free = !built(c.i() * size + x, c.j() * size + z);
            if (free) left.add(c);
        }
        return left.isEmpty() ? null : new Slides.Slide(List.copyOf(left), size, s.trigger(), s.wet());
    }

    /** The land for {@link MudRun}. One thread. */
    MudRun.Land land(ColumnSampler sampler) {
        return new MudRun.Land() {
            private final Map<Long, Seen> made = new HashMap<>(chunks);

            private Seen at(int x, int z) {
                return made.computeIfAbsent(key(x >> 4, z >> 4), k -> make(x >> 4, z >> 4));
            }

            private Seen make(int cx, int cz) {
                Seen v = new Seen(new short[256], new BitSet(), new BitSet());
                ColumnSampler.Column c = new ColumnSampler.Column();
                int x0 = cx << 4, z0 = cz << 4;
                sampler.prepareRivers(x0, z0, x0 + 15, z0 + 15);
                // One column for each cell of 2 x 2 will do.
                for (int z = 0; z < 16; z += 2) for (int x = 0; x < 16; x += 2) {
                    sampler.sample(x0 + x, z0 + z, c);
                    for (int k = 0; k < 4; k++) {
                        int at = z + (k >> 1) << 4 | x + (k & 1);
                        v.top[at] = (short) c.surfaceY;
                        if (c.waterTop > c.surfaceY) v.water.set(at);
                    }
                }
                return v;
            }

            @Override
            public int height(int x, int z) {
                return at(x, z).top[(z & 15) << 4 | x & 15];
            }

            @Override
            public boolean firm(int x, int z) {
                return at(x, z).water.get((z & 15) << 4 | x & 15) || clear && builtNear(x, z, CLEAR);
            }
        };
    }
}
