package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.chunk.ColumnSampler;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Tool (G1.6.3): how many cave blocks hold water, per climate, over the main cave field; the time a chunk takes; good pools to visit.
 * Args: seed, then "x,z" for a cross-section of 512 blocks from there (build/caves/water_...png: before on the left, after on the right).
 */
public final class AquiferScan {
    /** Counts for one kind of land. */
    static final class Sum {
        long open, water, lava, walls, down;
        int pieces, some, full, pockets, dry;
        @Override public String toString() {
            return String.format("pockets %4d (%.0f%% without water); cave blocks %8d: water %4.1f%%, lava %.2f%%, left as wall %.2f%%; caves %d: with water %.0f%%, full %.0f%%; highest water %.0f under the ground",
                    pockets, 100.0 * dry / Math.max(1, pockets), open, 100.0 * water / Math.max(1, open), 100.0 * lava / Math.max(1, open), 100.0 * walls / Math.max(1, open),
                    pieces, 100.0 * some / Math.max(1, pieces), 100.0 * full / Math.max(1, pieces), (double) down / Math.max(1, pockets - dry));
        }
    }

    record Pool(int size, int air, int x, int y, int z, String land) {}

    static String land(Aquifers.Pocket p) {
        String high = p.outlet() < 63 ? "sea and shore" : p.outlet() < 130 ? "low" : p.outlet() < 300 ? "hills" : "mountains";
        return high + (high.startsWith("sea") ? "" : p.rain() < 0.25 ? ", dry" : p.rain() < 0.45 ? ", middling" : ", rainy");
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        CaveField f = new CaveField(seed);
        CaveEntrances en = new CaveEntrances(f, src);
        Aquifers aq = new Aquifers(src, f, en, new CaveRivers(src));
        java.util.TreeMap<String, Sum> by = new java.util.TreeMap<>();
        List<Pool> pools = new ArrayList<>();
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int size = 64, lo = -488;
        long tNew = 0, tAsk = 0;
        int chunks = 0;
        for (int gz = -12; gz < 12; gz++) for (int gx = -12; gx < 12; gx++) {
            int x0 = gx * 640, z0 = gz * 640;
            Aquifers.Pocket p = aq.pocket(aq.cellAt(x0 + 32, z0 + 32));
            Sum s = by.computeIfAbsent(land(p), k -> new Sum()), all = by.computeIfAbsent("~all", k -> new Sum());
            cs.prepareRivers(x0 + 32, z0 + 32, x0 + 32, z0 + 32);
            cs.sample(x0 + 32, z0 + 32, c);
            int top = Math.min(500, c.groundY() - 16);
            CaveField.Mask m = f.fill(x0, z0, size, lo, top);
            int h = top - lo + 1;
            byte[] what = new byte[size * size * h];
            for (int cz = 0; cz < size; cz += 16) for (int cx = 0; cx < size; cx += 16) {
                long t0 = System.nanoTime();
                Aquifers.Chunk q = aq.chunk(x0 + cx, z0 + cz, List.of());
                long t1 = System.nanoTime();
                long sum = 0;
                for (int wi = 0; wi < m.bits.length; wi++) for (long b = m.bits[wi]; b != 0; b &= b - 1) {
                    int i = wi << 6 | Long.numberOfTrailingZeros(b), x = i % size, z = i / size % size;
                    if (x >> 4 == cx >> 4 && z >> 4 == cz >> 4) sum += q.at(x0 + x, m.minY + i / (size * size), z0 + z);
                }
                tNew += t1 - t0; tAsk += System.nanoTime() - t1; chunks++;
                if (sum == -1) System.out.println();
                for (int y = lo; y <= top; y++) for (int z = cz; z < cz + 16; z++) for (int x = cx; x < cx + 16; x++) {
                    what[((y - lo) * size + z) * size + x] = m.get(x, y, z) ? q.at(x0 + x, y, z0 + z) : Aquifers.ROCK + 1;
                }
            }
            for (Sum t : new Sum[]{s, all}) {
                t.pockets++;
                if (p.layers().length == 0) t.dry++; else t.down += c.groundY() - p.layers()[p.layers().length - 1].level();
                for (byte b : what) {
                    if (b > Aquifers.ROCK) continue;
                    t.open++;
                    if (b == Aquifers.WATER) t.water++; else if (b == Aquifers.LAVA) t.lava++; else if (b == Aquifers.ROCK) t.walls++;
                }
            }
            pieces(what, size, h, lo, x0, z0, land(p), pools, s, all);
        }
        System.out.printf("seed %d, 576 boxes of 64 blocks over 15 km; pockets and their columns %.2f ms a chunk, asking %.2f ms%n", seed, tNew / 1e6 / chunks, tAsk / 1e6 / chunks);
        by.forEach((k, v) -> System.out.printf("  %-20s %s%n", k, v));
        // Time in chunks side by side, as when a world is made: digging the cave field without and with the groundwater, land lookups included.
        CaveRivers rivers = new CaveRivers(src);
        for (int round = 0; round < 4; round++) {
            Aquifers fresh = new Aquifers(src, f, en, rivers);
            long dig = 0, ask = 0, blocks = 0, sum = 0;
            for (int k = 0; k < 1024; k++) {
                int x0 = k % 32 * 16 - 256, z0 = k / 32 * 16 - 256;
                long t0 = System.nanoTime();
                CaveField.Mask m = f.fill(x0, z0, 16, -508, 60);
                long t1 = System.nanoTime();
                if (m.any) {
                    Aquifers.Chunk q = fresh.chunk(x0, z0, List.of());
                    for (int wi = 0; wi < m.bits.length; wi++) for (long b = m.bits[wi]; b != 0; b &= b - 1) {
                        int i = wi << 6 | Long.numberOfTrailingZeros(b);
                        sum += q.at(x0 + (i & 15), m.minY + (i >> 8), z0 + (i >> 4 & 15));
                        blocks++;
                    }
                }
                dig += t1 - t0; ask += System.nanoTime() - t1;
            }
            System.out.printf("  32 x 32 chunks round 0,0: cave field %.2f ms a chunk, groundwater %.2f ms for %d blocks (%d)%n", dig / 1024e6, ask / 1024e6, blocks / 1024, sum);
        }
        // Entrances: blocks of their tubes that hold water or stay rock.
        int ways = 0, wet = 0, shut = 0;
        for (int cz = -20; cz < 20; cz++) for (int cx = -20; cx < 20; cx++) {
            CaveEntrances.Entrance e = en.at(cx, cz);
            if (e.kind() == 0) continue;
            ways++;
            int[] span = CaveEntrances.span(e);
            int w = 0, r = 0, all = 0;
            for (int gz = Math.floorDiv(e.z() - 40, 16); gz <= Math.floorDiv(e.z() + 40, 16); gz++) for (int gx = Math.floorDiv(e.x() - 40, 16); gx <= Math.floorDiv(e.x() + 40, 16); gx++) {
                Aquifers.Chunk q = aq.chunk(gx * 16, gz * 16, List.of());
                for (int y = span[0]; y <= Math.min(e.y(), span[1]); y++) for (int k = 0; k < 256; k++) {
                    int x = gx * 16 + (k & 15), z = gz * 16 + (k >> 4);
                    if (!CaveEntrances.inside(e, x, y, z)) continue;
                    all++;
                    byte b = q.at(x, y, z);
                    if (b == Aquifers.WATER) w++; else if (b == Aquifers.ROCK) r++;
                }
            }
            if (w > 0) wet++;
            if (r > 0) shut++;
        }
        System.out.printf("  entrances: %d, %d with water at the lower end, %d with some rock left in the way%n", ways, wet, shut);
        pools.sort(Comparator.comparingInt((Pool p) -> -Math.min(p.size, p.air)));
        java.util.Map<String, Integer> shown = new java.util.HashMap<>();
        for (Pool p : pools) if (shown.merge(p.land, 1, Integer::sum) <= 2) System.out.println("  visit " + p);
        for (int i = 1; i < a.length; i++) picture(aq, f, cs, seed, Integer.parseInt(a[i].split(",")[0]), Integer.parseInt(a[i].split(",")[1]));
    }

    /** Connected caves in a box: how many have water, and how many hardly any air. */
    private static void pieces(byte[] what, int n, int h, int lo, int x0, int z0, String land, List<Pool> pools, Sum... sums) {
        int[] stack = new int[what.length];
        for (int i = 0; i < what.length; i++) {
            if (what[i] >= Aquifers.ROCK) continue;
            int sp = 0, wet = 0, air = 0, best = -1;
            stack[sp++] = i;
            if (what[i] == Aquifers.WATER) wet++; else air++;
            what[i] = 9;
            while (sp > 0) {
                int c = stack[--sp], x = c % n, z = c / n % n, y = c / (n * n);
                int[] nb = {x > 0 ? c - 1 : -1, x < n - 1 ? c + 1 : -1, z > 0 ? c - n : -1, z < n - 1 ? c + n : -1, y > 0 ? c - n * n : -1, y < h - 1 ? c + n * n : -1};
                for (int o : nb) if (o >= 0 && what[o] < Aquifers.ROCK) {
                    if (what[o] == Aquifers.WATER) { wet++; best = o; } else air++;
                    what[o] = 9;
                    stack[sp++] = o;
                }
            }
            if (wet + air < 200) continue;
            for (Sum s : sums) { s.pieces++; if (wet > 20) s.some++; if (wet > 0.8 * (wet + air)) s.full++; }
            if (best >= 0) pools.add(new Pool(wet, air, x0 + best % n, best / (n * n) + lo, z0 + best / n % n, land));
        }
    }

    private static void picture(Aquifers aq, CaveField f, ColumnSampler cs, long seed, int x0, int z0) throws Exception {
        int n = 512, lo = -200, top = 220, h = top - lo;
        BufferedImage im = new BufferedImage(n * 2 + 8, h, BufferedImage.TYPE_INT_RGB);
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int cx = 0; cx < n; cx += 16) {
            CaveField.Mask m = f.fill(x0 + cx, z0, 16, lo, top);
            Aquifers.Chunk q = aq.chunk(x0 + cx, z0, List.of());
            cs.prepareRivers(x0 + cx, z0, x0 + cx + 15, z0 + 15);
            for (int x = 0; x < 16; x++) {
                cs.sample(x0 + cx + x, z0 + 8, c);
                for (int y = lo; y < top; y++) for (int side = 0; side < 2; side++) {
                    int rgb;
                    if (y > c.groundY()) rgb = y <= c.waterTop ? 0x3366CC : 0xBFD8EE;
                    else if (y > c.groundY() - 10 || !m.get(x, y, 8)) rgb = 0x5A5650;
                    else {
                        byte b = side == 0 ? Aquifers.AIR : q.at(x0 + cx + x, y, z0 + 8);
                        rgb = b == Aquifers.AIR ? 0xF4EFE0 : b == Aquifers.WATER ? 0x2F7BFF : b == Aquifers.LAVA ? 0xFF7A1A : 0x8A3B2E;
                    }
                    im.setRGB(side * (n + 8) + cx + x, top - 1 - y, rgb);
                }
            }
        }
        new File("build/caves").mkdirs();
        ImageIO.write(im, "png", new File("build/caves/water_" + seed + "_" + x0 + "_" + z0 + ".png"));
    }
}
