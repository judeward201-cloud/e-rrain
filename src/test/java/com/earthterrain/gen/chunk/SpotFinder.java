package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.region.RegionStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds water spots (rivers, lake shores, region-border crossings, steep reaches) by scanning an area, so chunk tests
 * don't depend on fixed coordinates that move whenever the base terrain changes (G1.9.12.1).
 *
 * <p>Deterministic: the area is scanned in tiles in a fixed order on a {@code step} grid, and matches closer than
 * {@code spacing} to an earlier one are dropped. Results are cached in memory and in {@code build/spotfinder/} by seed,
 * {@link RegionStore#GENERATOR_VERSION}, a hash of the compiled code that makes the columns, a hash of the flags a test can
 * change, area and kind (G5.4.33). So changed code is scanned anew, and the files of other code are removed at the first use.
 */
public final class SpotFinder {
    private SpotFinder() {}

    public record Spot(int x, int z) {
        @Override public String toString() { return "(" + x + ", " + z + ")"; }
    }

    /** One sampled column, the fields the kinds need. {@code pond}: a pool or oxbow lake of a floodplain, whose ragged shore is meant (G1.7.1). */
    public record Col(int surfaceY, int waterTop, boolean river, boolean lake, boolean pond) {
        public boolean wet() { return waterTop > surfaceY; }
        public boolean wetRiver() { return wet() && river; }
        public boolean wetLake() { return wet() && lake && !pond; }
    }

    /** Samples columns near the spot being tested (within {@link #MARGIN} of the scanned tile). */
    public interface Probe {
        Col at(int x, int z);
        int regionBlocks();
    }

    /** What to look for. {@code name} is part of the cache key: change it when the test changes. */
    public interface Kind {
        String name();
        boolean test(Probe p, int x, int z);
    }

    public static Kind kind(String name, java.util.function.BiFunction<Probe, int[], Boolean> f) {
        return new Kind() {
            @Override public String name() { return name; }
            @Override public boolean test(Probe p, int x, int z) { return f.apply(p, new int[] {x, z}); }
        };
    }

    /** How far a kind may look from the tested column. */
    public static final int MARGIN = 16;
    private static final int TILE = 64;
    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** River water. */
    public static final Kind RIVER = kind("river", (p, q) -> p.at(q[0], q[1]).wetRiver());
    /** Lake water (a real lake, no floodplain pool). */
    public static final Kind LAKE = kind("realLake", (p, q) -> p.at(q[0], q[1]).wetLake());

    /** Lake water with dry ground 3 blocks away in one of the four directions. */
    public static final Kind LAKE_SHORE = kind("realLakeShore", (p, q) -> {
        if (!p.at(q[0], q[1]).wetLake()) return false;
        for (int[] d : DIRS) if (!p.at(q[0] + 3 * d[0], q[1] + 3 * d[1]).wet()) return true;
        return false;
    });

    /** River water with lake water at most 6 blocks away in one of the four directions. */
    public static final Kind RIVER_INTO_LAKE = kind("riverIntoRealLake", (p, q) -> {
        if (!p.at(q[0], q[1]).wetRiver()) return false;
        for (int[] d : DIRS) for (int k = 1; k <= 6; k++) if (p.at(q[0] + k * d[0], q[1] + k * d[1]).wetLake()) return true;
        return false;
    });

    /** River meets river at the same level: river water 6 blocks away in at least three of eight directions, at the same top. */
    public static final Kind RIVER_JOIN = kind("riverJoin", (p, q) -> {
        Col c = p.at(q[0], q[1]);
        if (!c.wetRiver()) return false;
        int arms = 0;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) continue;
            Col o = p.at(q[0] + 6 * dx, q[1] + 6 * dz);
            if (o.wetRiver() && o.waterTop() == c.waterTop()) arms++;
        }
        return arms >= 3;
    });

    /** River water with dry ground at most 12 blocks away in one of the four directions. */
    public static final Kind RIVER_SHORE = kind("riverShore", (p, q) -> p.at(q[0], q[1]).wetRiver() && dryBeside(p, q[0], q[1]) != null);

    /** The nearest dry spot within 12 blocks of x, z along the axes, or null. */
    static Spot dryBeside(Probe p, int x, int z) {
        for (int r = 4; r <= 12; r += 4) for (int[] d : DIRS) if (!p.at(x + d[0] * r, z + d[1] * r).wet()) return new Spot(x + d[0] * r, z + d[1] * r);
        return null;
    }

    /** River water whose neighbour 4 blocks on, across a region border, is river water too. */
    public static final Kind RIVER_REGION_BORDER = kind("riverRegionBorder", (p, q) -> {
        if (!p.at(q[0], q[1]).wetRiver()) return false;
        int rb = p.regionBlocks();
        for (int[] d : DIRS) {
            int nx = q[0] + 4 * d[0], nz = q[1] + 4 * d[1];
            boolean crosses = Math.floorDiv(nx, rb) != Math.floorDiv(q[0], rb) || Math.floorDiv(nz, rb) != Math.floorDiv(q[1], rb);
            if (crosses && p.at(nx, nz).wetRiver()) return true;
        }
        return false;
    });

    /** River water with river water at most 8 blocks away whose top is at least {@code drop} lower. */
    public static Kind steepRiver(int drop) {
        return kind("steepRiver" + drop, (p, q) -> {
            Col c = p.at(q[0], q[1]);
            if (!c.wetRiver()) return false;
            for (int[] d : DIRS) for (int k = 2; k <= 8; k += 2) {
                Col o = p.at(q[0] + k * d[0], q[1] + k * d[1]);
                if (o.wetRiver() && c.waterTop() - o.waterTop() >= drop) return true;
            }
            return false;
        });
    }

    /** A river step of 2 or more: where the river falls fast. */
    public static final Kind STEEP_RIVER = steepRiver(2);
    /** A river step of 4 or more: where a dam (pond above a wall) could form. */
    public static final Kind DAM_CANDIDATE = steepRiver(4);


    /** River water with sea (wet, neither river nor lake) 8 blocks away in one of the four directions. */
    public static final Kind RIVER_MOUTH = kind("riverMouth", (p, q) -> {
        if (!p.at(q[0], q[1]).wetRiver()) return false;
        for (int[] d : DIRS) {
            Col o = p.at(q[0] + 8 * d[0], q[1] + 8 * d[1]);
            if (o.wet() && !o.river() && !o.lake()) return true;
        }
        return false;
    });

    /** Where each test seed is searched by {@link #spots}: areas known to have plenty of rivers and lakes. */
    private static int[] area(long seed) {
        if (seed == 8675309L) return new int[] {2000, 6000, 7000, 8500};
        if (seed == 42L) return new int[] {-1500, 2500, 1500, 5000};
        if (seed == 6686600550379519916L) return new int[] {-2500, 800, -1000, 2200};
        if (seed == -3294494826543464997L) return new int[] {0, 0, 3000, 3000};
        throw new IllegalArgumentException("no search area for seed " + seed);
    }

    /** Up to {@code n} spots of {@code kind} on the seed's search area, 16-block grid, at least 256 blocks apart. */
    public static List<Spot> spots(long seed, Kind kind, int n) {
        int[] a = area(seed);
        // River mouths are rare (7-9 in the whole region): search further north too. Terrain batch 4 left one in the area
        // (region (0,0): 7 on main, 9 on the batch).
        if (seed == 8675309L && kind == RIVER_MOUTH) a = new int[] {2000, 4500, 7000, 8500};
        return find(seed, a[0], a[1], a[2], a[3], 16, 256, n, kind);
    }

    /** {@link #spots}, failing unless at least {@code min} were found, so a test never passes on nothing. */
    public static List<Spot> atLeast(long seed, Kind kind, int n, int min) {
        List<Spot> l = spots(seed, kind, n);
        if (l.size() < min) throw new AssertionError("only " + l.size() + " " + kind.name() + " spots on seed " + seed + ": " + l);
        return l;
    }

    /**
     * Lowland squares of {@link AreaPick#SIDE} with a plan river, corner spots, read from the maps of one region (no columns): the most
     * river first, at least {@code min} of them or the test fails. For tests about flat land, whose fixed windows kept turning into hills.
     */
    public static List<Spot> lowRiverSquares(RiverScan.Source src, int rx, int rz, int n, int min) {
        List<Spot> l = AreaPick.low(src, rx, rz).stream().limit(n).map(g -> new Spot(g.x(), g.z())).toList();
        if (l.size() < min) throw new AssertionError("only " + l.size() + " lowland squares with a river in region " + rx + "," + rz);
        return l;
    }

    /** Middle of the first lake with lake cells all round it out to {@code radius} blocks, in the given regions (rx, rz) in turn. */
    public static Spot wideLake(RiverScan.Source src, int radius, int[]... regions) {
        for (int[] r : regions) {
            RegionMaps m = src.region(r[0], r[1]);
            int k = radius / m.cellSize;
            for (int j = m.margin; j < m.n - m.margin; j++) search:
            for (int i = m.margin; i < m.n - m.margin; i++) {
                int c = j * m.n + i;
                if (!m.isLake(c)) continue;
                for (int dj = -k; dj <= k; dj++) for (int di = -k; di <= k; di++)
                    if (di * di + dj * dj <= k * k && !m.isLake(c + dj * m.n + di)) continue search;
                return new Spot(m.originX + i * m.cellSize + m.cellSize / 2, m.originZ + j * m.cellSize + m.cellSize / 2);
            }
        }
        throw new AssertionError("no lake " + 2 * radius + " wide in the regions searched");
    }

    private static final Map<String, List<Spot>> MEMO = new ConcurrentHashMap<>();
    static Path cacheDir = Path.of("build", "spotfinder");
    private static String code;

    /** Start of every file name of this code. Works the hash out once a process, and then removes the files of other code. */
    static synchronized String codeTag() {
        if (code == null) {
            code = "v" + RegionStore.GENERATOR_VERSION + "-" + RegionCache.columnCode(SpotFinder.class, RiverScan.Source.class);
            prune(cacheDir, code);
        }
        return code;
    }

    /** Removes the cache files in {@code dir} that don't start with {@code tag}; leaves everything else there alone. */
    static void prune(Path dir, String tag) {
        if (!Files.isDirectory(dir)) return;
        try (var all = Files.list(dir)) {
            for (Path f : all.toList()) {
                String n = f.getFileName().toString();
                // "<seed>_v52_..." is the name before the hash was added.
                if (n.startsWith(tag + "-") || !n.matches("(v\\d+-|-?\\d+_v\\d+_).*\\.(txt|tmp\\d+_\\d+)") || !Files.isRegularFile(f)) continue;
                Files.deleteIfExists(f);
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            // another run is clearing up too
        }
    }

    /**
     * Spots of {@code kind} in [minX, maxX] x [minZ, maxZ] on a {@code step} grid, at least {@code spacing} apart
     * (Chebyshev), at most {@code max} of them, in scan order.
     */
    public static List<Spot> find(long seed, int minX, int minZ, int maxX, int maxZ, int step, int spacing, int max, Kind kind) {
        String key = codeTag() + "-" + RegionCache.switchHash() + "_" + seed + "_" + minX + "_" + minZ + "_" + maxX + "_" + maxZ
                + "_" + step + "_" + spacing + "_" + max + "_" + kind.name();
        return MEMO.computeIfAbsent(key, k -> {
            List<Spot> disk = readCache(k);
            if (disk != null) return disk;
            List<Spot> found = List.copyOf(scan(seed, minX, minZ, maxX, maxZ, step, spacing, max, kind));
            writeCache(k, found);
            return found;
        });
    }

    /** Like {@link #find} but scans every time (no cache), for the helper's own tests. */
    static List<Spot> scan(long seed, int minX, int minZ, int maxX, int maxZ, int step, int spacing, int max, Kind kind) {
        return scan(RiverScan.Source.shared(seed), minX, minZ, maxX, maxZ, step, spacing, max, kind);
    }

    static List<Spot> scan(RiverScan.Source src, int minX, int minZ, int maxX, int maxZ, int step, int spacing, int max, Kind kind) {
        ColumnSampler cs = new ColumnSampler(src);
        int rb = cs.rm.settings().regionSize();
        ColumnSampler.Column tmp = new ColumnSampler.Column();
        List<Spot> out = new ArrayList<>();
        for (int tz = minZ; tz <= maxZ; tz += TILE) {
            for (int tx = minX; tx <= maxX; tx += TILE) {
                int x1 = Math.min(tx + TILE - 1, maxX), z1 = Math.min(tz + TILE - 1, maxZ);
                cs.prepareRivers(tx - MARGIN, tz - MARGIN, x1 + MARGIN, z1 + MARGIN);
                Map<Long, Col> cols = new HashMap<>();
                Probe probe = new Probe() {
                    @Override public Col at(int x, int z) {
                        return cols.computeIfAbsent(((long) x << 32) ^ (z & 0xFFFFFFFFL), k2 -> {
                            cs.sample(x, z, tmp);
                            return new Col(tmp.surfaceY, tmp.waterTop, tmp.river, tmp.lake, tmp.pond);
                        });
                    }
                    @Override public int regionBlocks() { return rb; }
                };
                // Grid points are fixed from minX/minZ, so the result does not depend on the tile size.
                int gz0 = minZ + Math.floorDiv(tz - minZ + step - 1, step) * step;
                int gx0 = minX + Math.floorDiv(tx - minX + step - 1, step) * step;
                for (int z = gz0; z <= z1; z += step) {
                    for (int x = gx0; x <= x1; x += step) {
                        if (!kind.test(probe, x, z)) continue;
                        boolean near = false;
                        for (Spot s : out) if (Math.max(Math.abs(s.x() - x), Math.abs(s.z() - z)) < spacing) { near = true; break; }
                        if (near) continue;
                        out.add(new Spot(x, z));
                        if (out.size() >= max) return out;
                    }
                }
            }
        }
        return out;
    }

    private static List<Spot> readCache(String key) {
        Path f = cacheDir.resolve(key + ".txt");
        if (!Files.isRegularFile(f)) return null;
        try {
            List<Spot> l = new ArrayList<>();
            for (String line : Files.readAllLines(f)) {
                if (line.isBlank()) continue;
                String[] p = line.trim().split(" ");
                l.add(new Spot(Integer.parseInt(p[0]), Integer.parseInt(p[1])));
            }
            return List.copyOf(l);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void writeCache(String key, List<Spot> spots) {
        try {
            Files.createDirectories(cacheDir);
            StringBuilder sb = new StringBuilder();
            for (Spot s : spots) sb.append(s.x()).append(' ').append(s.z()).append('\n');
            Path tmp = cacheDir.resolve(key + ".tmp" + ProcessHandle.current().pid() + "_" + Thread.currentThread().getId());
            Files.writeString(tmp, sb);
            Files.move(tmp, cacheDir.resolve(key + ".txt"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // the cache is only a speed-up
        }
    }
}
