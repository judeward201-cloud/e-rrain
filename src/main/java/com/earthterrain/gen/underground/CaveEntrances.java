package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.RegionSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Natural cave entrances (G1.6.1.2, bigger and commoner in G1.6.1.6): at most one per {@link #CELL}-block cell, a mouth in a steep hillside or, on
 * flatter ground, a sinkhole. Each is a tube from the surface down to a real cave of {@link CaveField}. Inside a tube
 * {@link WaterGuard}'s ground rule is lifted; its water rule still holds, and a spot is only kept on dry land with no
 * river, lake or sea within {@link #DRY} blocks.
 *
 * <p>An entrance is a function of the seed and its cell only (cached), so chunks agree whatever order they are made in.
 */
public final class CaveEntrances {
    static final int CELL = 96, DRY = 24;
    /** Chance a cell tries a mouth when its spot is steep, and a sinkhole when it is not (G1.6.1.6: findable by walking). */
    static final double MOUTH_CHANCE = 0.7, SINK_CHANCE = 0.25;
    /** Gradient (blocks up per block across) from which a spot counts as a hillside. */
    static final double STEEP = 0.3;
    /** How far an entrance's blocks can reach from its cell's spot. */
    static final int REACH = 80;

    /** A capsule from a to b with radius r. */
    public record Tube(double ax, double ay, double az, double bx, double by, double bz, double r) {}

    /** One entrance; kind 1 mouth, 2 sinkhole. Empty tubes: none in this cell. */
    public record Entrance(int kind, int x, int y, int z, List<Tube> tubes) {}

    private static final Entrance NONE = new Entrance(0, 0, 0, 0, List.of());

    public final CaveField field;
    private final RegionSource rm;
    private final ConcurrentHashMap<Long, Entrance> cells = new ConcurrentHashMap<>();

    public CaveEntrances(CaveField field, RegionSource rm) {
        this.field = field;
        this.rm = rm;
    }

    private long hash(int cx, int cz, int salt) {
        long h = field.seed ^ 0xE47A9CEL * (salt + 1);
        h ^= cx * 0x9E3779B97F4A7C15L;
        h ^= cz * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 29; h *= 0x94D049BB133111EBL; h ^= h >>> 32;
        return h;
    }

    private double unit(int cx, int cz, int salt) {
        return (hash(cx, cz, salt) >>> 11) * 0x1.0p-53;
    }

    public Entrance at(int cx, int cz) {
        return cells.computeIfAbsent((long) cx << 32 | (cz & 0xFFFFFFFFL), k -> make(cx, cz));
    }

    private Entrance make(int cx, int cz) {
        int x = cx * CELL + 16 + (int) (unit(cx, cz, 1) * (CELL - 32));
        int z = cz * CELL + 16 + (int) (unit(cx, cz, 2) * (CELL - 32));
        ColumnSampler cs = new ColumnSampler(rm);
        ColumnSampler.Column c = new ColumnSampler.Column();
        cs.prepareRivers(x - DRY - 8, z - DRY - 8, x + DRY + 8, z + DRY + 8);
        // Dry land all around: no water within DRY blocks, well above the sea.
        for (int dz = -DRY; dz <= DRY; dz += 4) {
            for (int dx = -DRY; dx <= DRY; dx += 4) {
                cs.sample(x + dx, z + dz, c);
                if (c.waterTop > c.surfaceY || c.river || c.lake || c.nearSea || c.surfaceY < ColumnSampler.SEA_TOP + 4) return NONE;
            }
        }
        if (cs.seaCaveBlocks(x - DRY, z - DRY, x + DRY, z + DRY).length > 0) return NONE;
        cs.sample(x, z, c);
        int s = c.surfaceY;
        cs.sample(x + 6, z, c); int ex = c.surfaceY;
        cs.sample(x - 6, z, c); int wx = c.surfaceY;
        cs.sample(x, z + 6, c); int sz = c.surfaceY;
        cs.sample(x, z - 6, c); int nz = c.surfaceY;
        double gx = (ex - wx) / 12.0, gz = (sz - nz) / 12.0, g = Math.hypot(gx, gz);
        boolean mouth = g >= STEEP;
        if (unit(cx, cz, 3) >= (mouth ? MOUTH_CHANCE : SINK_CHANCE)) return NONE;
        // Look for a cave under (mouth: into the hill, uphill of the spot).
        double ux = mouth ? gx / g : 0, uz = mouth ? gz / g : 0;
        int px = x + (int) Math.round(ux * 20), pz = z + (int) Math.round(uz * 20);
        int lowest = Integer.MAX_VALUE;
        for (int dz = -12; dz <= 12; dz += 6) for (int dx = -12; dx <= 12; dx += 6) {
            cs.sample(px + dx, pz + dz, c);
            lowest = Math.min(lowest, c.surfaceY);
        }
        int bx = Math.floorDiv(px - 16, 4) * 4, bz = Math.floorDiv(pz - 16, 4) * 4;
        int top = Math.min(s, lowest) - WaterGuard.GROUND - 6, bottom = s - 95;
        CaveField.Mask m = top > bottom ? field.fill(bx, bz, 32, bottom, top) : null;
        int[] t = m == null || !m.any ? null : nearest(m, px - bx, s - 24, pz - bz);
        List<Tube> tubes = new ArrayList<>();
        double big = unit(cx, cz, 4);
        if (mouth) {
            // A mouth: a wide opening cut into the hillside (an overhang on steep ground), narrowing into the hill,
            // then down to the cave; with no cave near, a blind grotto going on into the hill.
            double r0 = 4.0 + big * 4.0, depth = 8 + r0;
            double mx = x + ux * depth + 0.5, mz = z + uz * depth + 0.5, my = s - r0 * 0.6 - 3;
            double r = 2.4 + big * 1.2;
            tubes.add(new Tube(x - ux * 2 + 0.5, s - r0 * 0.35, z - uz * 2 + 0.5, x + ux * r0 + 0.5, s - r0 * 0.5, z + uz * r0 + 0.5, r0));
            tubes.add(new Tube(x + ux * r0 + 0.5, s - r0 * 0.5, z + uz * r0 + 0.5, mx, my, mz, (r0 + r) / 2));
            if (t != null) tubes.add(new Tube(mx, my, mz, bx + t[0] + 0.5, t[1] + 0.5, bz + t[2] + 0.5, r));
            else tubes.add(new Tube(mx, my, mz, mx + ux * 14, my - 7, mz + uz * 14, r));
        } else {
            double r = 3.0 + big * 3.0;
            double bottomPit = t != null ? Math.max(t[1] + 3.5, s - 14) : s - 10;
            tubes.add(new Tube(x + 0.5, s + 3, z + 0.5, x + 0.5, bottomPit, z + 0.5, r));
            if (t != null) tubes.add(new Tube(x + 0.5, bottomPit, z + 0.5, bx + t[0] + 0.5, t[1] + 0.5, bz + t[2] + 0.5, Math.max(1.8, r - 1.5)));
        }
        Entrance e = new Entrance(mouth ? 1 : 2, x, s, z, List.copyOf(tubes));
        return KEEP_LIPS && cutsLip(e) ? NONE : e;
    }

    /** Tests turn it off to compare. */
    public static volatile boolean KEEP_LIPS = true;
    /** Ground an overhang keeps under it, and how far from its spot an entrance opens the ground. */
    private static final int ROOT = 8, OPEN = 32;

    /** Whether the opening leaves part of an overhang in the air (G1.9.8): it can cut the column the overhang grows from. */
    private boolean cutsLip(Entrance e) {
        ColumnSampler cs = new ColumnSampler(rm);
        cs.prepareRivers(e.x - OPEN - 16, e.z - OPEN - 16, e.x + OPEN + 16, e.z + OPEN + 16);
        ColumnSampler.Column c = new ColumnSampler.Column();
        boolean cut = false;
        for (int z = e.z - OPEN; z <= e.z + OPEN && !cut; z++) for (int x = e.x - OPEN; x <= e.x + OPEN && !cut; x++) {
            if (!cs.holdsLip(x, z)) continue;
            cs.sample(x, z, c);
            for (int y = c.groundY() - ROOT; y <= c.surfaceY && !cut; y++) cut = inside(e, x, y, z);
        }
        return cut && leavesLipHanging(e, cs, c);
    }

    /** Follows the blocks left round the opening from the ground below and the sides: is there a lip they don't reach? */
    private static boolean leavesLipHanging(Entrance e, ColumnSampler cs, ColumnSampler.Column c) {
        int n = 2 * OPEN + 1, x0 = e.x - OPEN, z0 = e.z - OPEN, lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        int[] ground = new int[n * n], roof = new int[n * n], top = new int[n * n];
        for (int i = 0; i < n * n; i++) {
            cs.sample(x0 + i % n, z0 + i / n, c);
            ground[i] = c.groundY();
            top[i] = c.surfaceY;
            roof[i] = c.surfaceY > c.groundY() ? c.roofLo : c.surfaceY + 1;
            lo = Math.min(lo, ground[i] - ROOT);
            hi = Math.max(hi, top[i]);
        }
        int a = n * n, h = hi - lo + 1, count = 0;
        boolean[] left = new boolean[a * h];
        int[] queue = new int[a * h];
        for (int i = 0; i < a; i++) {
            boolean side = i % n == 0 || i % n == n - 1 || i / n == 0 || i / n == n - 1;
            for (int y = lo; y <= top[i]; y++) {
                if (y > ground[i] && y < roof[i] || inside(e, x0 + i % n, y, z0 + i / n)) continue;
                int b = (y - lo) * a + i;
                if (side || y == lo) queue[count++] = b; else left[b] = true;
            }
        }
        for (int k = 0; k < count; k++) {
            int b = queue[k], x = b % n, z = b / n % n, y = b / a;
            for (int d = 0; d < 6; d++) {
                if (d == 0 ? x == n - 1 : d == 1 ? x == 0 : d == 2 ? z == n - 1 : d == 3 ? z == 0 : d == 4 ? y == h - 1 : y == 0) continue;
                int q = b + (d == 0 ? 1 : d == 1 ? -1 : d == 2 ? n : d == 3 ? -n : d == 4 ? a : -a);
                if (left[q]) { left[q] = false; queue[count++] = q; }
            }
        }
        for (int i = 0; i < a; i++) for (int y = roof[i]; y <= top[i]; y++) if (left[(y - lo) * a + i]) return true;
        return false;
    }

    /** The cave block of the mask closest to (dx, y, dz), or null. */
    private static int[] nearest(CaveField.Mask m, int dx, int y, int dz) {
        int[] best = null;
        long bestD = Long.MAX_VALUE;
        long[] bits = m.bits;
        int area = m.size * m.size;
        for (int wi = 0; wi < bits.length; wi++) {
            for (long b = bits[wi]; b != 0; b &= b - 1) {
                int i = wi << 6 | Long.numberOfTrailingZeros(b);
                int by = m.minY + i / area, r = i % area, bz = r / m.size, bx = r % m.size;
                long d = (long) (bx - dx) * (bx - dx) + (long) (bz - dz) * (bz - dz) + 4L * (by - y) * (by - y);
                if (d < bestD) { bestD = d; best = new int[]{bx, by, bz}; }
            }
        }
        return best;
    }

    /** The nearest entrance to (x, z) within {@code maxCells} cells, or null (for /tc locate entrance). */
    public Entrance nearest(int x, int z, int maxCells) {
        return nearest(x, z, maxCells, 0);
    }

    /** As {@link #nearest(int, int, int)}, only of one kind: 1 mouth, 2 sinkhole, 0 any. */
    public Entrance nearest(int x, int z, int maxCells, int kind) {
        int ccx = Math.floorDiv(x, CELL), ccz = Math.floorDiv(z, CELL);
        Entrance best = null;
        long bestD = Long.MAX_VALUE;
        for (int ring = 0; ring <= maxCells; ring++) {
            if (best != null && (long) (ring - 1) * CELL * (ring - 1) * CELL > bestD) break;
            for (int cz = ccz - ring; cz <= ccz + ring; cz++) for (int cx = ccx - ring; cx <= ccx + ring; cx++) {
                if (Math.max(Math.abs(cx - ccx), Math.abs(cz - ccz)) != ring) continue;
                Entrance e = at(cx, cz);
                if (e.kind() == 0 || kind != 0 && e.kind() != kind) continue;
                long d = (long) (e.x() - x) * (e.x() - x) + (long) (e.z() - z) * (e.z() - z);
                if (d < bestD) { bestD = d; best = e; }
            }
        }
        return best;
    }

    /** Entrances whose blocks may reach the chunk at (x0, z0). */
    public List<Entrance> near(int x0, int z0) {
        List<Entrance> out = new ArrayList<>(1);
        int c0x = Math.floorDiv(x0 - REACH, CELL), c1x = Math.floorDiv(x0 + 15 + REACH, CELL);
        int c0z = Math.floorDiv(z0 - REACH, CELL), c1z = Math.floorDiv(z0 + 15 + REACH, CELL);
        for (int cz = c0z; cz <= c1z; cz++) for (int cx = c0x; cx <= c1x; cx++) {
            Entrance e = at(cx, cz);
            if (!e.tubes().isEmpty() && Math.abs(e.x() - (x0 + 8)) <= REACH + 8 && Math.abs(e.z() - (z0 + 8)) <= REACH + 8) out.add(e);
        }
        return out;
    }

    /** Whether block (x, y, z) is inside one of the entrance's tubes; the walls wobble a little. */
    public static boolean inside(Entrance e, int x, int y, int z) {
        return within(e, x, y, z, 0);
    }

    /** The block of the cave (or of the blind grotto) an entrance leads to. */
    static int[] end(Entrance e) {
        Tube t = e.tubes().get(e.tubes().size() - 1);
        return new int[]{(int) Math.floor(t.bx), (int) Math.floor(t.by), (int) Math.floor(t.bz)};
    }

    /** As {@link #inside}, with tubes wider by {@code more}. */
    static boolean within(Entrance e, int x, int y, int z, double more) {
        double px = x + 0.5, py = y + 0.5, pz = z + 0.5;
        double wob = 0.35 * Math.sin(px * 0.61 + pz * 0.37) * Math.cos(py * 0.53 - pz * 0.29);
        for (Tube t : e.tubes()) {
            double vx = t.bx - t.ax, vy = t.by - t.ay, vz = t.bz - t.az;
            double len2 = vx * vx + vy * vy + vz * vz;
            double k = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - t.ax) * vx + (py - t.ay) * vy + (pz - t.az) * vz) / len2));
            double qx = px - t.ax - k * vx, qy = py - t.ay - k * vy, qz = pz - t.az - k * vz;
            double r = t.r + wob + more;
            if (qx * qx + qy * qy + qz * qz <= r * r) return true;
        }
        return false;
    }

    /** Lowest and highest y of the entrance's tubes, padded. */
    static int[] span(Entrance e) {
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (Tube t : e.tubes()) {
            lo = Math.min(lo, Math.min(t.ay, t.by) - t.r - 1);
            hi = Math.max(hi, Math.max(t.ay, t.by) + t.r + 1);
        }
        return new int[]{(int) Math.floor(lo), (int) Math.ceil(hi)};
    }
}
