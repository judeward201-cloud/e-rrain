package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Groundwater (G1.6.3): what an open block underground holds. Plain Java, thread-safe, and a function of the seed and the place only, never of
 * what is a cave there, so everything that digs agrees in any chunk order.
 *
 * <p>The ground is divided into pockets, areas about {@link #CELL} blocks wide with winding borders. In each, every cave storey can hold one
 * layer of water between a tight floor and a flat level, worked out from the simulated land over it: how low the ground drains it, rain, rivers and
 * lakes, and what rock it is. A dry block beside or under another pocket's water stays rock ({@link #ROCK}), so no water has an open side.
 */
public final class Aquifers {
    /** What a block that may be dug becomes. ROCK: it is left alone. */
    public static final byte AIR = 0, WATER = 1, LAVA = 2, ROCK = 3;

    static final int CELL = 192;
    /** Thickest wall between pockets, so how far a block looks to its sides and up. */
    public static final int WALL = 2;
    /** Levels are multiples of this, so that neighbouring pockets often share one. */
    static final int ROUND = 6;
    /** Water stays this far under the lowest ground over its pocket. */
    static final int UNDER = 12;
    /** Blocks between the looked-at columns of the land over a pocket. */
    private static final int LOOK = 24;
    /** Lowest floor of a layer (lava fills caves up to {@link CaveCarver#LAVA_TOP}), and depth under which volcanic rock has lava. */
    private static final int LOWEST = CaveCarver.LAVA_TOP + 14, HOT = -180;
    private static final int SEA = ColumnSampler.SEA_TOP;
    /** Least fill that leaves a pool. */
    private static final double DRY = 0.16;

    /** Tools and tests turn it off to compare. */
    public static volatile boolean ENABLED = true;

    /** One layer: blocks floor (give or take {@link Aquifers#wobble}) to level hold {@code kind}. */
    record Layer(int floor, int level, byte kind) {}

    /** A pocket: its middle, its layers from the bottom up, and for tools the numbers behind them. */
    record Pocket(double x, double z, Layer[] layers, double rain, double wet, int outlet, double table) {}

    private final RegionSource rm;
    private final CaveField field;
    private final CaveEntrances entrances;
    private final CaveRivers rivers;
    private final long seed;
    private final Simplex noise;
    private final ConcurrentHashMap<Long, Pocket> pockets = new ConcurrentHashMap<>();

    /** @param entrances and {@code rivers} are kept dry; either may be null */
    public Aquifers(RegionSource rm, CaveField field, CaveEntrances entrances, CaveRivers rivers) {
        this.rm = rm; this.field = field; this.entrances = entrances; this.rivers = rivers;
        seed = rm.seed();
        noise = new Simplex(seed ^ 0xAC01FE2L);
    }

    // ---- pockets ----

    private double middleX(int cx, int cz) {
        return (cx + 0.5 + 0.6 * (Simplex.hash01(seed ^ 0xAC01L, cx, cz) - 0.5)) * CELL;
    }

    private double middleZ(int cx, int cz) {
        return (cz + 0.5 + 0.6 * (Simplex.hash01(seed ^ 0xAC02L, cx, cz) - 0.5)) * CELL;
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    /** The cell of the pocket a column belongs to: the nearest middle, seen through winding noise. */
    long cellAt(int x, int z) {
        double wx = x + 22 * noise.noise(x / 70.0, z / 70.0) + 3 * noise.noise(x / 11.0, z / 11.0 + 60);
        double wz = z + 22 * noise.noise(x / 70.0 + 90, z / 70.0) + 3 * noise.noise(x / 11.0 + 30, z / 11.0);
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        double best = Double.MAX_VALUE;
        long at = 0;
        for (int j = cz - 1; j <= cz + 1; j++) for (int i = cx - 1; i <= cx + 1; i++) {
            double dx = middleX(i, j) - wx, dz = middleZ(i, j) - wz, d = dx * dx + dz * dz;
            if (d < best) { best = d; at = key(i, j); }
        }
        return at;
    }

    Pocket pocket(long cell) {
        Pocket p = pockets.get(cell);
        if (p != null) return p;
        if (pockets.size() > 20000) pockets.clear();
        p = make((int) (cell >> 32), (int) cell);
        pockets.put(cell, p);
        return p;
    }

    /** How much water each rock lets through and holds. */
    static double porosity(int rock) {
        return switch (rock) {
            case RockField.CHALK, RockField.LIMESTONE -> 1;
            case RockField.SANDSTONE -> 0.85;
            case RockField.VOLCANIC -> 0.55;
            case RockField.BASEMENT -> 0.4;
            default -> 0.3; // shale
        };
    }

    private Pocket make(int cx, int cz) {
        double mx = middleX(cx, cz), mz = middleZ(cx, cz);
        long me = key(cx, cz);
        // The land over the pocket: every looked-at column in it or next to one in it. A pocket lies within one cell of its own.
        int n = 3 * CELL / LOOK + 1, x0 = (cx - 1) * CELL, z0 = (cz - 1) * CELL;
        boolean[] in = new boolean[n * n];
        for (int i = 0; i < n * n; i++) in[i] = cellAt(x0 + i % n * LOOK, z0 + i / n * LOOK) == me;
        ColumnSampler cs = new ColumnSampler(rm);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int count = 0, water = 0, low = Integer.MAX_VALUE;
        double rain = 0, height = 0;
        for (int i = 0; i < n * n; i++) {
            boolean near = false;
            for (int dz = -1; dz <= 1 && !near; dz++) for (int dx = -1; dx <= 1 && !near; dx++) {
                int a = i % n + dx, b = i / n + dz;
                near = a >= 0 && b >= 0 && a < n && b < n && in[b * n + a];
            }
            if (!near) continue;
            int x = x0 + i % n * LOOK, z = z0 + i / n * LOOK;
            cs.prepareRivers(x, z, x, z);
            cs.sample(x, z, c);
            boolean w = c.waterTop > c.groundY();
            int top = w ? c.waterTop : c.groundY();
            low = Math.min(low, top);
            count++;
            height += top;
            rain += c.rain;
            if (w || c.river || c.lake || c.waterBeside != Integer.MIN_VALUE) water++;
        }
        if (count == 0) return new Pocket(mx, mz, new Layer[0], 0, 0, 0, 0);
        rain /= count; height /= count;
        double wet = Math.min(1, 6.0 * water / count);
        // What reaches the rock: rain, or what a river, lake or the sea leaks into it.
        double feed = Math.max(Grid.smoothstep(0.15, 0.5, rain), 0.9 * wet);
        // Away from water the table falls towards sea level under high ground, and further where it is dry.
        double hill = Math.max(0, low - SEA), away = SEA + 0.25 * feed * hill - 170 * (1 - feed);
        double table = away + (low - away) * wet;
        int most = (int) Math.floor(Math.min(table, low - UNDER));
        double steep = Grid.smoothstep(30, 180, height - low);

        RockField rocks = new RockField(rm.noise());
        int ix = (int) Math.floor(mx), iz = (int) Math.floor(mz);
        double drift = field.drift(mx, mz);
        Layer[] out = new Layer[16];
        int m = 0;
        for (int k = Math.floorDiv(LOWEST, CaveField.STOREY); k * CaveField.STOREY - 80 < most && m < out.length; k++) {
            double s = k * (double) CaveField.STOREY + drift, porous = 0;
            int hot = 0;
            for (int q = 0; q < 5; q++) {
                rocks.column(ix + (q == 1 ? 50 : q == 2 ? -50 : 0), iz + (q == 3 ? 50 : q == 4 ? -50 : 0));
                int r = rocks.rock((int) s - 12);
                porous += porosity(r) / 5;
                if (r == RockField.VOLCANIC) hot++;
            }
            double own = Simplex.hash01(seed ^ 0xAC03L + k, cx, cz);
            if (s < HOT && hot >= 3) {
                int level = round(s - 14 + 10 * own), floor = Math.max(LOWEST, level - 6);
                if (own < 0.6 && level > floor + 1 && level < most) out[m++] = new Layer(floor, level, LAVA);
                continue;
            }
            double fill = porous * feed * (1 - 0.6 * steep) * (1 - 0.4 * Grid.smoothstep(40, 520, table - s)) + 0.3 * (own - 0.5);
            if (fill < DRY) continue;
            fill = Math.min(1, fill);
            int want = round(s - 20 + 26 * fill), floor = Math.max(LOWEST, want - (int) (9 + 20 * fill)), level = Math.min(want, most);
            if (level > floor + 3) out[m++] = new Layer(floor, level, WATER);
        }
        return new Pocket(mx, mz, java.util.Arrays.copyOf(out, m), rain, wet, low, table);
    }

    private static int round(double y) {
        return (int) Math.floor(y / ROUND) * ROUND;
    }

    /** A layer's floor is this much higher here: uneven, not a flat sheet. */
    private int wobble(int x, int z) {
        return (int) Math.round(1.5 + 1.8 * noise.noise(x / 13.0 - 40, z / 13.0));
    }

    /** The layer a block of the pocket lies in, or null. */
    private static Layer layer(Pocket p, int wobble, int y) {
        for (Layer l : p.layers) if (y <= l.level) return y >= l.floor + wobble ? l : null;
        return null;
    }

    // ---- chunks ----

    /** Boxes kept dry in the chunks that know of them: {x0, y0, z0, x1, y1, z1}, and the box of the whole structure ({@link Chunk}). */
    public record DryBox(int[] piece, int[] whole, int round) {
        /** Blocks round a piece that stay dry too; more round one whose surroundings are dug out ({@code StructureGround.REACH}). */
        public static final int ROUND_IT = 2;

        public DryBox(int[] piece, int[] whole) {
            this(piece, whole, ROUND_IT);
        }

        /** A structure is known in every chunk its whole box touches; elsewhere its pieces count for nothing, so that all chunks agree. */
        boolean holds(int x, int y, int z) {
            int cx = x & ~15, cz = z & ~15;
            return x >= piece[0] - round && x <= piece[3] + round && y >= piece[1] - round && y <= piece[4] + round
                    && z >= piece[2] - round && z <= piece[5] + round
                    && whole[3] >= cx && whole[0] <= cx + 15 && whole[5] >= cz && whole[2] <= cz + 15;
        }
    }

    /** Highest level any groundwater or lava reaches at a column; {@link Integer#MIN_VALUE}: none. */
    public int highest(int x, int z) {
        if (!ENABLED) return Integer.MIN_VALUE;
        Layer[] l = pocket(cellAt(x, z)).layers;
        return l.length == 0 ? Integer.MIN_VALUE : l[l.length - 1].level;
    }

    public Chunk chunk(int x0, int z0, List<DryBox> boxes) {
        return new Chunk(x0, z0, boxes);
    }

    /** An entrance and the layer its cave lies in (null: none), whose water its lower end may hold. */
    private record Way(CaveEntrances.Entrance e, int lo, int hi, Layer end) {}

    /** The answers for one chunk. Not thread-safe. */
    public final class Chunk {
        private static final int W = 16 + 2 * WALL;
        private final int x0, z0;
        private final Pocket[] at = new Pocket[W * W];
        private final byte[] wobble = new byte[W * W];
        /** Per column: blocks of wall it leaves, and whether all columns in that reach have the same layers and floor. */
        private final byte[] wall = new byte[W * W];
        private final int lo, hi;
        private final List<DryBox> boxes;
        private Way[] ways;
        private boolean riverAsked;
        /** Per column the heights a cave river keeps dry, null: none near. */
        private int[] riverLo, riverHi;

        private Chunk(int x0, int z0, List<DryBox> boxes) {
            this.x0 = x0; this.z0 = z0; this.boxes = boxes;
            int a = Integer.MAX_VALUE, b = Integer.MIN_VALUE;
            long last = 0;
            Pocket p = null;
            if (ENABLED) for (int i = 0; i < W * W; i++) {
                int x = x0 - WALL + i % W, z = z0 - WALL + i / W;
                long cell = cellAt(x, z);
                if (p == null || cell != last) { p = pocket(cell); last = cell; }
                at[i] = p;
                wobble[i] = (byte) wobble(x, z);
                wall[i] = (byte) (noise.noise(x / 9.0 + 20, z / 9.0) > -0.3 ? 2 : 1);
                if (p.layers.length > 0) {
                    a = Math.min(a, p.layers[0].floor - 4);
                    b = Math.max(b, p.layers[p.layers.length - 1].level);
                }
            }
            lo = a; hi = b;
        }

        /** What an open block becomes; (x, z) in the chunk. */
        public byte at(int x, int y, int z) {
            if (y <= CaveCarver.LAVA_TOP) return LAVA;
            if (y < lo || y > hi) return AIR;
            int i = (z - z0 + WALL) * W + x - x0 + WALL;
            byte me = held(i, x, y, z);
            if (me == WATER) return WATER;
            for (int d = 1; d <= wall[i]; d++) {
                if (other(me, held(i, x, y + d, z)) || other(me, held(i + d, x + d, y, z)) || other(me, held(i - d, x - d, y, z))
                        || other(me, held(i + d * W, x, y, z + d)) || other(me, held(i - d * W, x, y, z - d))) return ROCK;
            }
            return me == LAVA && held(i, x, y - 1, z) == WATER ? ROCK : me;
        }

        /** Whether rock here may be cleared to air for a structure's cavern: not beside groundwater, and not round a cave river, which is cut before. */
        public boolean mayClear(int x, int y, int z) {
            if (at(x, y, z) != AIR) return false;
            if (rivers == null) return true;
            if (!riverAsked) askRiver();
            int i = (z - z0 + WALL) * W + x - x0 + WALL;
            return riverLo == null || y < riverLo[i] || y > riverHi[i];
        }

        /** Dry blocks make way for water and lava, lava for water. */
        private static boolean other(byte me, byte there) {
            return there != AIR && there != me;
        }

        /** Water, lava or air by position, before walls. */
        private byte held(int i, int x, int y, int z) {
            Pocket p = at[i];
            if (p.layers.length == 0) return AIR;
            Layer l = layer(p, wobble[i], y);
            if (l == null) return AIR;
            for (DryBox b : boxes) if (b.holds(x, y, z)) return AIR;
            if (rivers != null) {
                if (!riverAsked) askRiver();
                if (riverLo != null && y >= riverLo[i] && y <= riverHi[i]) return AIR;
            }
            if (entrances != null) {
                if (ways == null) askEntrances();
                for (Way w : ways) {
                    if (y < w.lo || y > w.hi || w.end != null && w.end.level == l.level && w.end.kind == l.kind) continue;
                    if (CaveEntrances.within(w.e, x, y, z, WALL + 1)) return AIR;
                }
            }
            return l.kind;
        }

        private void askEntrances() {
            List<CaveEntrances.Entrance> near = entrances.near(x0, z0);
            ways = new Way[near.size()];
            for (int k = 0; k < ways.length; k++) {
                CaveEntrances.Entrance e = near.get(k);
                int[] span = CaveEntrances.span(e), end = CaveEntrances.end(e);
                ways[k] = new Way(e, span[0] - WALL - 1, span[1] + WALL + 1,
                        layer(pocket(cellAt(end[0], end[2])), wobble(end[0], end[2]), end[1]));
            }
        }

        private void askRiver() {
            riverAsked = true;
            CaveRiver r = rivers.around(x0, z0);
            if (r == null) return;
            riverLo = new int[W * W];
            riverHi = new int[W * W];
            CaveRiver.Profile p = new CaveRiver.Profile();
            for (int i = 0; i < W * W; i++) {
                int x = x0 - WALL + i % W, z = z0 - WALL + i / W;
                riverLo[i] = Integer.MAX_VALUE;
                boolean arm = r.feed != null && r.feed.touches(x, z);
                if (!r.profile(x, z, p)) {
                    // Only the stream that runs into the sinkhole, near the surface.
                    if (arm) { riverLo[i] = r.feed.level - 6; riverHi[i] = r.hi; }
                    continue;
                }
                riverLo[i] = p.level - CaveRiver.SEAL - 2;
                boolean head = arm || Math.hypot(x - r.headX, z - r.headZ) < CaveRiver.HEAD + CaveRiver.SHELL;
                riverHi[i] = head ? r.hi : p.level + CaveRiver.TALLEST;
            }
        }
    }
}
