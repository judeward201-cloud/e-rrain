package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What is left of the coast as it stood before the waves wore it back (G1.7.2.1.10): large sea stacks and large arches. A high, hard, open cliff once
 * reached further out. Between two cracks a rib of sound rock stood longest, so it still runs out from today's cliff, at the old height. The waves went on
 * where cracks cross the rib: each opened, wider with more wear. While the rock over it is thick enough for the span it is an arch, sometimes
 * two side by side; where it is not, or further out where the waves have been at work longer, the roof has fallen and the pieces between
 * stand by themselves: stacks, one or a few in a row.
 *
 * <p>The rock gives the shape: level layers make blocks and pillars with ledges where a softer layer lies on a harder one, massive rock makes slabs along its
 * cracks, softer rock wears to a pointed cone.
 *
 * <p>Unlike everything else the waves do, this stands above the map's ground: it is worked out on the ground with coves, before caves and small arches, which
 * keep away from it. Each cell of a world grid has at most one, from the seed and the position alone.
 */
final class OldCoast {
    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    static final int CELL = 96;
    private static final int TILE = 16, AROUND = 2;
    /** Two stand at least this far apart: the higher one stays. */
    static final double APART = 1000;
    /** Least and greatest height over the sea of the old cliff, and how far inland today's cliff is looked at for it. */
    static final int LOW = 24, HIGH = 78, INLAND = 24;
    /** Furthest a rib runs out from today's shore, and inland where it joins the cliff. */
    static final int LONGEST = 104, ROOT = 30;
    /** Deepest sea floor the old coast stood on: further out it never was land. */
    static final double DEEP = -70;
    /** Share of open water the waves need, and the least value of the noise that tells where the rock was toughest. */
    static final double OPEN = 0.5, TOUGH = 0.5;
    /** Distance from rivers and lakes. */
    private static final double RIVER = 70;
    /** Least length of a piece that stands by itself or carries a roof. */
    static final int PIECE = 10;
    /** Least rock over an opening. */
    static final int ROOF = 4;
    /** Value of {@link Rib#top} where the ground stays as it is. */
    static final short NONE = Short.MIN_VALUE;

    /** An opening through a piece: middle along the rib, half its width and its height over the sea. */
    record Opening(double at, double half, double high) {}

    /**
     * A piece of the rib from {@code a} to {@code b} blocks out: half width, height over the sea, rise of its top per block seaward, how pointed (0 sheer, 1 a cone); then half
     * width lost per block seaward, and how far its middle stands beside the rib's ({@link ChalkHeads}).
     */
    record Piece(double a, double b, double half, double high, double tilt, double cone, List<Opening> open, double taper, double off) {
        Piece(double a, double b, double half, double high, double tilt, double cone, List<Opening> open) { this(a, b, half, high, tilt, cone, open, 0, 0); }

        /** What stands from {@code from} to {@code to} when its roofs have fallen. */
        Piece part(double from, double to) { return new Piece(from, to, half - taper * (Math.max(0, from) - Math.max(0, a)), high, tilt, cone, List.of(), taper, off); }
    }

    /**
     * One old headland: where it left today's shore and which way it ran, its pieces, the biome of the cliff top, and per column of a square the top of the ground, the lowest
     * block of a roof ({@link #NONE}: none) and the ground under it. {@code how}: 1 turf, 2 bare rock, 3 rubble. {@code chalk}: white all through.
     */
    record Rib(int x, int z, double way, int cliff, List<Piece> pieces, BiomeId biome, int x0, int z0, int n, short[] top, short[] roof, short[] floor, byte[] how, boolean chalk) {
        int at(int px, int pz) {
            int i = px - x0, j = pz - z0;
            return i < 0 || j < 0 || i >= n || j >= n || top[j * n + i] == NONE ? -1 : j * n + i;
        }

        /** Height over the sea a piece really has. */
        int high(Piece p) {
            int high = 0;
            for (int i = 0; i < n * n; i++) {
                double u = (x0 + i % n - x) * Math.cos(way) + (z0 + i / n - z) * Math.sin(way);
                if (top[i] != NONE && u >= Math.max(0, p.a) && u <= p.b) high = Math.max(high, top[i] - ColumnSampler.SEA_TOP);
            }
            return high;
        }

        int arches() {
            int k = 0;
            for (Piece p : pieces) k += p.open.size();
            return k;
        }

        /** Pieces that stand in the sea by themselves. */
        int stacks() {
            int k = 0;
            for (Piece p : pieces) if (p.a > 0) k++;
            return k;
        }
    }

    static final Rib NO = new Rib(0, 0, 0, 0, List.of(), null, 0, 0, 0, null, null, null, null, false);
    private static final Rib[] EMPTY = {};
    private static final Map<RegionSource, Map<Long, Rib>> FOUND = Collections.synchronizedMap(new WeakHashMap<>());

    private final RegionSource rm;
    private final Map<Long, Rib> found;
    private final Map<Long, Rib[]> tiles = new HashMap<>();
    private long lastKey;
    private Rib[] lastTile;
    /** Made when a cell is new: most samplers never need them. */
    private ColumnSampler ground;
    private WaveWear wear;
    private RockField rocks;
    private final ColumnSampler.Column c = new ColumnSampler.Column();

    /** Chalk headlands, blocks and stacks, kept and drawn here too. */
    final ChalkHeads chalk;

    OldCoast(RegionSource rm) {
        this.rm = rm;
        chalk = new ChalkHeads(this, rm);
        found = FOUND.computeIfAbsent(rm, k -> new ConcurrentHashMap<>());
    }

    /** Raises a column of the plain ground (sea or dry) to what is left of the old coast; false when nothing is here. */
    boolean apply(int x, int z, ColumnSampler.Column out) {
        for (Rib r : near(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) {
            int k = r.at(x, z);
            if (k < 0) continue;
            out.surfaceY = r.top[k];
            out.height = out.surfaceY - 63;
            out.nearSea = false;
            out.stack = true;
            out.crag = 0;
            if (out.surfaceY < ColumnSampler.SEA_TOP) { out.waterTop = ColumnSampler.SEA_TOP; out.toSea(); }
            else { out.waterTop = Integer.MIN_VALUE; out.wornSea = false; out.biome = r.biome; }
            out.chalk = r.chalk;
            out.thinSoil = r.chalk && r.how[k] == 1; // grass right on the white rock, up to the brink
            out.rubble = r.how[k] == 3;
            out.ledge = r.how[k] != 1;
            out.faceSlope = r.how[k] == 2 ? 2.5 : 0;
            if (r.how[k] == 1) out.slope = Math.min(out.slope, 0.5);
            if (r.roof[k] != NONE) {
                out.seaCave = out.arch = true;
                out.roofLo = r.roof[k];
                out.floorY = r.floor[k];
            }
            return true;
        }
        return false;
    }

    /** Whether the old coast has this column. */
    boolean has(int x, int z) {
        for (Rib r : near(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) if (r.at(x, z) >= 0) return true;
        return false;
    }

    /** Whether any column of a square is nearer than {@code r} blocks to one of the old coast's. */
    boolean touches(int x0, int z0, int n, int[] roof, int r) {
        for (int tz = z0 - r >> 4; tz <= z0 + n + r >> 4; tz++) for (int tx = x0 - r >> 4; tx <= x0 + n + r >> 4; tx++) {
            if (near(tx, tz).length == 0) continue;
            for (int z = tz << 4; z < (tz << 4) + 16; z += 2) for (int x = tx << 4; x < (tx << 4) + 16; x += 2) {
                if (!has(x, z)) continue;
                for (int j = Math.max(0, z - r - z0); j <= Math.min(n - 1, z + r - z0); j++) for (int i = Math.max(0, x - r - x0); i <= Math.min(n - 1, x + r - x0); i++)
                    if (roof[j * n + i] != SeaCaves.NONE) return true;
            }
        }
        return false;
    }

    Rib[] near(int tx, int tz) {
        if (!ENABLED) return EMPTY;
        long key = key(tx, tz);
        if (lastTile != null && key == lastKey) return lastTile;
        Rib[] t = tiles.get(key);
        if (t == null) {
            if (tiles.size() >= 1024) tiles.clear();
            List<Rib> l = null;
            int i0 = Math.floorDiv(tx * TILE, CELL), j0 = Math.floorDiv(tz * TILE, CELL);
            for (int j = j0 - AROUND; j <= j0 + AROUND; j++) for (int i = i0 - AROUND; i <= i0 + AROUND; i++) {
                for (int q = 0; q < 2; q++) {
                    Rib r = q == 0 ? rib(i, j) : ChalkCoast.ENABLED ? chalk.rib(i, j) : null;
                    if (r == null || r.x0 > tx * TILE + TILE - 1 || r.z0 > tz * TILE + TILE - 1 || r.x0 + r.n <= tx * TILE || r.z0 + r.n <= tz * TILE) continue;
                    if (l == null) l = new ArrayList<>();
                    l.add(r);
                }
            }
            tiles.put(key, t = l == null ? EMPTY : l.toArray(EMPTY));
        }
        lastKey = key;
        return lastTile = t;
    }

    private static final int BESIDE = (int) Math.ceil(APART / CELL);

    /** The one that starts in a cell, or null: none, or a higher one stands near. */
    Rib rib(int i, int j) {
        Rib r = spot(i, j);
        if (r == NO) return null;
        for (int b = -BESIDE; b <= BESIDE; b++) for (int a = -BESIDE; a <= BESIDE; a++) {
            if (a == 0 && b == 0) continue;
            Rib o = spot(i + a, j + b);
            if (o == NO || Math.hypot(o.x - r.x, o.z - r.z) >= APART) continue;
            if (o.cliff > r.cliff || o.cliff == r.cliff && (o.x > r.x || o.x == r.x && o.z > r.z)) return null;
        }
        return r;
    }

    private Rib spot(int i, int j) {
        long key = key(i, j);
        Rib r = found.get(key);
        if (r == null) {
            if (found.size() > 100_000) found.clear();
            found.put(key, r = find(i * CELL, j * CELL));
        }
        return r;
    }

    /** Whether something of hard rock starts within {@code r} blocks. */
    boolean hardNear(int x, int z, double r) {
        int i0 = Math.floorDiv(x, CELL), j0 = Math.floorDiv(z, CELL), m = (int) Math.ceil(r / CELL);
        for (int b = -m; b <= m; b++) for (int a = -m; a <= m; a++) {
            Rib o = spot(i0 + a, j0 + b);
            if (o != NO && Math.hypot(o.x - x, o.z - z) < r && rib(i0 + a, j0 + b) != null) return true;
        }
        return false;
    }

    ColumnSampler ground() {
        if (ground == null) ground = new ColumnSampler(rm);
        return ground;
    }

    WaveWear wear() {
        if (wear == null) wear = new WaveWear(ground());
        return wear;
    }

    RockField rocks() {
        if (rocks == null) rocks = new RockField(rm.noise());
        return rocks;
    }

    /** Whether a river or lake is too near for anything to stand here. */
    boolean waterNear(int x, int z) {
        for (int q = -1; q < 8; q++) {
            double r = q < 0 ? 0 : 50, a = q * Math.PI / 4;
            if (wear().waterNear((int) (x + r * Math.cos(a)), (int) (z + r * Math.sin(a)), RIVER)) return true;
        }
        return false;
    }

    /** Biome of the cliff top behind a shore block, or null when only shore biomes lie there. */
    BiomeId cliffTop(int x, int z, double seaward) {
        for (int s = 10; s <= 64; s += 6) {
            ground().sampleGround((int) Math.round(x - s * Math.cos(seaward)), (int) Math.round(z - s * Math.sin(seaward)), c);
            if (c.waterTop == Integer.MIN_VALUE && Biomes.isLand(c.biome) && c.biome != BiomeId.BEACH && c.biome != BiomeId.STONY_SHORE && c.biome != BiomeId.SALT_MARSH) return c.biome;
        }
        return null;
    }

    private Rib find(int x0, int z0) {
        // The map first: most cells are inland, out at sea, low or sheltered.
        double tough = SeaCliffs.tough(rm.noise().rock, x0 + CELL / 2, z0 + CELL / 2);
        if (tough < TOUGH) return NO;
        ground();
        double lo = 1e9, hi = -1e9, open = 0;
        for (int b = 0; b <= 3; b++) for (int a = 0; a <= 3; a++) {
            double g = ground.bareGround(x0 + a * 32, z0 + b * 32);
            lo = Math.min(lo, g);
            hi = Math.max(hi, g);
            open = Math.max(open, ground.exposure(x0 + a * 32, z0 + b * 32));
        }
        if (lo > 3 || hi < 6 || open < WaveWear.SHELTERED) return NO;
        wear();
        rocks();
        // The highest cliff that open sea strikes, where no crack weakens it.
        List<double[]> spots = new ArrayList<>();
        double[] sea = new double[2];
        for (int z = z0; z < z0 + CELL; z += 6) for (int x = x0; x < x0 + CELL; x += 6) {
            if (ground.exposure(x, z) < WaveWear.SHELTERED || wear.ground(x, z) == 0) continue;
            rocks.column(x, z);
            if (Math.min(rocks.hardness(0), rocks.hardness(10)) < WaveWear.HARD || !wear.seaward(x, z, sea)) continue;
            int cliff = 0;
            for (int s = 4; s <= INLAND; s += 4) cliff = Math.max(cliff, wear.ground(x - (int) Math.round(s * sea[0]), z - (int) Math.round(s * sea[1])) - ColumnSampler.SEA_TOP);
            if (cliff >= LOW) spots.add(new double[] {cliff * (1 - 0.5 * wear.crack(x, z)), x, z, sea[0], sea[1], cliff});
        }
        spots.sort((a, b) -> Double.compare(b[0], a[0])); // stable
        int tries = 0;
        for (double[] s : spots) {
            int x = (int) s[1], z = (int) s[2];
            double o = wear.open(x, z);
            if (o < OPEN) continue;
            if (++tries > 4) break;
            Rib r = rib(x, z, Math.atan2(s[4], s[3]), (int) Math.min(HIGH, s[5]), Grid.clamp((o - WaveWear.OPEN_LO) / (WaveWear.OPEN_HI - WaveWear.OPEN_LO), 0, 1));
            if (r != null) return r;
        }
        return NO;
    }

    private Rib rib(int x, int z, double seaward, int cliff, double waves) {
        if (waterNear(x, z)) return null;
        // Along the cracks that bound it, as near to straight out as they run.
        double way = wear.crackWay(seaward), off = Math.IEEEremainder(way - seaward, 2 * Math.PI);
        way = seaward + Grid.clamp(off, -0.6, 0.6);
        double ex = Math.cos(way), ez = Math.sin(way);
        // How far the old coast reached: over shallow ground, and only while nothing but sea is there today.
        int id = x * 31 + z;
        double want = Grid.lerp(56, LONGEST, Grid.clamp(0.5 * waves + 0.7 * hash(id, 1) - 0.1, 0, 1));
        int length = 0;
        for (int u = 6; u <= want + 8; u += 2) {
            boolean clear = true;
            for (int v = -16; v <= 16 && clear; v += 8) clear = u < 14 && v != 0 || wear.ground((int) Math.round(x + u * ex - v * ez), (int) Math.round(z + u * ez + v * ex)) == 0;
            if (!clear && u >= 14 || ground.bareGround(x + u * ex, z + u * ez) < DEEP) break;
            length = u - 8;
        }
        if (length < 24) return null;
        length = (int) Math.min(length, want);
        BiomeId biome = cliffTop(x, z, seaward);
        if (biome == null) return null;
        List<Piece> pieces = pieces(x, z, ex, ez, id, cliff, waves, length);
        if (pieces.isEmpty()) return null;
        Rib r = cut(x, z, way, cliff, pieces, biome, false);
        if (r != null) return r;
        // A roof that does not rest on both sides has fallen.
        List<Piece> fallen = fallen(pieces, PIECE);
        fallen.removeIf(p -> p.a < 0); // only a spur of the cliff
        return fallen.isEmpty() ? null : cut(x, z, way, cliff, fallen, biome, false);
    }

    /** The pieces when every roof has fallen: what stands between the openings, where it is at least {@code least} long. */
    static List<Piece> fallen(List<Piece> pieces, double least) {
        List<Piece> fallen = new ArrayList<>();
        for (Piece p : pieces) {
            double a = p.a;
            for (Opening o : p.open) { if (o.at - o.half - a >= least) fallen.add(p.part(a, o.at - o.half)); a = o.at + o.half; }
            if (p.b - a >= least) fallen.add(p.part(a, p.b));
        }
        return fallen;
    }

    private double hash(int id, int k) { return Simplex.hash01(rm.seed(), id, 72300 + k); }

    /** Where the rib has opened, and what stands between. */
    private List<Piece> pieces(int x, int z, double ex, double ez, int id, int cliff, double waves, int length) {
        double soft = 0;
        rocks.column((int) (x + 20 * ex), (int) (z + 20 * ez));
        for (int y = 2; y <= 10; y += 2) soft += rocks.hardness(y * cliff / 12.0) / 5;
        int rock = rocks.rock(ColumnSampler.SEA_TOP + cliff / 3);
        boolean massive = rock == RockField.BASEMENT || rock == RockField.VOLCANIC;
        double cone = Grid.smoothstep(0.45, 0.6, Grid.clamp((1.35 - soft) / 0.5, 0, 1) * 0.75 + 0.45 * hash(id, 2));
        double half = (massive ? 5.5 + 3 * hash(id, 3) : 7 + 5.5 * hash(id, 3)) + 0.05 * cliff + 3 * cone;
        // Weak spots along the rib: cracks that cross it, else the weakest joints. Longest worn furthest out.
        List<double[]> weak = new ArrayList<>();
        double[] w = new double[length + 1];
        Simplex noise = rm.noise().rock;
        for (int u = 0; u <= length; u++) {
            int px = (int) Math.round(x + u * ex), pz = (int) Math.round(z + u * ez);
            w[u] = Math.max(wear.crack(px, pz), 0.45 * (0.5 + 0.5 * noise.noise(px / 21.0 - 400, pz / 21.0 + 900)));
        }
        for (int u = 6; u < length - 4; u++) {
            boolean most = true;
            for (int o = Math.max(0, u - 11); o <= Math.min(length, u + 11) && most; o++) most = w[o] < w[u] || o == u || w[o] == w[u] && o > u;
            if (most) weak.add(new double[] {u, w[u]});
        }
        // Whether the rib still joins the cliff; else the waves are through at its root, the longest struck of all.
        boolean joined = hash(id, 4) < 0.5;
        double from = joined ? -ROOT : 9 + 12 * hash(id, 5);
        List<Piece> all = new ArrayList<>();
        List<Opening> open = new ArrayList<>();
        double last = from;
        for (double[] k : weak) {
            double u = k[0], out = u / length, span = (9 + 30 * k[1]) * (0.55 + 0.45 * waves) * (0.8 + 0.45 * hash(id, (int) (10 + u))) * Grid.lerp(0.6, 1.15, Grid.smoothstep(LOW, 60, cliff));
            double s = Grid.clamp(span / 2, 5, 16), before = u - s - Math.max(last, joined && open.isEmpty() && all.isEmpty() ? 0 : last);
            if (before < Math.max(joined && all.isEmpty() && open.isEmpty() ? 2 : 6, 0.3 * s) || length - u - s < 6 + 0.3 * s) continue;
            double high = Math.min(0.72 * cliff, 0.95 * 2 * s + 4), roof = cliff - high;
            boolean holds = roof >= ROOF + 0.45 * s && out * 0.8 + 0.5 * hash(id, (int) (200 + u)) < 0.85;
            if (holds) { open.add(new Opening(u, s, high)); last = u + s; continue; }
            // Fallen: some of both sides came down with it.
            add(all, new Piece(from, u - s - 1, half, 0, 0, cone, List.copyOf(open)), id, cliff, massive);
            open.clear();
            from = last = u + s + 1;
        }
        add(all, new Piece(from, length, half, 0, 0, cone, List.copyOf(open)), id, cliff, massive);
        // Joined to the cliff and never opened: just a headland.
        all.removeIf(p -> p.a < 0 && p.open.isEmpty());
        return all;
    }

    private void add(List<Piece> all, Piece p, int id, int cliff, boolean massive) {
        if (p.b - p.a < PIECE) return; // too little left: gone
        int k = 20 * (all.size() + 2);
        double long_ = p.b - p.a, half = Math.min(p.half * (0.85 + 0.3 * hash(id, k)), p.a > 0 && p.open.isEmpty() ? 0.8 * long_ : 99);
        // A lone block as high as the cliff it came from, give or take what the weather took off.
        double high = cliff * (p.a < 0 ? 1 : 0.86 + 0.26 * hash(id, k + 1));
        double tilt = p.a < 0 ? 0 : (hash(id, k + 2) - 0.5) * (massive ? 0.9 : 0.12) * Math.min(1, 26 / long_);
        all.add(new Piece(p.a, p.b, half, high, tilt, p.open.isEmpty() && p.a > 0 ? p.cone : 0, p.open));
    }

    /** Works out the columns, or null when a roof does not rest on both sides. */
    Rib cut(int x, int z, double way, int cliff, List<Piece> pieces, BiomeId biome, boolean chalk) {
        ground();
        rocks();
        double ex = Math.cos(way), ez = Math.sin(way);
        double from = pieces.get(0).a - APRON, to = pieces.get(pieces.size() - 1).b + APRON, side = 0;
        for (Piece p : pieces) side = Math.max(side, p.half * 1.6 + Math.abs(p.off) + APRON + 2);
        double loX = 1e9, loZ = 1e9, hiX = -1e9, hiZ = -1e9;
        for (int k = 0; k < 4; k++) {
            double u = k < 2 ? from : to, v = k % 2 == 0 ? -side : side, px = x + u * ex - v * ez, pz = z + u * ez + v * ex;
            loX = Math.min(loX, px); hiX = Math.max(hiX, px); loZ = Math.min(loZ, pz); hiZ = Math.max(hiZ, pz);
        }
        int x0 = (int) Math.floor(loX), z0 = (int) Math.floor(loZ), n = (int) Math.ceil(Math.max(hiX - loX, hiZ - loZ)) + 2;
        short[] top = new short[n * n], roof = new short[n * n], floor = new short[n * n];
        byte[] how = new byte[n * n];
        int[] was = new int[n * n];
        Arrays.fill(top, NONE);
        Arrays.fill(roof, NONE);
        Simplex noise = rm.noise().rock;
        boolean arches = false;
        for (int i = 0; i < n * n; i++) {
            int px = x0 + i % n, pz = z0 + i / n;
            double u = (px - x) * ex + (pz - z) * ez, v = (pz - z) * ex - (px - x) * ez;
            if (u < from || u > to || Math.abs(v) > side) continue;
            double rough = 1.5 * noise.noise(px / 10.0 + 60, pz / 10.0) + 0.7 * noise.noise(px / 4.5, pz / 4.5 - 210);
            Piece p = null;
            double d = -1e9;
            for (Piece q : pieces) { double e = inside(q, u, v); if (e > d) { d = e; p = q; } }
            if (d + rough < -APRON) continue;
            if (d + rough < -RUBBLE && foot(-(d + rough)) < ground.smoothGround(px, pz) - 6) continue;
            ground.sampleGround(px, pz, c);
            if (c.river || c.lake || c.waterTop != Integer.MIN_VALUE && c.waterTop != ColumnSampler.SEA_TOP) return null;
            int g = was[i] = c.surfaceY;
            // Under an arch and before it there is only the bank, deep enough for a boat and a swimmer.
            double vault = -1;
            for (Opening o : p.open) vault = Math.max(vault, vault(o, u, v / p.half, noise));
            if (vault >= 0 && g >= ColumnSampler.SEA_TOP + 14) return null;
            int y = d + rough <= 0 ? 0 : chalk ? sheer(p, d + rough, px, pz, noise) : wall(p, u, d + rough, px, pz, noise);
            if (p.a < 0 && u < 0) y = (int) Math.round(Grid.lerp(y, Math.min(y, g), Grid.smoothstep(6, ROOT - 4, -u))); // eases into the cliff
            if (vault >= 2) {
                int bank = ColumnSampler.SEA_TOP + (int) Math.floor(foot(Math.max(6, 1 - (d + rough)))), under = Math.min(Math.max(g, bank), ColumnSampler.SEA_TOP - 3), lo = ColumnSampler.SEA_TOP + 1 + (int) Math.round(vault);
                if (ColumnSampler.SEA_TOP + y - lo + 1 >= ROOF) {
                    top[i] = (short) (ColumnSampler.SEA_TOP + y);
                    roof[i] = (short) lo;
                    floor[i] = (short) under;
                    how[i] = 2;
                    arches = true;
                } else if (g != under) { top[i] = (short) under; how[i] = 2; }
                continue;
            }
            if (d + rough <= 0) {
                // A low platform and fallen rock round the foot, down to the sea floor.
                double out = -(d + rough), h = foot(out) + 1.6 * noise.noise(px / 3.1 + 30, pz / 3.1);
                y = (int) Math.floor(h);
                how[i] = (byte) (out < RUBBLE && !chalk ? 3 : 2);
            } else how[i] = 2;
            if (ColumnSampler.SEA_TOP + y <= g) { how[i] = 0; continue; }
            top[i] = (short) (ColumnSampler.SEA_TOP + y);
        }
        // Turf on what is level enough: the top, and here and there a wide ledge.
        for (int i = 0; i < n * n; i++) {
            if (top[i] < ColumnSampler.SEA_TOP + 5 || how[i] != 2) continue;
            int level = 0;
            for (int q = 0; q < 4; q++) {
                int b = SeaCaves.beside(i, q, n), h = b < 0 ? 0 : top[b] != NONE ? top[b] : was[b];
                if (Math.abs(h - top[i]) <= 1) level++;
            }
            if (level == 4 || level == 3 && top[i] > ColumnSampler.SEA_TOP + 0.75 * cliff) how[i] = 1;
        }
        if (arches) {
            int m = n + 2 * SeaArches.AROUND;
            int[] lo = new int[n * n], tops = new int[n * n], beside = new int[m * m];
            int count = 0;
            for (int i = 0; i < n * n; i++) {
                lo[i] = roof[i] == NONE ? SeaCaves.NONE : roof[i];
                if (roof[i] != NONE) count++;
                tops[i] = top[i] != NONE ? top[i] : was[i];
                if (roof[i] == NONE) beside[(i / n + SeaArches.AROUND) * m + i % n + SeaArches.AROUND] = tops[i] < ColumnSampler.SEA_TOP ? 0 : tops[i];
            }
            if (!SeaArches.spans(lo, tops, n, beside)) return null;
            for (int i = 0; i < n * n; i++) if (roof[i] != NONE && lo[i] == SeaCaves.OPEN) { // a crumb that hung on one side
                roof[i] = NONE;
                top[i] = floor[i] < was[i] ? floor[i] : NONE;
                count--;
            }
            if (count < SeaArches.ROOFED) return null;
        }
        return new Rib(x, z, way, cliff, List.copyOf(pieces), biome, x0, z0, n, top, roof, floor, how, chalk);
    }

    /** How far fallen rock lies round the foot, and how far out the bank reaches that the old coast left: hard shores drop 50 blocks within 40. */
    private static final int RUBBLE = 7, APRON = 30;

    /** Height over the sea of the foot some blocks out from the side: a low platform, then the bank's side down to the sea floor. */
    static double foot(double out) { return 1.6 - 0.85 * Math.min(out, RUBBLE) - 2.4 * Math.max(0, out - RUBBLE); }

    /** Blocks from a place to the side of a piece: a block with rounded corners, positive inside. */
    private static double inside(Piece p, double u, double v) {
        v -= p.off;
        double half = (p.half - p.taper * Grid.clamp(u - Math.max(0, p.a), 0, p.b - Math.max(0, p.a))) * (p.a < 0 ? 1 + 0.5 * Grid.smoothstep(-8, 14, -u) : 1), l = (p.b - p.a) / 2;
        double r = Math.min(l, half) * (0.45 + 0.5 * p.cone);
        double qu = Math.abs(u - p.a - l) - (l - r), qv = Math.abs(v) - (half - r);
        if (p.a < 0 && u < 0) qu = -1e3; // runs on into the cliff
        return r - Math.hypot(Math.max(0, qu), Math.max(0, qv)) - Math.min(0, Math.max(qu, qv));
    }

    /**
     * Height of an opening over the sea at a place, or -1 beside it: a round vault, a little wider and higher at both mouths. Without noise from block to
     * block, so it is as smooth as blocks can be; only its middle drifts slowly through the rock.
     */
    static double vault(Opening o, double u, double across, Simplex noise) {
        double m = 1 + 0.12 * Math.min(1.5, across * across), t = Math.abs(u - o.at - 1.2 * noise.noise(across * 0.5 + o.at, 7.7)) / (o.half * m);
        return t >= 1 ? -1 : o.high * m * Math.pow(1 - Math.pow(t, 2.3), 1 / 2.3);
    }

    /** Height over the sea of a piece {@code d} blocks in from its side: sheer, with a ledge where a softer layer lies on a harder one. */
    private int wall(Piece p, double u, double d, int x, int z, Simplex noise) {
        double mid = (p.a + p.b) / 2, high = p.high + p.tilt * (u - mid) + 1.3 * noise.noise(x / 14.0 - 90, z / 14.0);
        int top = (int) Math.round(Grid.clamp(high, 6, HIGH + 12));
        double r = Math.min((p.b - p.a) / 2, p.half), most = p.cone > 0 ? 1e9 : 0.4 * r + 0.03 * top;
        if (d > most) return top;
        rocks.column(x, z);
        // Slope, ledges and point together leave a tip at the full height of a cone, not one that ends far below it.
        double ledge = Grid.lerp(0.4, 0.2, p.cone) * r, point = p.cone * Math.max(0.3 * r, 0.65 * r - 0.03 * top);
        double ledges = 0, before = rocks.blockHardness(ColumnSampler.SEA_TOP + 1);
        for (int y = 2; y <= top; y++) {
            double h = rocks.blockHardness(ColumnSampler.SEA_TOP + y);
            if (h < before - 0.08) ledges = Math.min(ledge, ledges + (p.cone > 0 ? 0.4 : 0.75));
            before = h;
            // Joints that lie level break massive rock into ledges too, a few up a high wall.
            if (Simplex.hash01(rm.seed(), y, 72390 + (int) Math.round(mid)) < 0.07) ledges = Math.min(ledge, ledges + 0.8);
            double t = Grid.lerp(y, 6 * Math.floor(y / 6.0), 0.75) / Math.max(1, p.high);
            if (0.03 * y + ledges + point * Math.pow(Math.max(0, t), 0.9) > d) return Math.max(1, y - 1);
        }
        return top;
    }

    /** Height over the sea of a block of chalk {@code d} blocks in from its side: a wall from top to bottom, only the brink is broken here and there. */
    private int sheer(Piece p, double d, int x, int z, Simplex noise) {
        double high = p.high + 0.8 * noise.noise(x / 18.0 - 90, z / 18.0);
        if (d < 0.8) high -= 4 * Simplex.hash01(rm.seed() ^ 0xC4A1CL, x, z);
        return (int) Math.round(Grid.clamp(high, 5, HIGH));
    }

    static long key(int i, int j) { return ((long) i << 32) ^ (j & 0xffffffffL); }
}
