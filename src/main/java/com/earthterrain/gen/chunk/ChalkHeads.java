package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Old Harry (G1.7.2.1.11): what is left of a chalk coast ({@link ChalkCoast}) that once reached further out. At the most exposed point of a stretch a headland still runs
 * out, thinner toward its tip. The waves strike it from both sides and have opened its joints one after another into narrow gaps, so its end stands as flat-topped blocks,
 * each smaller than the one before, the last ones stacks. Now and then a gap still has its roof. Along the rest of the cliffs a single pillar stands here and there.
 *
 * <p>The columns are worked out and kept by {@link OldCoast} like those of hard rock, which come first: chalk keeps away from them.
 */
final class ChalkHeads {
    /** Of the exposed points this near to each other only one has the headland, and only points this far from any better one a pillar. */
    static final double APART = 1200, PILLAR_APART = 130;
    /** Distance from what is left of a hard coast. */
    private static final double HARD_APART = 300;
    /** Least cliff (blocks), share of open water and of chalk cliffs in the land around, and shortest and furthest a headland runs out. */
    static final int LEAST = 24;
    static final double OPEN = 0.45, WHOLE = 0.5, SHORTEST = 56, LONGEST = 138;
    /** Half width of the last stack, and least length of a block. */
    private static final double TIP = 4.5, BLOCK = 7;
    private static final double DEEP = -50;

    /** The most exposed point of the cliffs in a cell: the better, the higher {@code rank}. {@code reach}: how far a headland can run out there, 0 where none may. */
    record Spot(int x, int z, double seaward, int cliff, double rank, int reach) {}

    private static final Spot NO = new Spot(0, 0, 0, 0, 0, 0);
    private static final Map<RegionSource, Map<Long, Spot>> SPOTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<RegionSource, Map<Long, OldCoast.Rib>> FOUND = Collections.synchronizedMap(new WeakHashMap<>());

    private final OldCoast old;
    private final RegionSource rm;
    private final Simplex noise;
    private final Map<Long, Spot> spots;
    private final Map<Long, OldCoast.Rib> found;
    private final double[] buf = new double[2];

    ChalkHeads(OldCoast old, RegionSource rm) {
        this.old = old;
        this.rm = rm;
        noise = rm.noise().rock;
        spots = SPOTS.computeIfAbsent(rm, k -> new ConcurrentHashMap<>());
        found = FOUND.computeIfAbsent(rm, k -> new ConcurrentHashMap<>());
    }

    private static final int BESIDE = (int) Math.ceil(APART / OldCoast.CELL);

    /** The headland or pillar that starts in a cell, or null. */
    OldCoast.Rib rib(int i, int j) {
        Spot s = spot(i, j);
        if (s == NO) return null;
        long key = OldCoast.key(i, j);
        OldCoast.Rib r = found.get(key);
        if (r == null) {
            if (found.size() > 20_000) found.clear();
            found.put(key, r = make(s, i, j));
        }
        return r == OldCoast.NO ? null : r;
    }

    private OldCoast.Rib make(Spot s, int i, int j) {
        boolean head = s.reach > 0, alone = hash(s.x * 31 + s.z, 0) <= 0.6;
        for (int b = -BESIDE; b <= BESIDE; b++) for (int a = -BESIDE; a <= BESIDE; a++) {
            if (a == 0 && b == 0) continue;
            Spot o = spot(i + a, j + b);
            if (o == NO) continue;
            double far = Math.hypot(o.x - s.x, o.z - s.z);
            boolean better = o.rank > s.rank || o.rank == s.rank && (o.x > s.x || o.x == s.x && o.z > s.z);
            // A place that no headland can start from does not stop one beside it.
            if (o.reach > 0 && better && far < APART) head = false;
            if ((better || o.reach > 0) && far < PILLAR_APART) alone = false;
        }
        if (!head && !alone || old.hardNear(s.x, s.z, HARD_APART) || old.waterNear(s.x, s.z)) return OldCoast.NO;
        int id = s.x * 31 + s.z;
        double way = head ? way(s.seaward) : s.seaward, ex = Math.cos(way), ez = Math.sin(way);
        double want = head ? Grid.lerp(SHORTEST + 20, LONGEST, hash(id, 1)) : 13 + 9 * hash(id, 1) + 9 + 5 * hash(id, 2);
        int length = head ? s.reach : reach(s.x, s.z, way, s.cliff, want);
        if (length < (head ? SHORTEST : want - 3)) return OldCoast.NO;
        BiomeId biome = old.cliffTop(s.x, s.z, s.seaward);
        if (biome == null) return OldCoast.NO;
        length = (int) Math.min(length, want);
        List<OldCoast.Piece> pieces = head ? headland(s, ex, ez, id, length) : pillar(s, id, length);
        OldCoast.Rib r = old.cut(s.x, s.z, way, s.cliff, pieces, biome, true);
        if (r == null && pieces.stream().anyMatch(p -> !p.open().isEmpty())) r = old.cut(s.x, s.z, way, s.cliff, OldCoast.fallen(pieces, BLOCK), biome, true); // a roof that does not rest on both sides
        return r == null ? OldCoast.NO : r;
    }

    /** The way a headland runs out: along the joints, as near to straight out as they go. */
    private double way(double seaward) {
        return seaward + Grid.clamp(Math.IEEEremainder(old.wear().crackWay(seaward) - seaward, 2 * Math.PI), -0.45, 0.45);
    }

    /** How far out, up to {@code want}, the ground is shallow, only sea is there today, and the chalk still reaches from the water to the top. */
    private int reach(int x, int z, double way, int cliff, double want) {
        double ex = Math.cos(way), ez = Math.sin(way);
        int length = 0;
        for (int u = 6; u <= want + 8; u += 2) {
            int px = (int) Math.round(x + u * ex), pz = (int) Math.round(z + u * ez);
            old.rocks().column(px, pz);
            if (old.rocks().chalk(0, buf) < 0.6 || buf[0] < 2 || buf[1] < 0.8 * cliff || old.ground().bareGround(px, pz) < DEEP) break;
            boolean clear = old.wear().ground(px, pz) == 0;
            if (u >= 26) for (int v = -16; v <= 16 && clear; v += 8) clear = old.wear().ground((int) Math.round(x + u * ex - v * ez), (int) Math.round(z + u * ez + v * ex)) == 0;
            if (!clear && u >= 14) break;
            length = u - 8;
        }
        return length;
    }

    private double hash(int id, int k) { return Simplex.hash01(rm.seed(), id, 72500 + k); }

    /** One pillar that the cliff left behind. */
    private List<OldCoast.Piece> pillar(Spot s, int id, int length) {
        double long_ = 8 + 5 * hash(id, 2);
        return List.of(new OldCoast.Piece(length - long_, length, 3.6 + 2.2 * hash(id, 3), s.cliff * (0.7 + 0.25 * hash(id, 4)), 0, 0, List.of(), 0, 0));
    }

    /** The headland, its gaps at the weakest joints, and the blocks between them, all smaller and lower further out. */
    private List<OldCoast.Piece> headland(Spot s, double ex, double ez, int id, int length) {
        double root = 13 + 5 * hash(id, 3), taper = (root - TIP) / length;
        List<OldCoast.Piece> all = new ArrayList<>();
        List<OldCoast.Opening> open = new ArrayList<>();
        double from = -OldCoast.ROOT, last = from;
        for (int k = 0; ; k++) {
            double half = root - taper * Math.max(0, last), lo = last < 0 ? 20 : last + 1.5 * half, hi = lo + (last < 0 ? 20 : 0.8 * half + 3);
            double at = -1, most = -1;
            for (double u = lo; u <= Math.min(hi, length - BLOCK - 3); u++) {
                double w = ChalkCoast.joint(noise, old.wear(), (int) Math.round(s.x + u * ex), (int) Math.round(s.z + u * ez));
                if (w > most) { most = w; at = u; }
            }
            if (at < 0) break;
            double gap = 1.8 + 1.3 * most + 1.6 * at / length; // half its width
            // Where the rock is thick enough over a gap close to the cliff, the roof may not have fallen yet.
            if (k < 2 && open.isEmpty() && s.cliff >= 28 && hash(id, 20 + k) < 0.3) { open.add(new OldCoast.Opening(at, gap + 2, 0.5 * s.cliff)); last = at + gap + 2; continue; }
            all.add(block(s, id, from, at - gap, root, taper, length, open));
            open.clear();
            from = last = at + gap;
        }
        if (length - from >= BLOCK) all.add(block(s, id, from, length, root, taper, length, open));
        return all;
    }

    private OldCoast.Piece block(Spot s, int id, double a, double b, double root, double taper, int length, List<OldCoast.Opening> open) {
        int k = 40 + (int) a;
        double half = root - taper * Math.max(0, a), out = Math.max(0, a) / length;
        double high = a < 0 ? s.cliff : s.cliff * (1 - 0.45 * Math.pow(out, 1.5)) * (0.93 + 0.1 * hash(id, k));
        return new OldCoast.Piece(a, b, half, high, 0, 0, List.copyOf(open), taper, a < 0 || !open.isEmpty() ? 0 : (hash(id, k + 1) - 0.5) * 0.7 * half);
    }

    private Spot spot(int i, int j) {
        long key = OldCoast.key(i, j);
        Spot s = spots.get(key);
        if (s == null) {
            if (spots.size() > 100_000) spots.clear();
            spots.put(key, s = find(i * OldCoast.CELL, j * OldCoast.CELL));
        }
        return s;
    }

    /** Share of the land around that is chalk cliff too: a headland belongs to a whole stretch of white coast, not to a sliver of chalk between other rock. */
    private double wide(int x, int z) {
        int land = 0, chalk = 0;
        for (int q = 0; q < 16; q++) for (int r = 50; r <= 200; r += 50) {
            int px = x + (int) Math.round(r * Math.cos(q * Math.PI / 8)), pz = z + (int) Math.round(r * Math.sin(q * Math.PI / 8));
            if (old.ground().bareGround(px, pz) <= 0) continue;
            land++;
            old.rocks().column(px, pz);
            if (ChalkCoast.top(noise, old.rocks(), px, pz, buf) >= LEAST) chalk++;
        }
        return land == 0 ? 0 : (double) chalk / land;
    }

    private Spot find(int x0, int z0) {
        // The map first: nearly all cells end here.
        int n = OldCoast.CELL;
        double lo = 1e9, hi = -1e9, open = 0;
        for (int b = 0; b <= 3; b++) for (int a = 0; a <= 3; a++) {
            double g = old.ground().bareGround(x0 + a * 32, z0 + b * 32);
            lo = Math.min(lo, g);
            hi = Math.max(hi, g);
            open = Math.max(open, old.ground().exposure(x0 + a * 32, z0 + b * 32));
        }
        if (lo > 3 || hi < 0.3 || open < WaveWear.SHELTERED) return NO;
        RockField rocks = old.rocks();
        WaveWear wear = old.wear();
        double[] sea = new double[2];
        List<Spot> all = new ArrayList<>();
        for (int z = z0; z < z0 + n; z += 6) for (int x = x0; x < x0 + n; x += 6) {
            rocks.column(x, z);
            if (ChalkCoast.top(noise, rocks, x, z, buf) < LEAST || wear.ground(x, z) == 0 || !wear.seaward(x, z, sea)) continue;
            int cliff = 0, wet = 0;
            for (int s = 4; s <= OldCoast.INLAND; s += 4) cliff = Math.max(cliff, wear.ground(x - (int) Math.round(s * sea[0]), z - (int) Math.round(s * sea[1])) - ColumnSampler.SEA_TOP);
            if (cliff < LEAST) continue;
            double o = wear.open(x, z);
            if (o < OPEN) continue;
            // The points between two coves, not their heads.
            for (int q = 0; q < 16; q++) for (int r = 14; r <= 28; r += 14) if (wear.ground(x + (int) Math.round(r * Math.cos(q * Math.PI / 8)), z + (int) Math.round(r * Math.sin(q * Math.PI / 8))) == 0) wet++;
            all.add(new Spot(x, z, Math.atan2(sea[1], sea[0]), (int) Math.min(OldCoast.HIGH, Math.min(cliff, ChalkCoast.HIGH + 3)), 60 * o + cliff + 1.6 * wet, 0));
        }
        if (all.isEmpty()) return NO;
        // The best of them from which a headland can run out, or else the best.
        all.sort((a, b) -> a.rank != b.rank ? Double.compare(b.rank, a.rank) : a.x != b.x ? b.x - a.x : b.z - a.z);
        for (int k = 0; k < Math.min(TRIES, all.size()); k++) {
            Spot s = all.get(k);
            double wide = wide(s.x, s.z);
            if (wide < WHOLE) continue;
            int reach = reach(s.x, s.z, way(s.seaward), s.cliff, LONGEST);
            if (reach >= SHORTEST) return new Spot(s.x, s.z, s.seaward, s.cliff, s.rank + 60 * wide, reach);
        }
        return all.get(0);
    }

    /** How many points of a cell are tried for a headland. */
    private static final int TRIES = 24;
}
