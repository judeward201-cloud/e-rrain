package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.WorldNoise;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The spots in a square of land where rock sticks and loads up (G4.2.3). Most of a fault creeps past without a sound; quakes come from the spots
 * that hold. Small ones are many and full after months, long ones few and full after centuries, so small quakes are common and strong ones rare without
 * anybody saying so. All of it is ground: made once from the seed, the plates and the rock. {@link Strain} is what happens to them.
 */
final class Spots {
    /** Side of a square, in squares of {@link Faults#CELL}: load is passed on only inside it, as if each square's faults ended at its edge. */
    static final int CELLS = 8, SIDE = CELLS * Faults.CELL;
    /** Share of a fault's length held by the smallest spots, how much more each longer size holds (sizes double), days until a smallest is full at speed 1. */
    static final double HELD = 0.1, MORE = 1.23, DAYS = 87;
    /** Days until the one weak spot in a square of land away from the borders is full. */
    static final double INSIDE_DAYS = 1700;
    static final double INSIDE_MAX = 5.6;
    /** Side of the squares that spots are found by. */
    private static final int LOOK = 1024, LOOKS = SIDE / LOOK;

    final long seed;
    final int n;
    /** Middle of the spot on the map, depth, direction it runs, length, how much the rock holds (about 1), and load per day (full = 1). */
    final double[] x, z, depth, alongX, alongZ, length, holds, speed;
    final Quake.Cause[] cause;
    private final double x0, z0;
    private final int[][] at = new int[LOOKS * LOOKS][];

    private record Spot(double x, double z, double depth, double ax, double az, double length, double holds, double speed, Quake.Cause cause) {}

    Spots(WorldNoise wn, Faults faults, int tx, int tz, double rate) {
        seed = Simplex.mix(Simplex.mix(Simplex.mix(wn.seed ^ 0x53504F54L) + tx) ^ tz);
        x0 = tx * (double) SIDE;
        z0 = tz * (double) SIDE;
        Rock rock = new Rock(wn);
        List<Spot> all = new ArrayList<>();
        List<Faults.Piece> pieces = new ArrayList<>();
        for (int j = 0; j < CELLS; j++) for (int i = 0; i < CELLS; i++) pieces.addAll(faults.in(tx * CELLS + i, tz * CELLS + j));
        int c = 0;
        for (List<Faults.Piece> line : lines(pieces)) onLine(all, rock, line, Simplex.mix(seed + ++c), rate);
        for (int j = 0; j < CELLS; j++) for (int i = 0; i < CELLS; i++) inside(all, rock, i, j, rate);
        n = all.size();
        x = new double[n]; z = new double[n]; depth = new double[n]; alongX = new double[n]; alongZ = new double[n];
        length = new double[n]; holds = new double[n]; speed = new double[n];
        cause = new Quake.Cause[n];
        List<List<Integer>> look = new ArrayList<>();
        for (int k = 0; k < at.length; k++) look.add(new ArrayList<>());
        for (int k = 0; k < n; k++) {
            Spot s = all.get(k);
            x[k] = s.x; z[k] = s.z; depth[k] = s.depth; alongX[k] = s.ax; alongZ[k] = s.az;
            length[k] = s.length; holds[k] = s.holds; speed[k] = s.speed; cause[k] = s.cause;
            look.get(look(s.z - z0) * LOOKS + look(s.x - x0)).add(k);
        }
        for (int k = 0; k < at.length; k++) at[k] = look.get(k).stream().mapToInt(i -> i).toArray();
    }

    /** Spots that may lie within a distance of a place are in the squares from look(low) to look(high); those outside the land count to its edge. */
    private static int look(double v) {
        return (int) Grid.clamp(Math.floor(v / LOOK), 0, LOOKS - 1);
    }

    interface Each {
        void spot(int k);
    }

    void near(double px, double pz, double reach, Each each) {
        int i1 = look(px + reach - x0), j1 = look(pz + reach - z0);
        for (int j = look(pz - reach - z0); j <= j1; j++) for (int i = look(px - reach - x0); i <= i1; i++) for (int k : at[j * LOOKS + i]) each.spot(k);
    }

    /** Pieces of the same kind that join up, one after the other. Where faults meet or their kind changes a line ends. */
    private static List<List<Faults.Piece>> lines(List<Faults.Piece> pieces) {
        record End(double x, double z, Faults.Kind kind) {}
        Map<End, List<Integer>> ends = new HashMap<>();
        for (int k = 0; k < pieces.size(); k++) {
            Faults.Piece p = pieces.get(k);
            ends.computeIfAbsent(new End(p.x0(), p.z0(), p.kind()), e -> new ArrayList<>(2)).add(k);
            ends.computeIfAbsent(new End(p.x1(), p.z1(), p.kind()), e -> new ArrayList<>(2)).add(k);
        }
        boolean[] used = new boolean[pieces.size()];
        List<List<Faults.Piece>> out = new ArrayList<>();
        for (int k = 0; k < pieces.size(); k++) {
            if (used[k]) continue;
            used[k] = true;
            java.util.ArrayDeque<Faults.Piece> line = new java.util.ArrayDeque<>(List.of(pieces.get(k)));
            for (int side = 0; side < 2; side++) {
                Faults.Piece p = pieces.get(k);
                double ex = side == 0 ? p.x1() : p.x0(), ez = side == 0 ? p.z1() : p.z0();
                while (true) {
                    List<Integer> here = ends.get(new End(ex, ez, p.kind()));
                    int next = here.size() != 2 ? -1 : !used[here.get(0)] ? here.get(0) : !used[here.get(1)] ? here.get(1) : -1;
                    if (next < 0) break;
                    used[next] = true;
                    Faults.Piece q = pieces.get(next);
                    boolean begins = q.x0() == ex && q.z0() == ez;
                    ex = begins ? q.x1() : q.x0();
                    ez = begins ? q.z1() : q.z0();
                    if (side == 0) line.addLast(q); else line.addFirst(q);
                }
            }
            out.add(List.copyOf(line));
        }
        return out;
    }

    private static void onLine(List<Spot> out, Rock rock, List<Faults.Piece> line, long s, double rate) {
        Faults.Kind kind = line.get(0).kind();
        double whole = 0, least = Shaking.breaks(Quakes.LEAST), most = Shaking.breaks(kind.max);
        for (Faults.Piece p : line) whole += p.length();
        double held = HELD;
        for (int size = 0; least * (1 << size) < Math.min(most, whole); size++, held *= MORE) {
            long t = Simplex.mix(s ^ (size + 1) * 0x9E3779B97F4A7C15L);
            // 1.386: the average spot of a size, as they grow evenly from it to the next one.
            int count = (int) (whole * held / (least * (1 << size) * 1.386) + hash(t, 0));
            for (int k = 0; k < count; k++) {
                long u = Simplex.mix(t + k + 1);
                double len = least * (1 << size) * Math.pow(2, hash(u, 1));
                if (len > whole || len > most) continue;
                double to = Grid.clamp((k + hash(u, 2)) / count * whole, len / 2, whole - len / 2);
                int i = 0;
                while (i < line.size() - 1 && to > line.get(i).length()) to -= line.get(i++).length();
                Faults.Piece p = line.get(i);
                if (p.speed() <= 0) continue;
                double f = Math.min(1, to / p.length()), d = hash(u, 3), deep = 200 + (kind.deepest - 200) * d * d, off = deep / kind.slope;
                double x = p.x0() + (p.x1() - p.x0()) * f + p.downX() * off, z = p.z0() + (p.z1() - p.z0()) * f + p.downZ() * off;
                double holds = Math.min(most / len, holds(rock, x, z, deep, u));
                out.add(new Spot(x, z, deep, (p.x1() - p.x0()) / p.length(), (p.z1() - p.z0()) / p.length(), len, holds,
                        rate * p.speed() * kind.rate * least / (len * holds * DAYS), Quake.Cause.valueOf(kind.name())));
            }
        }
    }

    /** Away from the borders the plates give a little too: one old weak spot in each square, mostly a small one. */
    private void inside(List<Spot> out, Rock rock, int i, int j, double rate) {
        long s = Simplex.mix(seed ^ (j * CELLS + i + 1) * 0xD6E8FEB86659FD93L);
        double b = Math.PI * hash(s, 1), deep = 400 + 1200 * hash(s, 2), x = x0 + (i + hash(s, 3)) * Faults.CELL, z = z0 + (j + hash(s, 4)) * Faults.CELL;
        double len = Shaking.breaks(Quakes.sized(hash(s, 5), Quakes.LEAST, INSIDE_MAX - 0.3)), holds = holds(rock, x, z, deep, s);
        out.add(new Spot(x, z, deep, Math.cos(b), Math.sin(b), len, holds, rate / (INSIDE_DAYS * holds), Quake.Cause.INSIDE));
    }

    /** Hard rock holds more, and so does deep rock, which is pressed together harder; the rest is how rough the two sides are there. */
    private static double holds(Rock rock, double x, double z, double deep, long s) {
        return (0.7 + 0.25 * rock.hardness(x, z)) * (0.95 + 0.1 * Math.min(1, deep / 2000)) * Grid.lerp(0.85, 1.15, hash(s, 7));
    }

    /** The rock at sea level, looked at once per square of {@link #LOOK}, as that is most of the work. */
    private static final class Rock {
        private final RockField field;
        private final Map<Long, Double> known = new HashMap<>();

        Rock(WorldNoise wn) {
            field = new RockField(wn);
        }

        double hardness(double x, double z) {
            int i = (int) Math.floor(x / LOOK), j = (int) Math.floor(z / LOOK);
            return known.computeIfAbsent((long) i << 32 | j & 0xFFFFFFFFL, k -> {
                field.column(i * LOOK + LOOK / 2, j * LOOK + LOOK / 2);
                return field.hardness(0);
            });
        }
    }

    static double hash(long s, int k) {
        return Simplex.hash01(s, k, 0);
    }
}
