package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.ContinentalPlan;
import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.LakeBeds;
import com.earthterrain.gen.core.LostTop;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RiverNetwork;
import com.earthterrain.gen.core.Rivers;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads region maps for block columns. Regions overlap by a margin; within {@link #BLEND} blocks of a region border
 * the continuous fields are cross-faded with the neighbour's copy so borders are seamless.
 * Not thread-safe: make one per chunk / thread.
 */
public final class ColumnSampler {
    public static final int SEA_TOP = 62; // highest ocean water block (sea level 63)
    static final int HEIGHT = 0, SLOPE = 1, TEMP = 2, RAIN = 3, GROUND = 4, SEA_LEVEL_TEMP = 5, BARE = 6, LIFT = 7;
    static final double BLEND = 320;
    /** Region borders are pushed around by smooth noise (up to this many blocks) so they are not straight lines. */
    static final double BORDER_WARP = 160, BORDER_WARP_SCALE = 1400;
    /** Cell-lookup warp for biomes: amplitude and scale in map cells (G1.4.4.2). */
    static final double CELL_WARP = 0.9, CELL_WARP_SCALE = 3.5;
    static final double BANK_REACH = 200;
    /** Debug switch for tools: false draws no rivers (to see the ground they are shaped into). */
    static volatile boolean DEBUG_RIVERS = true;

    public static final class Column {
        public int surfaceY;
        public int waterTop = Integer.MIN_VALUE;
        public BiomeId biome;
        /** The region-map biome before {@link #refineBiome} (audit), and how {@link #biomeAt} picked it. */
        public BiomeId mapBiome;
        public int how;
        public double height, slope, temp, rain;
        public boolean river, lake;
        /** Dry ground at most {@link #BEACH_RISE} above the sea with open sea within {@link #BEACH_REACH} blocks (G1.7.4). */
        public boolean nearSea;
        /** The steep face of a ledge (G1.9.7): bare rock. */
        public boolean ledge;
        /** Slope of the ground with the cliffs and benches of its rock (G1.9.9); {@link #slope} is the map's. */
        public double faceSlope;
        /** Share of bare cliff face in forest ground, 0 to 1 (G1.9.29, {@link SlopeCover#crag}). */
        public double crag;
        /** On a natural levee ({@link Floodplains}): silt under the grass. */
        public boolean levee;
        /** On the sand of a crevasse splay ({@link Splays}), 0 to 1. */
        public double splay;
        /** A sand or gravel bar in a wide river ({@link RiverBars}), dry or a shoal under water, and its share of gravel. */
        public boolean bar;
        public double barGravel;
        /** In or beside the standing water of a floodplain (backswamp ponds, oxbow lakes). */
        boolean pond;
        /** A lake cell is among the cells around the column (it may be dry shore). */
        boolean nearLake;
        /** Top of river, lake or sea water that may lie within a few blocks of this dry column (for caves: G1.6.1.10), or MIN_VALUE. */
        public int waterBeside;
        /** Bed in the middle of the river channel this column belongs to (only where {@link #river} water was drawn). */
        public int channelBed;
        /** For tools: which kind of river the column's channel belongs to (1 region, 2 plan). */
        int debugKind;
        /** Part of an overhanging lip (G1.9.8, {@link Overhangs}): 0 no, 1 rock, 2 turf over a river bank. Then {@link #surfaceY} is its top. */
        int lip;
        /** Lowest block of the lip over open air, or MIN_VALUE: air between it and {@link #floorY}, the ground below. */
        public int roofLo = Integer.MIN_VALUE;
        int floorY;
        /** Over a sea cave (G1.7.2.1.2, {@link SeaCaves}): the gap under {@link #roofLo} holds sea water up to {@link #SEA_TOP}. */
        public boolean seaCave;
        /** Blocks a high sea cliff ({@link SeaCliffs}) lifts the ground here. */
        double seaCliff;
        /** White chalk all through: on the cliffs of {@link ChalkCoast} and what stands before them. */
        boolean chalk;
        /** Land the waves cut down under the sea: a cove, a stack's channel, the open foot of a sea cave or arch. */
        boolean wornSea;

        /** Its biome is the sea's, whatever the map's 32-block cell says. */
        void toSea() {
            wornSea = true;
            biome = com.earthterrain.gen.core.Biomes.sea(temp, false);
        }
        /** {@link #seaCave} open to the sea at both ends; ground of a sea stack or the channel behind it ({@link SeaArches}). */
        boolean arch, stack;
        /** Top of the falling water in front of a waterfall's face, above {@link #waterTop}, or MIN_VALUE (G1.9.15.2.1). */
        public int fallTop = Integer.MIN_VALUE;
        /** Near a waterfall's face; and right below it (its water or bank may touch the water above). */
        boolean nearFall, fallFoot;
        /** Loose rock at the foot of a waterfall ({@link FallRocks}). */
        boolean rubble;
        /** Rim of a waterfall's face: one block of soil on the bare rock. */
        boolean thinSoil;
        /** Over the hollow behind a waterfall ({@link FallCaves}): the stream's bed or bank on top, dry air under {@link #roofLo}. */
        public boolean fallCave;
        /** Where a volcano blew its top off (G4.1.1.12, {@link LostTop}): 1 rubble, 2 the bare rock of the wall. */
        public byte blown;

        /** The ground ends at y, dry and bare. */
        private void blow(int y, boolean wall) {
            if (river || lake || waterTop > surfaceY) biome = com.earthterrain.gen.core.Biomes.landFor(temp, rain);
            surfaceY = y;
            height = y - 62.5;
            waterTop = waterBeside = roofLo = fallTop = Integer.MIN_VALUE;
            river = lake = nearLake = pond = nearSea = levee = bar = seaCave = arch = stack = nearFall = fallFoot = rubble = thinSoil = fallCave = false;
            splay = crag = 0;
            lip = 0;
            ledge = wall;
            faceSlope = wall ? 2.5 : 0;
            blown = (byte) (wall ? 2 : 1);
        }

        /** Takes over everything known of another column. */
        void set(Column o) {
            surfaceY = o.surfaceY; waterTop = o.waterTop; biome = o.biome; mapBiome = o.mapBiome; how = o.how; height = o.height; slope = o.slope;
            temp = o.temp; rain = o.rain; river = o.river; lake = o.lake; nearSea = o.nearSea; ledge = o.ledge; faceSlope = o.faceSlope;
            crag = o.crag; levee = o.levee; splay = o.splay; bar = o.bar; barGravel = o.barGravel; pond = o.pond; nearLake = o.nearLake;
            waterBeside = o.waterBeside; channelBed = o.channelBed; debugKind = o.debugKind; lip = o.lip; roofLo = o.roofLo; floorY = o.floorY;
            seaCave = o.seaCave; seaCliff = o.seaCliff; chalk = o.chalk; wornSea = o.wornSea; arch = o.arch; stack = o.stack; fallTop = o.fallTop; nearFall = o.nearFall;
            fallFoot = o.fallFoot; rubble = o.rubble; thinSoil = o.thinSoil; fallCave = o.fallCave; blown = o.blown;
        }

        /** Top of the ground that has no air under it: below an overhang, else the surface. */
        public int groundY() {
            return roofLo == Integer.MIN_VALUE ? surfaceY : floorY;
        }

        /** Air between an overhang and the ground under it. */
        public boolean gap(int y) {
            return y < roofLo && y > floorY;
        }

        /** Sea water on the floor of a sea cave. */
        public boolean caveWater(int y) {
            return seaCave && y > floorY && y <= SEA_TOP;
        }
    }

    private record Segment(double ax, double az, double bx, double bz, double ha, double hb, double hwa, double hwb, double depth, int kind, long cell, int piece) {}

    public final RegionSource rm;
    private final int inner, cs, rb;
    private final long seed;
    private final RegionMaps[] recent = new RegionMaps[4];
    private int recentNext;
    private List<Segment> segments;
    /** River deltas that can touch the prepared blocks. */
    private List<com.earthterrain.gen.core.Deltas.Delta> deltas = List.of();
    /** The waterfalls near the segments and, per fall and segment, which side of it the piece is on ({@link Falls.Fall#side}). */
    private List<Falls.Fall> falls = List.of();
    private byte[][] fallSides = new byte[0][];
    /** Per fall, for the column being sampled: side it is on (0: too far away) and how strongly the face holds. */
    private int[] colSide = new int[0];
    private double[] colHold = new double[0];
    private int segMinX, segMinZ, segMaxX, segMaxZ;

    private static final ThreadLocal<ColumnSampler> LOCAL = new ThreadLocal<>();

    /** A sampler reused by the current thread (for per-block callers such as biome lookups). */
    public static ColumnSampler forThread(RegionSource rm) {
        ColumnSampler s = LOCAL.get();
        if (s == null || s.rm != rm) {
            s = new ColumnSampler(rm);
            LOCAL.set(s);
        }
        return s;
    }

    public ColumnSampler(RegionSource rm) {
        this.rm = rm;
        this.inner = rm.settings().cellsPerRegion();
        this.cs = rm.settings().cellSize();
        this.rb = rm.settings().regionSize();
        this.seed = rm.seed();
    }

    public RegionMaps region(int rx, int rz) {
        for (RegionMaps r : recent) if (r != null && r.rx == rx && r.rz == rz) return r;
        RegionMaps r = rm.region(rx, rz);
        recent[recentNext] = r;
        recentNext = (recentNext + 1) & 3;
        return r;
    }

    int cellSize() {
        return cs;
    }

    RegionMaps ownerOfCell(int gi, int gj) {
        return region(Math.floorDiv(gi, inner), Math.floorDiv(gj, inner));
    }

    private static float[] field(RegionMaps r, int field) {
        return switch (field) {
            case HEIGHT, GROUND -> r.height;
            case BARE -> r.bare;
            case SLOPE -> r.slope;
            case TEMP -> r.temp;
            case SEA_LEVEL_TEMP -> r.tsl;
            default -> r.rain;
        };
    }

    private static double bilinearIn(RegionMaps r, float[] a, double gx, double gz) {
        int i = (int) Math.floor(gx), j = (int) Math.floor(gz);
        double fx = gx - i, fz = gz - j;
        int c = r.index(i, j), n = r.n;
        double top = a[c] + (a[c + 1] - a[c]) * fx, bot = a[c + n] + (a[c + n + 1] - a[c + n]) * fx;
        return top + (bot - top) * fz;
    }

    /**
     * Cubic (Catmull-Rom) interpolation for the ground height: passes through the cell values like the bilinear one,
     * but the slope carries on across cell centres. Bilinear slopes jump there, which drew dead straight ridge lines
     * along the 32-block grid on smooth mountainsides (G1.9.11).
     */
    private static double cubicIn(RegionMaps r, float[] a, double gx, double gz) {
        int i = (int) Math.floor(gx), j = (int) Math.floor(gz);
        double t = gx - i, u = gz - j;
        double w0 = t * (-0.5 + t * (1 - 0.5 * t)), w1 = 1 + t * t * (1.5 * t - 2.5);
        double w2 = t * (0.5 + t * (2 - 1.5 * t)), w3 = t * t * (0.5 * t - 0.5);
        int n = r.n, c = r.index(i, j) - n;
        double p0 = w0 * a[c - 1] + w1 * a[c] + w2 * a[c + 1] + w3 * a[c + 2]; c += n;
        double p1 = w0 * a[c - 1] + w1 * a[c] + w2 * a[c + 1] + w3 * a[c + 2]; c += n;
        double p2 = w0 * a[c - 1] + w1 * a[c] + w2 * a[c + 1] + w3 * a[c + 2]; c += n;
        double p3 = w0 * a[c - 1] + w1 * a[c] + w2 * a[c + 1] + w3 * a[c + 2];
        return u * (-0.5 + u * (1 - 0.5 * u)) * p0 + (1 + u * u * (1.5 * u - 2.5)) * p1
                + u * (0.5 + u * (2 - 1.5 * u)) * p2 + u * u * (0.5 * u - 0.5) * p3;
    }

    private static double interpolate(RegionMaps r, int field, double gx, double gz) {
        if (field == LIFT) return r.bare == r.height ? 0 : bilinearIn(r, r.height, gx, gz) - bilinearIn(r, r.bare, gx, gz);
        return field == GROUND ? cubicIn(r, r.bare, gx, gz) : bilinearIn(r, field(r, field), gx, gz);
    }

    // Border weights for the last block passed to borderWeights (owner region, neighbour regions, neighbour weights).
    private int bX = Integer.MIN_VALUE, bZ, bRx, bRz, bNx, bNz;
    private double bWx, bWz;

    /**
     * Which regions a block blends between. The border is warped by noise, so regions are irregular shapes rather
     * than squares; the warp is fixed by the seed, so the result never depends on generation order.
     */
    private void borderWeights(int x, int z) {
        if (x == bX && z == bZ) return;
        bX = x; bZ = z;
        Simplex wn = rm.noise().surface;
        double wx = x + 0.5 + BORDER_WARP * wn.noise(x / BORDER_WARP_SCALE + 71.1, z / BORDER_WARP_SCALE - 13.7);
        double wz = z + 0.5 + BORDER_WARP * wn.noise(x / BORDER_WARP_SCALE - 44.4, z / BORDER_WARP_SCALE + 92.9);
        bRx = (int) Math.floor(wx / rb);
        bRz = (int) Math.floor(wz / rb);
        double fx = wx - (double) bRx * rb, fz = wz - (double) bRz * rb;
        bNx = bRx; bNz = bRz; bWx = 0; bWz = 0;
        if (fx < BLEND) { bNx = bRx - 1; bWx = 0.5 * (1 - Grid.smoothstep(0, BLEND, fx)); }
        else if (rb - fx < BLEND) { bNx = bRx + 1; bWx = 0.5 * (1 - Grid.smoothstep(0, BLEND, rb - fx)); }
        if (fz < BLEND) { bNz = bRz - 1; bWz = 0.5 * (1 - Grid.smoothstep(0, BLEND, fz)); }
        else if (rb - fz < BLEND) { bNz = bRz + 1; bWz = 0.5 * (1 - Grid.smoothstep(0, BLEND, rb - fz)); }
    }

    /** How far a high sea cliff lifts the ground here ({@link SeaCliffs}); sets the steepness of its face. Cheapest tests first. */
    private double seaCliff(int x, int z, double g, double slope, double river, Column out) {
        if (river < SeaCliffs.RIVER_LO) return 0;
        Simplex noise = rm.noise().rock;
        double tough = SeaCliffs.tough(noise, x, z);
        if (tough <= SeaCliffs.TOUGH_LO) return 0;
        double most = seaAround(x, z);
        if (most <= 0) return 0;
        rocks().column(x, z);
        double lift = SeaCliffs.height(tough, Math.min(rocks.hardness(1), rocks.hardness(12)));
        if (lift <= 0) return 0;
        most = awayFromWater(x, z, river, most * SeaCliffs.top(g, lift));
        double face = SeaCliffs.face(g + 0.5 * slope * (2.5 * noise.noise(x / 15.0 + 210, z / 15.0) + noise.noise(x / 5.0, z / 5.0 + 95)), slope);
        lift *= most * face;
        if (lift > 3 && face < 0.97) { out.faceSlope = Math.max(out.faceSlope, 2.5); out.ledge = true; }
        return lift;
    }

    private final double[] chalkBuf = new double[2];

    /** Height over the sea of the level top of a chalk cliff here ({@link ChalkCoast}), 0 where there is none. */
    private double chalkTop(int x, int z, double river) {
        if (river < SeaCliffs.RIVER_LO) return 0;
        double most = seaAround(x, z);
        if (most <= 0) return 0;
        rocks().column(x, z);
        double top = ChalkCoast.top(rm.noise().rock, rocks, x, z, chalkBuf);
        return top <= 0 ? 0 : top * awayFromWater(x, z, river, most);
    }

    /** How much of a raised coast the open sea near a block allows: all at the shore, nothing about 130 blocks inland or in a closed bay. */
    double seaAround(int x, int z) {
        double gx = (x + 0.5) / cs - 0.5, gz = (z + 0.5) / cs - 0.5;
        int i = (int) Math.floor(gx), j = (int) Math.floor(gz);
        double sea = Grid.lerp(Grid.lerp(seaShare(i, j), seaShare(i + 1, j), gx - i), Grid.lerp(seaShare(i, j + 1), seaShare(i + 1, j + 1), gx - i), gz - j);
        return Grid.smoothstep(SeaCliffs.SEA_LO, SeaCliffs.SEA_HI, sea);
    }

    /** {@code most}, less and less toward a river's edge {@code river} blocks away, a lake or a delta. */
    private double awayFromWater(int x, int z, double river, double most) {
        int i = (int) Math.floor((x + 0.5) / cs - 0.5), j = (int) Math.floor((z + 0.5) / cs - 0.5);
        most *= Grid.smoothstep(SeaCliffs.RIVER_LO, SeaCliffs.RIVER_HI, river);
        for (int b = -3; b <= 4 && most > 0; b++) for (int a = -3; a <= 4; a++) {
            RegionMaps r = ownerOfCell(i + a, j + b);
            if (!Float.isNaN(lakes(r)[r.index(i + a, j + b)])) most *= Grid.smoothstep(SeaCliffs.LAKE_LO, SeaCliffs.LAKE_HI, lakeEdgeDist(r, i + a, j + b, x + 0.5, z + 0.5));
        }
        return most > 0 && !deltas.isEmpty() ? most * deltaAway(x + 0.5, z + 0.5) : most;
    }

    private final java.util.HashMap<Long, Double> seaShares = new java.util.HashMap<>();

    /** {@link #exposure} of a map cell, kept: all blocks of a chunk ask for the same few. */
    private double seaShare(int gi, int gj) {
        long key = ((long) gi << 32) ^ (gj & 0xffffffffL);
        Double v = seaShares.get(key);
        if (v == null) {
            if (seaShares.size() > 4096) seaShares.clear();
            RegionMaps r = ownerOfCell(gi, gj);
            int c = r.index(gi, gj);
            seaShares.put(key, v = com.earthterrain.gen.core.Coast.exposure(r.height, r.n, c % r.n, c / r.n));
        }
        return v;
    }

    /** For tests: the map cell size in blocks. */
    int cellSizeForTests() { return cs; }

    /** For tools: blocks from the last sampled column to the nearest river edge. */
    double edgeForTests() { return lastEMin; }

    /** For tools: the smooth ground from the map, without detail or banks. */
    double groundForTests(int x, int z) { return ground(x, z); }

    /** For tests: the region (x, z) that owns a block after the border warp. */
    int[] ownerRegion(int x, int z) {
        borderWeights(x, z);
        return new int[]{bRx, bRz};
    }

    /** Continuous field at a block, cross-faded across (warped) region borders. */
    private double blended(int field, int x, int z) {
        double gx = (x + 0.5) / cs - 0.5, gz = (z + 0.5) / cs - 0.5;
        borderWeights(x, z);
        int rx = bRx, rz = bRz, nx = bNx, nz = bNz;
        double wx = bWx, wz = bWz;
        RegionMaps own = region(rx, rz);
        double v = (1 - wx) * (1 - wz) * interpolate(own, field, gx, gz);
        if (wx > 0) { RegionMaps r = region(nx, rz); v += wx * (1 - wz) * interpolate(r, field, gx, gz); }
        if (wz > 0) { RegionMaps r = region(rx, nz); v += (1 - wx) * wz * interpolate(r, field, gx, gz); }
        if (wx > 0 && wz > 0) { RegionMaps r = region(nx, nz); v += wx * wz * interpolate(r, field, gx, gz); }
        return v;
    }

    /** Nearest map cell to the block along one axis, with a noise-dithered border. */
    private int ditherCell(int x, int z, int axis) {
        // Low-frequency warp bends the cell grid so biome patches aren't squares at aerial scale; the per-block hash
        // still ragged-edges the border. Fixed by the seed, so independent of generation order.
        Simplex wn = rm.noise().surface;
        double ws = cs * CELL_WARP_SCALE;
        double jx = (Simplex.hash01(seed ^ 0xD17E, x, z) - 0.5) * cs * 0.7
                + cs * CELL_WARP * (wn.noise(x / ws + 17.3, z / ws - 61.9) + 0.5 * wn.noise(x / (ws * 0.4) - 8.1, z / (ws * 0.4) + 29.4));
        double jz = (Simplex.hash01(seed ^ 0xD17F, x, z) - 0.5) * cs * 0.7
                + cs * CELL_WARP * (wn.noise(x / ws - 93.7, z / ws + 5.2) + 0.5 * wn.noise(x / (ws * 0.4) + 47.6, z / (ws * 0.4) - 71.3));
        return axis == 0 ? Math.floorDiv((int) Math.floor(x + jx), cs) : Math.floorDiv((int) Math.floor(z + jz), cs);
    }

    private RegionMaps lastBiomeRegion;
    /** How the last {@link #biomeAt} chose (for the audit): 0 own region's map, 1 a neighbour region's map, 2 a biome between clashing regions. */
    int lastHow;
    private int lastGi, lastGj;

    /**
     * The map biome checked against the column's real ground and water (G1.4.7.2-4): the region maps are 32-block cells
     * and the chunk fill moves water and ground within them. Needs {@code out} sampled up to its water and surface and
     * the last {@link #biomeAt} call to be for this column.
     */
    private BiomeId refineBiome(Column out) {
        BiomeId fix = com.earthterrain.gen.core.Biomes.refine(out.biome, out.surfaceY, out.waterTop, out.river || out.lake, out.temp, out.slope);
        if (fix != null) return fix;
        if (!com.earthterrain.gen.core.Biomes.needsLand(out.biome, out.surfaceY, out.waterTop, out.river)) return out.biome;
        RegionMaps r = lastBiomeRegion;
        int[] count = new int[BiomeId.values().length];
        int best = -1;
        for (int d = 1; d <= 3 && best < 0; d++) {
            for (int dj = -d; dj <= d; dj++) for (int di = -d; di <= d; di++) {
                BiomeId b = BiomeId.byId(r.biome[r.index(lastGi + di, lastGj + dj)]);
                if (!com.earthterrain.gen.core.Biomes.isLand(b)) continue;
                if (++count[b.ordinal()] > (best < 0 ? 0 : count[best])) best = b.ordinal();
            }
        }
        return best >= 0 ? BiomeId.values()[best] : com.earthterrain.gen.core.Biomes.landFor(out.temp, out.rain);
    }

    /** Biome for the world (biome source): {@link #biomeAt} checked against the column's ground and water. */
    public BiomeId surfaceBiomeAt(int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xffffffffL);
        int slot = slot(x, z);
        if (cacheKey[slot] == key && cacheVal[slot] != null) return cacheVal[slot];
        sampleCore(x, z, biomeCol);
        // What the waves took away for a sea cave, an arch or a stack is not in the ground of sampleCore (G1.7.2.1.9).
        boolean old = SeaCaves.ENABLED && smallRelief && !biomeCol.river && !biomeCol.lake && (biomeCol.waterTop == Integer.MIN_VALUE || biomeCol.waterTop == SEA_TOP)
                && seaCaves().old.apply(x, z, biomeCol);
        if (!old && SeaCaves.ENABLED && smallRelief && biomeCol.waterTop == Integer.MIN_VALUE && biomeCol.surfaceY < SEA_TOP + WORN_TOP) {
            int floor = seaCaves().seaFloor(x, z);
            if (floor != Integer.MIN_VALUE) { biomeCol.surfaceY = floor; biomeCol.toSea(); }
        }
        cacheSea[slot] = biomeCol.wornSea || old;
        cacheKey[slot] = key; cacheVal[slot] = biomeCol.biome; cacheSurf[slot] = biomeCol.surfaceY;
        return biomeCol.biome;
    }

    /** Cache slot of a column: the 4 x 4 biome columns of a chunk, and 16 x 16 of them in a square, never share one (G1.4.13). */
    private static int slot(int x, int z) {
        return (x >> 2 & 15) | (z >> 2 & 15) << 4;
    }

    /**
     * The surface biomes a chunk stores, 4 x 4 with x running fastest: {@link #surfaceBiomeAt} in the middle of each 4 x 4 blocks, just
     * as the biome source answers, so the world, /locate and structures agree (G1.4.13).
     */
    void chunkBiomes(int minX, int minZ, BiomeId[] out) {
        for (int k = 0; k < 16; k++) out[k] = surfaceBiomeAt(minX + (k & 3) * 4 + 2, minZ + (k >> 2) * 4 + 2);
    }

    /** Ground height of the column {@link #surfaceBiomeAt} last looked at for (x, z) (cave biomes, G1.6.1.4.2). */
    public int surfaceYAt(int x, int z) {
        surfaceBiomeAt(x, z);
        return cacheSurf[slot(x, z)];
    }

    private final int[] cacheSurf = new int[256];
    private final boolean[] cacheSea = new boolean[256];
    /** Highest ground over the sea (blocks) that waves take away down to the sea floor beside a stack. */
    private static final int WORN_TOP = 80;

    /** Whether the biome is not the map's because of the waves. A piece of the old coast ({@link OldCoast}) has the cliff top's; or they made sea of land here: a cove, the channel of a stack, an arch's or a sea cave's open foot. Its biome is sea too (for tests and tools). */
    boolean wornToSea(int x, int z) {
        surfaceBiomeAt(x, z);
        return cacheSea[slot(x, z)];
    }

    /**
     * The cave biome kind at a block position, NONE for the surface biome: the rule the biome source uses, without the
     * registry, so tests can check a whole chunk's biomes (G1.6.1.8). Any height-dependent biome goes through here.
     */
    public com.earthterrain.gen.underground.CaveBiomes.Kind caveKindAt(com.earthterrain.gen.underground.CaveBiomes cb,
            int bx, int by, int bz) {
        if (by >= SEA_TOP) return com.earthterrain.gen.underground.CaveBiomes.Kind.NONE;
        return cb.at(bx, by, bz, surfaceYAt(bx, bz));
    }

    private final long[] cacheKey = new long[256];
    private final BiomeId[] cacheVal = new BiomeId[256];
    private final Column biomeCol = new Column();

    /**
     * Biome at a block. Near a region border the biome is taken from either region in irregular patches, with the
     * neighbour's share growing toward the border, so biomes interleave instead of meeting at a line. Far-apart biomes
     * keep their distance, across borders too ({@link com.earthterrain.gen.core.BiomeGaps}).
     */
    public BiomeId biomeAt(int x, int z) {
        return gapped(mapBiomeAt(x, z), x, z);
    }

    /** {@link com.earthterrain.gen.core.BiomeGaps} at the cell of the last {@link #mapBiomeAt}. */
    private BiomeId gapped(BiomeId b, int x, int z) {
        if (!com.earthterrain.gen.core.BiomeGaps.applies(b)) return b;
        RegionMaps m = lastBiomeRegion;
        int c = m.index(lastGi, lastGj);
        return com.earthterrain.gen.core.BiomeGaps.apply(b, lastGi, lastGj, inner, rm::region, m.temp[c], m.rain[c], m.height[c], rm.noise().surface.noise(x / 260.0 + 51.7, z / 260.0 - 418.3));
    }

    private BiomeId mapBiomeAt(int x, int z) {
        int gi = ditherCell(x, z, 0), gj = ditherCell(x, z, 1);
        borderWeights(x, z);
        int rx = bRx, rz = bRz;
        if (bWx > 0 || bWz > 0) {
            Simplex wn = rm.noise().surface;
            // Coarse patches (~150 blocks) with a ragged edge: a 28-block noise alone speckled the two regions' biomes
            // into salt-and-pepper over the whole 320-block blend band (G1.4.7.6).
            double px = 0.5 + 0.42 * wn.noise(x / 150.0 + 333.3, z / 150.0 - 222.2) + 0.12 * wn.noise(x / 28.0 + 33.3, z / 28.0 - 22.2);
            double pz = 0.5 + 0.42 * wn.noise(x / 150.0 - 555.5, z / 150.0 + 444.4) + 0.12 * wn.noise(x / 28.0 - 55.5, z / 28.0 + 44.4);
            // Compare against the weight of the higher-numbered region of the pair, not the neighbour's: the owner and
            // neighbour swap at the warped border, and testing "px < neighbour weight" would invert the patch pattern
            // there, drawing a line along the border.
            if (bWx > 0) {
                int up = Math.max(bRx, bNx);
                double wUp = bNx == up ? bWx : 1 - bWx;
                rx = px < wUp ? up : up - 1;
            }
            if (bWz > 0) {
                int up = Math.max(bRz, bNz);
                double wUp = bNz == up ? bWz : 1 - bWz;
                rz = pz < wUp ? up : up - 1;
            }
            int same = SNOW_BORDER ? snowRegion(x, z, gi, gj, rx, rz) : -1;
            if (same >= 0) { rx = (same & 1) == 0 ? bRx : bNx; rz = (same & 2) == 0 ? bRz : bNz; }
        }
        RegionMaps r = region(rx, rz);
        lastBiomeRegion = r; lastGi = gi; lastGj = gj;
        lastHow = (rx == bRx && rz == bRz) ? 0 : 1;
        BiomeId chosen = BiomeId.byId(r.biome[r.index(gi, gj)]);
        if (bWx > 0 || bWz > 0) {
            // Where blended regions disagree strongly (snowy taiga against dark forest), don't interleave them:
            // use a biome between the two so the climate steps gradually. Up to four regions blend near a corner.
            int[][] cand = {{bRx, bRz}, {bNx, bRz}, {bRx, bNz}, {bNx, bNz}};
            BiomeId clash = null;
            for (int[] rc : cand) {
                if (rc[0] == rx && rc[1] == rz) continue;
                if ((rc[0] != bRx && bWx == 0) || (rc[1] != bRz && bWz == 0)) continue;
                RegionMaps o = region(rc[0], rc[1]);
                // The regions' maps can be offset by a cell, so look at the neighbouring cells too.
                for (int dj = -1; dj <= 1 && clash == null; dj++) {
                    for (int di = -1; di <= 1 && clash == null; di++) {
                        BiomeId ob = BiomeId.byId(o.biome[o.index(gi + di, gj + dj)]);
                        if (com.earthterrain.gen.core.Biomes.incompatible(chosen, ob)) clash = ob;
                    }
                }
                if (clash != null) break;
            }
            if (clash != null && !keepAtBlendFringe(x, z, rx, rz)) {
                // The biome in between must also fit everything it touches, in its own region (e.g. snowy slopes next
                // to the taiga belt) as well as the neighbours': collect the 3x3 cells of every blended region.
                java.util.List<BiomeId> around = new java.util.ArrayList<>(36);
                for (int[] rc : cand) {
                    if ((rc[0] != bRx && bWx == 0) || (rc[1] != bRz && bWz == 0)) continue;
                    RegionMaps o = region(rc[0], rc[1]);
                    for (int dj = -1; dj <= 1; dj++) {
                        for (int di = -1; di <= 1; di++) around.add(BiomeId.byId(o.biome[o.index(gi + di, gj + dj)]));
                    }
                }
                BiomeId[] ar = around.toArray(new BiomeId[0]);
                // Jungle against snow needs three steps: the middle of the band (both regions weigh in) takes the centre.
                if (otherWeight(rx, rz) >= 0.4) {
                    BiomeId mid = com.earthterrain.gen.core.Biomes.middle(chosen, clash, ar);
                    if (mid != null) { lastHow = 2; return mid; }
                }
                lastHow = 2;
                return com.earthterrain.gen.core.Biomes.between(chosen, clash, ar);
            }
        }
        return chosen;
    }

    /** River and lake water has the river biome, whatever the map's 32-block cell says (G1.4.15). Tools switch this off to compare. */
    static volatile boolean RIVER_WATER = true;

    /** For tests: the rim outside a lake follows the bank down to a lower river (G1.9.31). */
    boolean rimBank = true;

    /** River water over what the map has as land is no sea, though its cell may be (G1.4.17). Tools switch this off to compare. */
    static volatile boolean MOUTH_WATER = true;

    /** Tools switch this off to compare. */
    static volatile boolean SNOW_BORDER = true;

    /**
     * One snow line where regions overlap (G1.4.8.6). Where one region has snow and the other has none, drawing them in patches
     * broke the snowfield into scraps. There the temperature at sea level, blended like the ground, says whether snow lies.
     * Returns which region to draw instead of (rx, rz): bit 0 the neighbour in x, bit 1 in z; or -1 to keep it. High mountains keep theirs.
     */
    private int snowRegion(int x, int z, int gi, int gj, int rx, int rz) {
        double cold = 0, most = 0;
        int snow = 0, land = 0, best = -1;
        double[] w = new double[4];
        for (int k = 0; k < 4; k++) {
            w[k] = ((k & 1) == 0 ? 1 - bWx : bWx) * ((k & 2) == 0 ? 1 - bWz : bWz);
            if (w[k] <= 0) continue;
            RegionMaps m = region((k & 1) == 0 ? bRx : bNx, (k & 2) == 0 ? bRz : bNz);
            int c = m.index(gi, gj);
            if (m.height[c] > com.earthterrain.gen.core.Biomes.SNOW_LINE - 100) return -1;
            BiomeId b = BiomeId.byId(m.biome[c]);
            if (com.earthterrain.gen.core.Biomes.isLand(b)) {
                land |= 1 << k;
                if (com.earthterrain.gen.core.Biomes.snowy(b)) snow |= 1 << k;
            }
            cold += w[k] * (com.earthterrain.gen.core.Biomes.TUNDRA - interpolateTsl(m, x, z));
        }
        if (snow == 0 || snow == land) return -1;
        int fits = cold + snowWander(x, z) > 0 ? snow : land & ~snow;
        int now = (rx == bRx ? 0 : 1) | (rz == bRz ? 0 : 2);
        if ((land >> now & 1) == 0 || (fits >> now & 1) != 0) return -1;
        for (int k = 0; k < 4; k++) if ((fits >> k & 1) != 0 && w[k] > most) { most = w[k]; best = k; }
        return best;
    }

    /** Lets the snow line, on land at region borders and on rivers and lakes, wander some tens of blocks instead of cutting straight across. */
    private double snowWander(int x, int z) {
        return 0.002 * rm.noise().surface.noise(x / 60.0 + 812.5, z / 60.0 - 77.1);
    }

    private double interpolateTsl(RegionMaps m, int x, int z) {
        return bilinearIn(m, m.tsl, (x + 0.5) / cs - 0.5, (z + 0.5) / cs - 0.5);
    }

    /**
     * Whether a clashing block keeps its own biome instead of the in-between one. The in-between band would otherwise
     * stop exactly where the blend zone ends, a straight line along the border (snowy slopes against the taiga band,
     * snow ending on the same line). Blocks taken from the minority region always change; blocks of the majority region
     * keep their biome where a noise is above 3x the other regions' weight, so the band thins out into patches at a
     * distance that wanders with coarse noise. Kept blocks of the two sides stay far apart: a block keeps its biome only
     * where the other regions' weight is below 1/3, i.e. well over 100 blocks from the warped border on either side.
     */
    /** Blend weight of the regions other than (rx, rz) at the last {@link #borderWeights} block. */
    private double otherWeight(int rx, int rz) {
        double wChosen = 1;
        if (bWx > 0) wChosen *= rx == bRx ? 1 - bWx : bWx;
        if (bWz > 0) wChosen *= rz == bRz ? 1 - bWz : bWz;
        return 1 - wChosen;
    }

    private boolean keepAtBlendFringe(int x, int z, int rx, int rz) {
        double other = otherWeight(rx, rz);
        if (other >= 1.0 / 3) return false;
        Simplex wn = rm.noise().surface;
        double coarse = wn.noise(x / 230.0 - 812.3, z / 230.0 + 377.1);
        double fine = wn.noise(x / 24.0 + 141.7, z / 24.0 - 903.9);
        double q = Grid.clamp(0.5 + 0.45 * coarse + 0.3 * fine, 0, 1);
        return q >= 3 * other;
    }

    /** The drawn ground before fine detail, rivers, lakes and the shelf at sea: the map height, smooth between cells ({@link #cubicIn}). */
    double ground(int x, int z) {
        return blended(GROUND, x, z);
    }

    /** About where the surface lies (block y), without rivers, lakes and detail: some 20 times cheaper than {@link #sample}, for sifting spots. */
    public double roughSurface(int x, int z) {
        return ground(x, z) + blended(LIFT, x, z) + 63;
    }

    /** Ground the river network is laid on (bilinear: its paths and levels are tuned to it): the map height without fine detail (fine detail fades out toward river channels). */
    double smoothGround(double x, double z) {
        return blended(HEIGHT, (int) Math.floor(x), (int) Math.floor(z));
    }

    /** {@link #smoothGround} without the shelf before the coast: caves, coves and stacks were cut before it built up. */
    double bareGround(double x, double z) {
        return blended(BARE, (int) Math.floor(x), (int) Math.floor(z));
    }

    /**
     * Close-up detail on slopes, in about -1..1 (G1.9.6). One 48-block fbm read as evenly spaced ripples on every
     * mountainside: two unrelated scales, turned against each other, now share it, and it fades to smooth ground in
     * patches. No domain warp: it stretches the bumps into swirls that show far more than the ripples did.
     */
    /** Half-span (blocks) of the gradient that sets gully direction, and gully depth as a share of the detail amplitude. */
    static final int GULLY_STEP = 12;
    static final double GULLY_DEPTH = 0.9;

    static double fineDetail(com.earthterrain.gen.core.WorldNoise wn, double x, double z) {
        Simplex f = wn.fineDetail;
        double rx = 0.8 * x - 0.6 * z, rz = 0.6 * x + 0.8 * z;
        double patch = Grid.smoothstep(-0.6, 0.6, f.noise(x / 260.0 - 400, z / 260.0 + 250));
        double small = f.fbm(x / 41.0, z / 41.0, 3), broad = f.fbm(rx / 118.0 - 600, rz / 118.0 + 600, 2);
        return (0.1 + 0.6 * patch) * small + 0.75 * broad;
    }

    /** The lake cells near the block being sampled: level, and blocks from the drawn area (see {@link #lakeEdgeDist}), below 0 inside it. */
    private final double[] lakeLevel = new double[16], lakeDist = new double[16];
    private int lakeCount;

    /** Highest lake surface whose drawn area holds a point, or NaN. For tools. */
    double lakeSurfaceAt(double x, double z) {
        return nearLakes(x, z, (int) Math.floor(x / cs - 0.5), (int) Math.floor(z / cs - 0.5));
    }

    /** Collects the lake cells near a point. Returns the highest lake surface whose drawn area holds it, or NaN. */
    private double nearLakes(double x, double z, int i0, int j0) {
        double lakeS = Double.NaN;
        lakeCount = 0;
        for (int dj = -1; dj <= 2; dj++) {
            for (int di = -1; di <= 2; di++) {
                RegionMaps r = ownerOfCell(i0 + di, j0 + dj);
                float s = lakes(r)[r.index(i0 + di, j0 + dj)];
                if (Float.isNaN(s)) continue;
                double d = lakeEdgeDist(r, i0 + di, j0 + dj, x, z);
                if (d < 0 && !(s <= lakeS)) lakeS = s;
                lakeLevel[lakeCount] = s;
                lakeDist[lakeCount++] = d;
            }
        }
        return lakeS;
    }

    /** How fast a stream above its lake comes down inside the lake's drawn area, in blocks per block, by one block at most. */
    static volatile double MOUTH_FALL = 0.3;

    /** How many blocks the block being sampled lies inside the drawn area of the lakes, 0 outside. */
    private double lakeInside() {
        double in = 0;
        for (int k = 0; k < lakeCount; k++) in = Math.max(in, -lakeDist[k]);
        return in;
    }

    Floodplains floodplains;
    private RiverBars bars;
    /** The bar column sampled last lies in level water: none beside it can stand higher. */
    private boolean barLevel;

    /** For tools: see {@link RiverBars#values}. */
    List<double[]> barValues() {
        if (bars == null) bars = new RiverBars(this);
        return bars.values(segments);
    }

    /** The blocks the river pieces were collected for: x and z from, x and z to. */
    int[] prepared() {
        return new int[] {segMinX - 8, segMinZ - 8, segMaxX + 8, segMaxZ + 8};
    }

    /** 0 on the new land of a river delta (which has low banks of its own), rising to 1 some 60 blocks before it begins. */
    private double deltaAway(double x, double z) {
        double most = 0;
        for (com.earthterrain.gen.core.Deltas.Delta d : deltas) {
            double around = (d.sediment(x + 60, z) + d.sediment(x - 60, z) + d.sediment(x, z + 60) + d.sediment(x, z - 60)) / 4;
            most = Math.max(most, d.sediment(x, z) + around);
        }
        return 1 - Grid.smoothstep(0, 0.3, most);
    }

    /** 0 right beside the drawn area of a lake, rising to 1 from 16 blocks off, for the block being sampled. */
    private double lakeAway() {
        double fade = 1;
        for (int k = 0; k < lakeCount; k++) fade = Math.min(fade, Grid.smoothstep(3, 16, lakeDist[k]));
        return fade;
    }

    /** A lake cell is drawn as a disc of this many cells' radius around its centre, give or take LAKE_WOBBLE. */
    static final double LAKE_RADIUS = 0.85, LAKE_WOBBLE = 0.15;

    /**
     * Distance in blocks from a point to the edge of one lake cell's drawn area (negative inside). The area is a disc
     * with a noisy radius, so touching lake cells make a rounded, irregular shore; it used to be a square 2 cells wide,
     * which left straight shores with right-angle steps along cell lines (G1.5.5.18).
     */
    double lakeEdgeDist(RegionMaps r, int gi, int gj, double px, double pz) {
        double d = Math.hypot(px - (gi + 0.5) * cs, pz - (gj + 0.5) * cs);
        double n = rm.noise().surface.noise(px / 37.0 + 300, pz / 37.0 - 900);
        return d - cs * (LAKE_RADIUS + LAKE_WOBBLE * n);
    }

    /** Outside a lake the rim falls away from the water level by this many blocks per block. */
    static final double LAKE_RIM_FALL = 1.0;
    /**
     * The rim stays flush with the water this many blocks out from a lake's drawn area. It must cover a whole block
     * plus the edge wobble: the noisy radius makes {@link #lakeEdgeDist} change by up to ~1.3 per block, so a dry column
     * beside lake water can be more than 1 block from the edge. At 0.75 such a column floored one block below the water
     * and the lake spilled over it (seed 8675309 (3001,1158) after G1.3.4 glacial troughs + G1.9.1 ranges).
     */
    static final double LAKE_RIM_FLUSH = 2.0;

    /**
     * Lowest ground allowed at a block outside every lake's drawn area: flush with the water of a lake whose area is
     * next to it, falling by {@link #LAKE_RIM_FALL} per block of distance from that area, or -infinity if no lake is
     * near. A lake cell is drawn where {@link #lakeEdgeDist} is negative.
     */
    private double lakeRimFloor() {
        double floor = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < lakeCount; k++) {
            // Flush: the top ground block level with the top water block (SEA_TOP + floor(s) = 63 + floor(h)).
            double top = Math.floor(lakeLevel[k]) - 1, f = top - LAKE_RIM_FALL * Math.max(0, lakeDist[k] - LAKE_RIM_FLUSH);
            if (f > floor) { floor = f; lastRimTop = top; }
        }
        return floor;
    }

    /** Lake detail fade eases back to full detail over this many blocks outside a lake's drawn area. */
    static final double LAKE_FADE_REACH = 32;

    /**
     * How much of the ground's roughness a block keeps near lakes, from 0 to 1: none where the ground {@code h} is within {@code lo}
     * blocks of a lake's level inside or beside its drawn area (up to {@code out} blocks off), all of it {@code hi} above or below the water
     * or {@link #LAKE_FADE_REACH} from the area. It eases back with both, so the fade never ends in a step.
     */
    private double lakeFade(double h, double lo, double hi, double out) {
        double fade = 1;
        for (int k = 0; k < lakeCount; k++)
            fade = Math.min(fade, Math.max(Grid.smoothstep(lo, hi, Math.abs(h - lakeLevel[k])), Grid.smoothstep(out, LAKE_FADE_REACH, lakeDist[k])));
        return fade;
    }

    /**
     * Small relief leaves ground this near a lake's level alone, out to where strips are filled: a bump there put columns above or
     * below the water, or on the other side of what {@link #fillStrip} fills, and the lake's edge jumped with it (G1.9.17).
     */
    static final double SHORE_LEVEL = 2, SHORE_OUT = ColumnSampler.STRIP_RUN + 1;

    /** No cliffs where the ground is within the first number of blocks of a lake's level near it; full beyond the second. */
    static final double LAKE_CLIFF_LO = 25, LAKE_CLIFF_HI = 60;

    /**
     * Ragged river edges: bays and points 37 blocks across and jitter 9 blocks across, as shares of the half-width, and
     * the most blocks each may move the edge. Without a limit a wide river's edge moved more blocks than the noise is
     * wide, which broke it up into loose pools behind thin dams of land (G1.5.5.21).
     */
    static volatile double LOW_BAY = 0.3, LOW_BAY_MAX = 8, FINE_BAY = 0.1, FINE_BAY_MAX = 1.5;
    /** Fine detail fades out over this many blocks from a river channel, so river levels follow smooth ground. */
    static final double DETAIL_FADE = 48;
    /** Fine detail fades out where the smooth ground is within this many blocks of a lake's water level. */
    static final double LAKE_DETAIL_FADE = 8;
    /** Bank raggedness fades from full at this distance from the channel edge to none at RAG_FAR. */
    static final double RAG_NEAR = 6, RAG_FAR = 40;
    /** Within this many blocks of a lake, an outlet up to OUTLET_WAVER more than one block below it stays one block below it. */
    static final double OUTLET_REACH = 6, OUTLET_WAVER = 0.35;
    /** Bank height at the channel edge relative to floor(level): -1 is flush with the water surface. For tools. */
    static volatile double BANK_START = -1;
    /** How steeply the built-up bank beside a plan river falls to lower ground (blocks per block). */
    static volatile double PLAN_FILL_FALL = 1;
    /** How far from a stream (blocks) its bank is built up where the ground beside it is lower than its water, falling 1 per block. */
    static final double STREAM_FILL = 16;

    /** A river channel at sea level is gone where the sea is this deep. */
    static final double MOUTH_EASE = 10;

    /** The region's lake levels, the same as the neighbours' where a lake crosses the border (G1.5.5.27). */
    float[] lakes(RegionMaps r) {
        float[] l = r.sharedLakes;
        return l != null ? l : com.earthterrain.gen.core.LakeLevels.of(r, this::region);
    }

    /**
     * The bank between a lake with its water at {@code lake} and the rivers 2 or more blocks lower near it: it rises from
     * each river's water by one block per block (steeper where the river lies more than {@link #BANK_REACH} lower, so it
     * always reaches the lake's level), and the lowest one counts. Infinity if there is no such river. Inside the lake's
     * drawn area and outside it the ground is this same slope, so it has no step at the area's edge.
     */
    private double lakeBank(double lake, double px, double pz, double lowNoise, double fineNoise) {
        double bank = Double.POSITIVE_INFINITY;
        for (Segment s : segments) {
            if (Math.floor(Math.max(0, Math.min(s.ha, s.hb))) >= lake - 1) continue;
            double dx = s.bx - s.ax, dz = s.bz - s.az, len2 = dx * dx + dz * dz;
            double t = len2 > 0 ? Grid.clamp(((px - s.ax) * dx + (pz - s.az) * dz) / len2, 0, 1) : 0;
            double level = Math.floor(Math.max(0, s.ha + (s.hb - s.ha) * t));
            if (level >= lake - 1) continue;
            double hw = s.hwa + (s.hwb - s.hwa) * t;
            double d = Math.hypot(s.ax + dx * t - px, s.az + dz * t - pz);
            double out = Math.max(0, d - Math.max(1, hw + Math.min(LOW_BAY * hw, LOW_BAY_MAX) * lowNoise + Math.min(FINE_BAY * hw, FINE_BAY_MAX) * fineNoise));
            if (out < BANK_REACH) bank = Math.min(bank, level + out * Math.max(1, (lake + 1 - level) / BANK_REACH));
        }
        return bank;
    }

    /** The region's river network with solved levels, built once per region (thread-safe). */
    RiverNetwork network(RegionMaps r) {
        RiverNetwork net = r.rivers;
        if (net != null) return net;
        synchronized (r) {
            if (r.rivers == null) {
                ColumnSampler own = new ColumnSampler(rm);
                com.earthterrain.gen.core.Trunk trunk = com.earthterrain.gen.core.RegionPipeline.planEnabled ? com.earthterrain.gen.core.Trunk.of(r, rm.noise()) : null;
                float[] planFlow = trunk == null ? null : RiverNetwork.planFlow(r, trunk, this::region);
                r.rivers = RiverNetwork.build(r, rm.noise(), own::smoothGround, trunk, RiverNetwork.borderRivers(r, this::region, trunk, planFlow), lakes(r), planFlow);
            }
            return r.rivers;
        }
    }

    private void addPieces(double[] path, int pathOff, double[] level, int levelOff, int pieces, double[] width, int widthOff,
                           double depth, double endLevel, int kind, double[] drop, int dropOff, long cell) {
        for (int k = 0; k < pieces; k++) {
            double ha = level[levelOff + k], hb = k == pieces - 1 ? endLevel : level[levelOff + k + 1];
            if (k < pieces - 1 && drop[dropOff + k + 1] > 0) hb = Math.min(ha, hb + drop[dropOff + k + 1]);
            int o = pathOff + 2 * k;
            // A piece out in the sea (water at or below sea level over ground below it) is the sea: it neither draws a
            // channel nor shapes banks into the coast beside it.
            if (Math.max(ha, hb) <= 0 && inSea(path[o], path[o + 1]) && inSea(path[o + 2], path[o + 3])) continue;
            segments.add(new Segment(path[o], path[o + 1], path[o + 2], path[o + 3], ha, hb, width[widthOff + k], width[widthOff + k + 1], depth, kind, cell, k));
        }
    }

    private boolean inSea(double x, double z) {
        return bareGround(x, z) < 0;
    }

    /** Fall of a river bed per block along it that drops too far between two blocks of a 4-block lattice (G1.6.1.10). */
    private static final double STEEP = 0.3;

    /**
     * Blocks on the centre lines of the collected rivers that are less than {@code halfWidth} wide to a side or have a
     * steep bed, at most
     * {@code spacing} apart along the line, inside the block rectangle: {x, z, x, z, ...}. Which blocks are picked
     * depends only on each river piece, so every caller gets the same ones wherever its rectangle lies. The rectangle
     * has to lie in or near the one given to {@link #prepareRivers}.
     */
    public int[] narrowRiverBlocks(int minX, int minZ, int maxX, int maxZ, double halfWidth, double spacing) {
        int[] out = new int[32];
        int n = 0;
        for (Segment s : segments) {
            if (Math.min(s.hwa, s.hwb) >= halfWidth && Math.abs(s.ha - s.hb) < STEEP * Math.hypot(s.bx - s.ax, s.bz - s.az)) continue;
            if (Math.max(s.ax, s.bx) < minX || Math.min(s.ax, s.bx) > maxX + 1 || Math.max(s.az, s.bz) < minZ || Math.min(s.az, s.bz) > maxZ + 1) continue;
            int pieces = Math.max(1, (int) Math.ceil(Math.hypot(s.bx - s.ax, s.bz - s.az) / spacing));
            for (int k = 0; k < pieces; k++) {
                double t = (k + 0.5) / pieces;
                int x = (int) Math.floor(s.ax + (s.bx - s.ax) * t), z = (int) Math.floor(s.az + (s.bz - s.az) * t);
                if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                if (n == out.length) out = java.util.Arrays.copyOf(out, 2 * n);
                out[n++] = x;
                out[n++] = z;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    private List<Segment> listedFrom;
    private List<double[]> listed;

    /** The collected segments as {ax, az, bx, bz, ha, hb, hwa, hwb, kind, 1 for a waterfall's plunge pool}. */
    List<double[]> debugSegments() {
        if (listedFrom == segments) return listed;
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            Segment g = segments.get(i);
            boolean pool = false; // it has the cell and piece of the stream it lies on, and comes after it
            for (int j = i - 1; j >= 0 && segments.get(j).cell == g.cell && !pool; j--) pool = segments.get(j).piece == g.piece;
            out.add(new double[]{g.ax, g.az, g.bx, g.bz, g.ha, g.hb, g.hwa, g.hwb, g.kind, pool ? 1 : 0});
        }
        listedFrom = segments;
        return listed = java.util.Collections.unmodifiableList(out);
    }

    /**
     * Collects river segments touching the block rectangle (plus a margin for the widest rivers). Plan rivers and
     * region rivers come from one list, the regions' networks, with their widths and levels (G1.5.5.2.3): a plan river
     * is its trunk cells' edges, owned cell by cell like any river, so it is the same in every region.
     */
    public void prepareRivers(int minX, int minZ, int maxX, int maxZ) {
        segments = new ArrayList<>();
        List<Falls.Fall> found = null;
        setFalls(List.of(), new byte[0][]);
        segMinX = minX; segMinZ = minZ; segMaxX = maxX; segMaxZ = maxZ;
        deltas = rm.noise().deltas.near(minX, minZ, maxX, maxZ);
        if (!DEBUG_RIVERS) return;
        int margin = 10; // widest river half-width (60) + bank reach (200), in cells
        int gi0 = Math.floorDiv(minX, cs) - margin, gi1 = Math.floorDiv(maxX, cs) + margin;
        int gj0 = Math.floorDiv(minZ, cs) - margin, gj1 = Math.floorDiv(maxZ, cs) + margin;
        int kp = RiverNetwork.PIECES + 1;
        for (int gj = gj0; gj <= gj1; gj++) {
            for (int gi = gi0; gi <= gi1; gi++) {
                RegionMaps r = ownerOfCell(gi, gj);
                int c = r.index(gi, gj);
                RiverNetwork net = network(r);
                int e = net.edgeOfCell[c];
                if (e < 0) {
                    if (r.isLake(c) && r.height[c] > 0 && r.receiver[c] >= 0) addOutletBeyond(r, c, gi, gj);
                    continue;
                }
                double end = net.level[e * kp + kp - 1];
                // Across a region border the receiving cell belongs to the neighbour: end at its level if that is lower.
                int rc = net.down[c];
                int ri = r.globalI(rc), rj = r.globalJ(rc);
                RegionMaps o = ownerOfCell(ri, rj);
                if (o != r) {
                    RiverNetwork on = network(o);
                    int oe = on.edgeOfCell[o.index(ri, rj)];
                    if (oe >= 0) end = Math.min(end, on.level[oe * kp]);
                }
                // A river coming in over a region border starts no higher than it left the other region (G1.5.5.24).
                double[] lv = net.level;
                int lo = e * kp;
                double start = inflowEnd(r, c, gi, gj);
                if (start < lv[lo]) {
                    lv = java.util.Arrays.copyOfRange(lv, lo, lo + kp);
                    lo = 0;
                    for (int k = 0; k < kp; k++) lv[k] = Math.min(lv[k], start);
                    if (end > start) end = start;
                }
                addPieces(net.path, e * 2 * kp, lv, lo, RiverNetwork.PIECES, net.drawWidth, e * kp, net.depth[e], end, net.plan[e] ? 2 : 1, net.drop, e * kp, Falls.key(gi, gj));
                for (int k = 1; k < RiverNetwork.PIECES; k++) {
                    if (net.drop[e * kp + k] == 0) continue;
                    for (Falls.Fall f : net.falls) {
                        if (f.cell() != Falls.key(gi, gj) || f.k() != k) continue; // a staircase can have two in one cell
                        if (found == null) found = new ArrayList<>();
                        found.add(f);
                        // The plunge pool.
                        segments.add(new Segment(f.x(), f.z(), f.poolX(), f.poolZ(), f.foot(), f.foot(), f.pool(), f.pool(), f.poolDepth(), 1, f.cell(), f.k()));
                    }
                }
            }
        }
        if (found == null) return;
        byte[][] sides = new byte[found.size()][segments.size()];
        for (int i = 0; i < sides.length; i++) for (int s = 0; s < sides[i].length; s++) sides[i][s] = (byte) found.get(i).side(segments.get(s).cell, segments.get(s).piece);
        setFalls(found, sides);
    }

    private void setFalls(List<Falls.Fall> f, byte[][] sides) {
        falls = f;
        fallSides = sides;
        if (colSide.length < f.size()) {
            colSide = new int[f.size()];
            colHold = new double[f.size()];
        }
    }

    /** For tools: the waterfall nearest to a block, or null. */
    Falls.Fall fallNear(int x, int z) {
        prepareRivers(x, z, x, z);
        return falls.stream().min(java.util.Comparator.comparingDouble(f -> Math.hypot(f.x() - x, f.z() - z))).orElse(null);
    }

    /** The giant fall the column being sampled is near, or null, and how far downstream of its face the column lies. */
    private Falls.Fall giant;
    private double giantBeyond, giantHold;

    /** Works out which side of the nearby waterfalls a column is on. */
    private void fallSide(double px, double pz, double fineNoise, Column out) {
        out.nearFall = out.fallFoot = false;
        giant = null;
        for (int i = 0; i < falls.size(); i++) {
            Falls.Fall f = falls.get(i);
            double dx = px - f.x(), dz = pz - f.z(), d2 = dx * dx + dz * dz, far = f.far();
            colSide[i] = 0;
            if (d2 >= far * far) continue;
            double beyond = f.beyond(px, pz) + 0.7 * fineNoise;
            if (i == otherFall) beyond = otherSide;
            colSide[i] = beyond > 0 ? -1 : 1;
            colHold[i] = 1 - Grid.smoothstep(f.near(), far, Math.sqrt(d2));
            out.nearFall = true;
            if (f.giant() != null) { giant = f; giantBeyond = beyond; giantHold = colHold[i]; }
            double foot = f.giant() != null ? 1.5 * f.pool() + 12 : f.pool() + 8;
            out.fallFoot |= beyond > 0 && beyond < (f.giant() != null ? 5 : 3) && d2 < foot * foot;
        }
    }

    /**
     * How much further away (blocks) a river piece counts because a waterfall's face lies between it and the column: the water
     * above a fall and its banks have no say below it, and the other way round, so the drop is one vertical face.
     */
    private double behindFall(int segment) {
        double add = 0;
        for (int i = 0; i < falls.size(); i++) {
            int side = colSide[i], own = fallSides[i][segment];
            if (side != 0 && own != 0 && own != side) add = Math.max(add, colHold[i] >= 0.999 ? BANK_REACH : (falls.get(i).giant() != null ? BANK_REACH : 60) * colHold[i]); // a giant face is still high there: no jump
        }
        return add;
    }

    /**
     * A lake that ends at a region border can leave through an outlet only the region beyond knows: in this region's map the
     * lake drains another way, so the outlet's first cells, which are this region's, had no river. It began from nothing at
     * the border, 45 blocks from the lake's water (seed -2581685313789953974 (11518,-4), G1.5.5.29). Such cells are drawn from
     * the other region's network, where they lead on into its own cells.
     */
    private void addOutletBeyond(RegionMaps r, int c, int gi, int gj) {
        int reach = com.earthterrain.gen.core.LakeLevels.SEEN, kp = RiverNetwork.PIECES + 1;
        for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
            RegionMaps o = ownerOfCell(gi + di * reach, gj + dj * reach);
            if (o == r) continue;
            RiverNetwork on = network(o);
            int e = on.edgeOfCell[o.index(gi, gj)];
            if (e < 0 || on.plan[e] || on.level[e * kp] < lakes(r)[c] - RiverNetwork.OUTLET_DROP) continue;
            int q = o.receiver[on.cellOfEdge[e]];
            for (int steps = 0; q >= 0 && steps < 2 * reach; steps++) {
                RegionMaps w = ownerOfCell(o.globalI(q), o.globalJ(q));
                if (w == o) {
                    addPieces(on.path, e * 2 * kp, on.level, e * kp, RiverNetwork.PIECES, on.drawWidth, e * kp, on.depth[e], on.level[e * kp + kp - 1], 1, on.drop, e * kp, Falls.key(gi, gj));
                    return;
                }
                // Only over this region's lake, and only where it has no river of its own.
                int wc = w.index(o.globalI(q), o.globalJ(q));
                if (w != r || !r.isLake(wc) || network(r).edgeOfCell[wc] >= 0 || on.edgeOfCell[q] < 0) break;
                q = o.receiver[q];
            }
        }
    }

    /** Lowest end level of the rivers of other regions that flow into cell c of r (as r's map has it), or +infinity. */
    private double inflowEnd(RegionMaps r, int c, int gi, int gj) {
        double best = Double.POSITIVE_INFINITY;
        int kp = RiverNetwork.PIECES + 1;
        for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
            if (di == 0 && dj == 0) continue;
            RegionMaps o = ownerOfCell(gi + di, gj + dj);
            if (o == r) continue;
            int u = r.index(gi + di, gj + dj);
            if (u < 0 || u >= r.n * r.n || r.receiver[u] != c) continue;
            RiverNetwork on = network(o);
            int oe = on.edgeOfCell[o.index(gi + di, gj + dj)];
            if (oe >= 0 && !on.plan[oe]) best = Math.min(best, on.level[oe * kp + kp - 1]);
        }
        return best;
    }

    private final Column near = new Column();
    /** Distance from the last sampled column to the nearest channel edge (MAX_VALUE: no river near). */
    private double lastEMin;
    /** Top of the blended river water level at the last sampled column (MIN_VALUE: no river near). */
    private int lastRiverTop = Integer.MIN_VALUE;
    /**
     * Blocks above the nearby water level beyond which {@link #sample} skips its neighbour checks. Water within
     * {@link #STRIP} blocks stands at most ~2.5 blocks above the blended level here (the bank offset on steep rivers).
     */
    static final int DRY_MARGIN = 4;
    /** Tests and tools turn this off to compare with the ground without bumps and ledges (G1.9.7). */
    boolean smallRelief = true;
    private final double[] riser = new double[1], steep = new double[1];
    private com.earthterrain.gen.core.RockField rocks;
    /** Tests turn this off to check the shortcut changes nothing. */
    boolean skipClearlyDry = true;
    /** For tests: how many columns {@link #sampleCore} worked out, neighbours included. */
    long coreSamples;

    /**
     * Samples a column. Banks start flush with the water, so a dry column right beside river or lake water is raised to
     * that water's top if it came out lower (where river levels blend, e.g. at junctions): water never spills over a
     * bank.
     */
    public void sample(int x, int z, Column out) {
        sampleWhole(x, z, out);
        List<LostTop> lost = rm.lostTops();
        if (lost.isEmpty()) return;
        blow(lost, x, z, out);
        if (out.blown != 0 || out.waterTop != Integer.MIN_VALUE || out.roofLo != Integer.MIN_VALUE || out.surfaceY <= SEA_TOP) return;
        for (LostTop t : lost) {
            if (!t.touches(x, z, x, z)) continue;
            int up = t.hummock(x, z);
            if (up > 0) out.blow(out.surfaceY + up, false);
        }
    }

    /** Takes away what volcanoes lost with their tops, and the water that would stand open at the edge of it. Doing it twice changes nothing more. */
    private static void blow(List<LostTop> lost, int x, int z, Column out) {
        for (LostTop t : lost) {
            if (!t.touches(x, z, x, z)) continue;
            int cap = t.cap(x, z);
            if (out.surfaceY > cap || out.waterTop > cap || out.fallTop > cap) out.blow(Math.min(cap, out.surfaceY), t.wall(x, z));
            else if (out.waterTop > out.surfaceY) {
                int beside = Math.min(Math.min(t.cap(x + 1, z), t.cap(x - 1, z)), Math.min(t.cap(x, z + 1), t.cap(x, z - 1)));
                if (beside < out.waterTop) out.blow(out.waterTop, false);
            }
        }
    }

    private void sampleWhole(int x, int z, Column out) {
        sampleGround(x, z, out);
        if (FallCaves.ENABLED && smallRelief && out.nearFall && out.roofLo == Integer.MIN_VALUE) fallCave(x, z, out);
        // Large stacks and arches of the old coast stand in the sea (G1.7.2.1.10).
        if (SeaCaves.ENABLED && smallRelief && !out.river && !out.lake && out.roofLo == Integer.MIN_VALUE && (out.waterTop == Integer.MIN_VALUE || out.waterTop == SEA_TOP)
                && seaCaves().old.apply(x, z, out)) return;
        if (!smallRelief || out.waterTop != Integer.MIN_VALUE || out.roofLo != Integer.MIN_VALUE) return;
        if (SeaCaves.ENABLED && seaCaves().apply(x, z, out)) return;
        if (!Overhangs.ENABLED) return;
        if (overhangs == null) overhangs = new Overhangs(this);
        if (!out.chalk) overhangs.apply(x, z, out); // whole chalk has no layer to weather back
    }

    /** Hollows behind the falls met so far; {@link #NO_CAVE} for a fall without one. */
    private final java.util.Map<Falls.Fall, FallCaves.Cave> fallCaves = new java.util.IdentityHashMap<>();
    private static final FallCaves.Cave NO_CAVE = new FallCaves.Cave(0, 0, 0, 0);
    private final Column beside = new Column();

    /** Opens the hollow behind a waterfall under this column. Keeps the last-column state. */
    private void fallCave(int x, int z, Column out) {
        for (Falls.Fall f : falls) {
            double dx = x + 0.5 - f.x(), dz = z + 0.5 - f.z();
            double reach = f.halfWidth() + FallCaves.DEEPEST + 4;
            if (dx * dx + dz * dz > reach * reach) continue;
            FallCaves.Cave c = fallCaves.computeIfAbsent(f, g -> {
                FallCaves.Cave made = FallCaves.of(g, rocks());
                return made == null ? NO_CAVE : made;
            });
            if (c == NO_CAVE) continue;
            double beyond = f.beyond(x + 0.5, z + 0.5) + 0.7 * rm.noise().surface.noise(x / 9.0, z / 9.0 - 400);
            int air = FallCaves.air(c, beyond, Math.abs(dx * f.uz() - dz * f.ux()));
            if (air == Integer.MIN_VALUE) continue;
            // The roof under the stream, and no water beside the hollow higher than its floor.
            air = Math.min(air, out.surfaceY - FallCaves.ROOF);
            double e = lastEMin; int rt = lastRiverTop, lt = lastLakeTop;
            for (int q = 0; q < 4; q++) {
                sampleGround(x + NB[q][0], z + NB[q][1], beside);
                if (beside.waterTop > c.floor()) air = Math.min(air, beside.surfaceY - 1);
            }
            lastEMin = e; lastRiverTop = rt; lastLakeTop = lt;
            if (air - c.floor() < FallCaves.LOW) continue;
            out.fallCave = true;
            out.roofLo = air + 1;
            out.floorY = c.floor();
            return;
        }
    }

    private Overhangs overhangs;
    private SeaCaves seaCaves;

    SeaCaves seaCaves() {
        if (seaCaves == null) seaCaves = new SeaCaves(rm);
        return seaCaves;
    }

    /** Every second column of the sea caves in a rectangle, as x, z pairs: what digs keeps away from them. */
    public int[] seaCaveBlocks(int minX, int minZ, int maxX, int maxZ) {
        if (!SeaCaves.ENABLED || !smallRelief) return new int[0];
        java.util.stream.IntStream.Builder b = java.util.stream.IntStream.builder();
        for (int tz = minZ >> 4; tz <= maxZ >> 4; tz++) for (int tx = minX >> 4; tx <= maxX >> 4; tx++) {
            if (!seaCaves().any(tx, tz)) continue;
            for (int z = Math.max(minZ, tz << 4); z <= Math.min(maxZ, (tz << 4) + 15); z++) for (int x = Math.max(minX, tx << 4); x <= Math.min(maxX, (tx << 4) + 15); x++)
                if ((x + z & 1) == 0 && seaCaves().has(x, z)) b.add(x).add(z);
        }
        return b.build().toArray();
    }

    /** Off for the ground that {@link Coves} themselves are worked out from. */
    boolean coves = true;
    private Coves coveCuts;

    /** Tiles whose overhangs are kept: enough for a chunk and what lies round it. */
    int lipTiles = 64;

    /** For looking at columns here and there in a wide area, again and again: keeps the overhangs of all of it, and the ground. */
    public void keepLips() {
        lipTiles = 4096;
        kept = new Kept(15);
    }

    /** For filling one chunk: keeps the ground of up to 4,096 columns in it and round it, which are asked for several times over near rivers (G5.2.10). */
    void keepGround() {
        kept = new Kept(12);
    }

    /** Columns {@link #sampleCore} worked out, or null: not kept. Shared with the sampler {@link Overhangs} looks at the ground with. */
    Kept kept;

    /**
     * The last columns {@link #sampleCore} worked out (G5.2.8): checks for strips, falls and overhangs ask for the same ones from many
     * sides. One place per hash, so never more than 2^bits of them: up to about 7 MB for 15 bits, under 1 MB for 12, as long as its sampler lives.
     */
    static final class Kept {
        private final Place[] places;
        private final int shift;

        Kept(int bits) {
            places = new Place[1 << bits];
            shift = 64 - bits;
        }

        /** A column and what {@link #sampleCore} leaves behind in the sampler with it. */
        private static final class Place {
            int x, z, riverTop, lakeTop;
            double edge;
            boolean barLevel;
            final Column c = new Column();
        }

        private int slot(int x, int z) {
            return (int) (Simplex.mix((long) x << 32 | z & 0xFFFFFFFFL) >>> shift);
        }
    }

    /** What {@link com.earthterrain.gen.underground.WaterGuard} last found with this sampler, so it needn't look at the same columns again (G5.2.12). */
    public Object guardLooked;

    /** Whether an overhang (G1.9.8) or the worn face of a waterfall ({@link FallRocks}) stands over or has its root in this column: what is dug here could leave it hanging. */
    public boolean holdsLip(int x, int z) {
        if (FallRocks.ENABLED) for (Falls.Fall f : falls) {
            if (Math.hypot(x + 0.5 - f.x(), z + 0.5 - f.z()) < f.far() && FallRocks.reaches(f.beyond(x + 0.5, z + 0.5))) return true;
        }
        if (!Overhangs.ENABLED || !smallRelief) return false;
        if (overhangs == null) overhangs = new Overhangs(this);
        return overhangs.covers(x, z);
    }

    /** The rocks this sampler reads; set their column before each use. */
    com.earthterrain.gen.core.RockField rocks() {
        if (rocks == null) rocks = new com.earthterrain.gen.core.RockField(rm.noise());
        return rocks;
    }

    /** Map slope at a block. */
    double mapSlope(int x, int z) {
        return blended(SLOPE, x, z);
    }

    /** Blocks the simulation wore off the ground here (its height before erosion less that after), 0 where it was built up. */
    double wornOff(int x, int z) {
        borderWeights(x, z);
        RegionMaps r = region(bRx, bRz);
        int c = r.index(Math.floorDiv(x, cs), Math.floorDiv(z, cs));
        return Math.max(0, r.preHeight[c] - r.height[c]);
    }

    /** How open to the waves the coast is here ({@link com.earthterrain.gen.core.Coast#exposure}). */
    double exposure(int x, int z) {
        borderWeights(x, z);
        RegionMaps r = region(bRx, bRz);
        int c = r.index(Math.floorDiv(x, cs), Math.floorDiv(z, cs));
        return com.earthterrain.gen.core.Coast.exposure(r.height, r.n, c % r.n, c / r.n);
    }

    /** Distance to the nearest river's edge and top of its water, for the column sampled last. */
    double riverDistance() {
        return lastEMin;
    }

    int riverTop() {
        return lastRiverTop;
    }

    /** Top of the river or lake water around that column. */
    int waterNear() {
        return Math.max(lastRiverTop, lastLakeTop);
    }

    /**
     * River segments for the rectangle and {@code around} blocks outside it: those of {@code o} if it has them for the
     * rectangle (they reach 10 cells, and no river shapes ground more than 8 cells away), else collected anew.
     */
    void riversFor(ColumnSampler o, int minX, int minZ, int maxX, int maxZ, int around) {
        rocks = o.rocks(); // with the lattice it has filled
        if (o.segments == null || o.segMinX > minX || o.segMinZ > minZ || o.segMaxX < maxX || o.segMaxZ < maxZ) {
            prepareRivers(minX - around, minZ - around, maxX + around, maxZ + around);
            return;
        }
        segments = o.segments;
        deltas = o.deltas;
        setFalls(o.falls, o.fallSides);
        segMinX = minX - around; segMinZ = minZ - around; segMaxX = maxX + around; segMaxZ = maxZ + around;
    }

    /** River pieces near the point {@link #riverWithin} was last asked about, for {@link #outerBank}. */
    private final List<Segment> nearby = new ArrayList<>();

    /** Whether a river's edge may lie within {@code reach} blocks and a bank's root width of the point. */
    boolean riverWithin(double px, double pz, double reach) {
        reach += ROOT_FAR;
        nearby.clear();
        boolean any = false;
        for (int i = 0, n = segments.size(); i < n; i++) {
            Segment s = segments.get(i);
            double hw = Math.max(s.hwa, s.hwb), far = reach + hw + BEND_REACH + WIDEST; // the river may be far wider at the point than here
            if (Math.min(s.ax, s.bx) - far > px || Math.max(s.ax, s.bx) + far < px || Math.min(s.az, s.bz) - far > pz || Math.max(s.az, s.bz) + far < pz) continue;
            nearby.add(s);
            far = reach + hw;
            any |= Math.min(s.ax, s.bx) - far <= px && Math.max(s.ax, s.bx) + far >= px && Math.min(s.az, s.bz) - far <= pz && Math.max(s.az, s.bz) + far >= pz;
        }
        return any;
    }

    /** Distance from a river's edge at which an undercut bank is rooted, and its smallest half-width. */
    static final double ROOT_NEAR = 5, ROOT_FAR = 8;
    private static final double CUT_HALF_WIDTH = 3.5;
    /** How far along the river its bend is judged (each way, from {@link #BEND_NEAR}), and how much it must turn away (0 straight). */
    private static final double BEND_REACH = 48, BEND_NEAR = 12, BEND = 0.16;
    /** Widest half-width of a river. */
    private static final double WIDEST = 60;

    /**
     * If the point lies a few blocks off the outer bank of a river bend, where the current cuts into it: {unit vector away
     * from the river x, z, distance from its edge, how sharply it bends (above {@link #BEND}), its half-width}; else null. After {@link #riverWithin} for a reach that holds the point.
     * Only the river's own course counts, not streams joining it, other rivers nearby or a waterfall's pool.
     */
    double[] outerBank(double px, double pz) {
        double e = Double.MAX_VALUE, nx = 0, nz = 0, nd = 1, w = 0;
        Segment on = null;
        for (Segment s : nearby) {
            double dx = s.bx - s.ax, dz = s.bz - s.az, len2 = dx * dx + dz * dz;
            double t = len2 > 0 ? Grid.clamp(((px - s.ax) * dx + (pz - s.az) * dz) / len2, 0, 1) : 0;
            double qx = s.ax + dx * t, qz = s.az + dz * t, hw = s.hwa + (s.hwb - s.hwa) * t;
            double d = Math.sqrt((px - qx) * (px - qx) + (pz - qz) * (pz - qz));
            if (d - hw >= e) continue;
            if (d - hw < ROOT_NEAR) return null;
            e = d - hw; w = hw; nx = qx; nz = qz; nd = hw < CUT_HALF_WIDTH ? -1 : d; on = s;
        }
        if (e > ROOT_FAR || nd < 0) return null;
        double ux = (px - nx) / nd, uz = (pz - nz) / nd;
        double up = away(on, false, nx, nz, ux, uz), down = away(on, true, nx, nz, ux, uz), bend = (up + down) / 2;
        // Both ways the river turns away from the bank: beside an S or where it ends the current does not cut in.
        return Math.min(up, down) > 0 && bend > BEND ? new double[] {ux, uz, e, bend, w} : null;
    }

    /**
     * How much the river turns away from the direction (ux, uz) within {@link #BEND_REACH} blocks up or down its course from
     * (nx, nz) on piece {@code s}: mean sine of the angle, 0 straight on; -1 where it ends or joins another before that.
     */
    private double away(Segment s, boolean down, double nx, double nz, double ux, double uz) {
        double sum = 0, x = nx, z = nz, gone = 0, next = BEND_NEAR;
        int n = 0;
        for (int steps = 0; steps < 64; steps++) {
            double ex = down ? s.bx : s.ax, ez = down ? s.bz : s.az, l = Math.sqrt((ex - x) * (ex - x) + (ez - z) * (ez - z));
            for (; next <= gone + l; next += 4) {
                if (next > BEND_REACH) return sum / n;
                double t = l > 0 ? (next - gone) / l : 0, rx = x + (ex - x) * t - nx, rz = z + (ez - z) * t - nz;
                sum -= (rx * ux + rz * uz) / Math.max(1e-6, Math.sqrt(rx * rx + rz * rz));
                n++;
            }
            gone += l; x = ex; z = ez;
            // The main river: the widest piece that goes on from here. A pool has the cell and piece of the stream it lies on, and comes after it.
            Segment on = null;
            for (Segment o : nearby) {
                double gx = (down ? o.ax : o.bx) - x, gz = (down ? o.az : o.bz) - z;
                if (o == s || gx * gx + gz * gz > 0.01 || on != null && (on.cell == o.cell && on.piece == o.piece || Math.max(o.hwa, o.hwb) <= Math.max(on.hwa, on.hwb))) continue;
                on = o;
            }
            if (on == null) return -1;
            s = on;
        }
        return -1;
    }

    /** {@link #sample} without the overhangs: the height map they stand out of. */
    void sampleGround(int x, int z, Column out) {
        sampleCore(x, z, out);
        if (out.waterTop == Integer.MIN_VALUE && out.surfaceY >= SEA_TOP && out.surfaceY <= SEA_TOP + BEACH_RISE) out.nearSea = seaWithin(x, z);
        out.waterBeside = waterBeside(out);
        if (out.waterTop != Integer.MIN_VALUE) {
            if (out.fallFoot) fallingWater(x, z, out);
            return;
        }
        if (out.bar && barLevel) return; // nothing to hold; the four neighbours made bars cost five times a river's columns
        // Flat shore at sea level: a strip between two sea ponds is filled too (G1.5.5.22), nothing else to do there.
        boolean shore = out.surfaceY <= SEA_TOP + 1;
        if (!shore && lastEMin > 6 && !out.nearLake && !out.fallFoot) return;
        // Clearly above any water nearby: neither a strip to fill nor a bank to raise (most columns near water).
        if (!shore && skipClearlyDry && !out.fallFoot && out.surfaceY > Math.max(lastRiverTop, lastLakeTop) + DRY_MARGIN) return;
        for (int q = 0; q < 4; q++) sampleCore(x + NB[q][0], z + NB[q][1], nb[q]);
        if (!out.pond && !out.bar && fillStrip(x, z, out)) return; // land between two ponds of a swamp is no stray dam, nor a bar in a river
        int top = Integer.MIN_VALUE;
        for (Column n : nb) if ((n.river || n.lake) && n.waterTop > top) top = n.waterTop;
        if (top > out.surfaceY) {
            out.surfaceY = top;
            out.height = Math.max(out.height, top - 63);
        }
    }

    /** The water of a fall comes down in the column right below its lip. Keeps the last-column state. */
    private void fallingWater(int x, int z, Column out) {
        double e = lastEMin; int rt = lastRiverTop, lt = lastLakeTop;
        for (int q = 0; q < 4; q++) {
            sampleCore(x + NB[q][0], z + NB[q][1], near);
            if (near.river && !near.fallFoot && near.waterTop > out.waterTop + 1) out.fallTop = Math.max(out.fallTop, near.waterTop);
        }
        lastEMin = e; lastRiverTop = rt; lastLakeTop = lt;
    }

    /** Thin beaches (G1.7.4): highest ground above the sea top, and how far the sea may be, for a beach column. */
    static final int BEACH_RISE = 3, BEACH_REACH = 4;

    /** Open sea (not river or lake water) within {@link #BEACH_REACH} blocks along x or z. Keeps the last-column state. */
    private boolean seaWithin(int x, int z) {
        double e = lastEMin; int rt = lastRiverTop, lt = lastLakeTop;
        boolean sea = false;
        for (int q = 0; q < 4 && !sea; q++) {
            for (int d = 2; d <= BEACH_REACH && !sea; d += 2) {
                sampleCore(x + NB[q][0] * d, z + NB[q][1] * d, near);
                sea = near.waterTop == SEA_TOP && !near.river && !near.lake && near.surfaceY < SEA_TOP;
            }
        }
        lastEMin = e; lastRiverTop = rt; lastLakeTop = lt;
        return sea;
    }

    /** The 4 neighbours: +x, -x, +z, -z (sampled once per {@link #sample} and shared by its checks). */
    private static final int[][] NB = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private final Column[] nb = {new Column(), new Column(), new Column(), new Column()};

    /** Widest strip of flush land between two bodies of water at the same level that is drawn as water instead. */
    static final int STRIP = 5;
    /**
     * Widest run of ground flush with the water (or one block above it) that is filled as a whole. The water beside a strip
     * is often itself a filled strip, so the raw columns hold water a few blocks further on (G1.5.5.27). The limit is on
     * the whole run, not on the distance to each side: that filled only the middle of wider runs and left both ends as
     * strips (batch 4).
     */
    static final int STRIP_RUN = 11;
    /** How far below the water a hollow in a strip may lie to be filled or raised with it. */
    private static final int HOLLOW = 2;

    /**
     * A thin strip of land flush with the water (or one block above it) between two bodies of water at the same level
     * (two rivers, a river running into a lake, two lake basins) reads as a stray dam: fill it with water when
     * same-level water lies within {@link #STRIP} blocks on both sides along x or z, no dry neighbour is lower than
     * the water and no neighbouring water is at another level. Needs {@link #nb} sampled.
     */
    private boolean fillStrip(int x, int z, Column out) {
        int surface = out.surfaceY;
        int top = stripTop(x, z, 0, surface, true);
        if (top == Integer.MIN_VALUE) top = stripTop(x, z, 1, surface, true);
        if (top == Integer.MIN_VALUE) return false;
        // At sea level a lower dry neighbour is just more flat shore (puddle ground): only other water levels stop it.
        boolean sea = top == SEA_TOP;
        for (int q = 0; q < 4; q++) {
            Column n = nb[q];
            if (n.waterTop != Integer.MIN_VALUE ? n.waterTop != top : !sea && n.surfaceY < top && !raisedTo(x + NB[q][0], z + NB[q][1], q, top)) {
                // Not filled, but raised flush: the strip columns beside it count on it not lying below their water (raisedTo).
                if (!sea && surface < top && surface >= top - HOLLOW) {
                    out.surfaceY = top;
                    out.height = Math.max(out.height, top - 63);
                }
                return false;
            }
        }
        boolean riverNb = false;
        for (Column n : nb) riverNb |= n.river;
        // Sea water stays sea (neither flag): only a strip touching a river or lake takes theirs.
        if (out.nearLake) out.lake = true; else if (riverNb || top != SEA_TOP) out.river = true;
        out.waterTop = top;
        out.nearSea = false; // water now, not a beach column
        out.surfaceY = Math.min(out.surfaceY, top - 1);
        out.height = Math.min(out.height, out.surfaceY - 63);
        return true;
    }

    /**
     * Whether the dry column at (nx, nz), neighbour {@code q} of a strip column, is itself raised to at least {@code top}
     * by {@link #sample} (river or lake water at that level beside it, other than the strip column): then it is no low
     * ground the water would spill onto. Ragged shores left flush notches that were kept for such a neighbour (G1.5.5.27).
     */
    private boolean raisedTo(int nx, int nz, int q, int top) {
        int back = q ^ 1; // the direction back to the strip column
        for (int r = 0; r < 4; r++) {
            if (r == back) continue;
            sampleCore(nx + NB[r][0], nz + NB[r][1], near);
            if ((near.river || near.lake) && near.waterTop >= top) return true;
        }
        // A hollow just below the water where a river meets a lake lies in a strip itself: filled too, or raised flush
        // (batch 4). Only where sample gets as far as fillStrip.
        sampleCore(nx, nz, near);
        if (lastEMin > 6 && !near.nearLake || near.surfaceY < top - HOLLOW) return false;
        int surface = near.surfaceY, own = stripTop(nx, nz, 0, surface, false);
        return (own != Integer.MIN_VALUE ? own : stripTop(nx, nz, 1, surface, false)) == top;
    }

    /**
     * Top of the water on both sides of a dry column along an axis (0 x, 1 z) if the ground between is a strip to fill:
     * the same level on both sides and {@code surface} at most one block above it, with either water within {@link #STRIP}
     * both ways or a run of at most {@link #STRIP_RUN} blocks that is flush all along. {@code useNb}: {@link #nb} holds
     * the column's neighbours.
     */
    private int stripTop(int x, int z, int axis, int surface, boolean useNb) {
        int top = Integer.MIN_VALUE, width = 1, far = 0, highest = surface;
        for (int q = 2 * axis; q <= 2 * axis + 1; q++) {
            int found = Integer.MIN_VALUE;
            for (int d = 1; width <= STRIP_RUN; d++, width++) {
                Column c = near;
                if (useNb && d == 1) c = nb[q]; else sampleCore(x + NB[q][0] * d, z + NB[q][1] * d, c);
                if (c.waterTop != Integer.MIN_VALUE) { found = c.waterTop; far = Math.max(far, d); break; }
                if (d >= STRIP && c.surfaceY > surface + 2) return Integer.MIN_VALUE;
                highest = Math.max(highest, c.surfaceY);
            }
            if (found == Integer.MIN_VALUE || surface > found + 1 || q == 2 * axis + 1 && found != top) return Integer.MIN_VALUE;
            top = found;
        }
        // Ground standing well above the water is a bank between two rivers, not a stray dam: only its low notches would fill, as loose puddles.
        if (far <= STRIP) return top == SEA_TOP || highest <= top + 2 ? top : Integer.MIN_VALUE;
        // Sea water only within STRIP: sea ponds on flat shore get raggeder with a longer reach (seaPondStripsFilled).
        return top != SEA_TOP && highest <= top + 1 ? top : Integer.MIN_VALUE;
    }

    /** Top of the rim {@link #lakeRimFloor} last answered with, at the lake's edge. */
    private double lastRimTop;
    private int lastLakeTop = Integer.MIN_VALUE;

    /** For {@link Column#waterBeside}: how near a river's edge, and how low above a lake, a column has to be. */
    private static final double BESIDE_RIVER = 5;
    private static final int BESIDE_LAKE = 12;

    private int waterBeside(Column out) {
        int top = lastEMin <= BESIDE_RIVER ? lastRiverTop : Integer.MIN_VALUE;
        if (out.surfaceY <= (long) lastLakeTop + BESIDE_LAKE) top = Math.max(top, lastLakeTop);
        // Flat ground at sea level is dotted with puddles a block or two wide.
        return out.nearSea || out.surfaceY <= SEA_TOP + 1 ? Math.max(top, SEA_TOP) : top;
    }

    /** While set, {@link #sampleHeight} takes the column to lie on this side ({@link #otherSide}) of the fall. */
    private int otherFall = -1;
    private double otherSide;
    private final Column across = new Column();
    private FallRocks fallRocks;

    /** Package-private for diagnostics ({@code StripDiag}). */
    void sampleCore(int x, int z, Column out) {
        sampleOld(x, z, out);
        List<LostTop> lost = rm.lostTops();
        if (!lost.isEmpty()) blow(lost, x, z, out);
    }

    /** The land as it was before any volcano lost its top. */
    private void sampleOld(int x, int z, Column out) {
        // The collected segments reach 10 cells beyond the prepared rectangle: neighbours a few blocks outside it are fine.
        if (segments == null || x < segMinX - 8 || x > segMaxX + 8 || z < segMinZ - 8 || z > segMaxZ + 8) prepareRivers(x, z, x, z);
        int slot = kept == null ? 0 : kept.slot(x, z);
        Kept.Place k = kept == null ? null : kept.places[slot];
        if (k != null && k.x == x && k.z == z) {
            out.set(k.c);
            lastEMin = k.edge; lastRiverTop = k.riverTop; lastLakeTop = k.lakeTop; barLevel = k.barLevel;
            return;
        }
        if (falls.isEmpty() || !FallRocks.ENABLED) sampleHeight(x, z, out);
        else fallRocks(x, z, out);
        if (kept == null) return;
        if (k == null) kept.places[slot] = k = new Kept.Place();
        k.x = x; k.z = z;
        k.edge = lastEMin; k.riverTop = lastRiverTop; k.lakeTop = lastLakeTop; k.barLevel = barLevel;
        k.c.set(out);
    }

    /** {@link #sampleHeight} with the rock round a waterfall as the fall wore it ({@link FallRocks}). */
    private void fallRocks(int x, int z, Column out) {
        Falls.Fall f = null;
        int at = -1;
        double least = Double.MAX_VALUE, beyond = 0;
        for (int i = 0; i < falls.size(); i++) {
            Falls.Fall g = falls.get(i);
            double d = Math.hypot(x + 0.5 - g.x(), z + 0.5 - g.z());
            if (d < g.far() && d < least) { least = d; f = g; at = i; }
        }
        if (f == null) { sampleHeight(x, z, out); return; }
        beyond = f.beyond(x + 0.5, z + 0.5) + 0.7 * rm.noise().surface.noise(x / 9.0, z / 9.0 - 400);
        boolean below = beyond > 0, face = FallRocks.reaches(beyond);
        double edge = 0, lowEdge = 0;
        int lowRiver = 0;
        if (face) {
            otherFall = at; otherSide = -beyond;
            sampleHeight(x, z, across);
            otherFall = -1;
            edge = lowEdge = lastEMin;
            lowRiver = lastRiverTop;
        }
        sampleHeight(x, z, out); // last: the last column's state is this one's
        if (out.lake || out.nearLake || out.river && !below) return;
        if (fallRocks == null) fallRocks = new FallRocks(rm.noise().smallRelief, seed);
        com.earthterrain.gen.core.RockField rf = rocks();
        rf.column(x, z);
        if (below && !out.river && out.waterTop == Integer.MIN_VALUE) {
            // The gorge's sides; never down to the water beside them.
            double add = fallRocks.gorge(x, z, f, beyond, out.height, lastEMin, rf);
            if (add != 0) {
                out.height = Math.max(out.height + add, Math.min(out.height, lastRiverTop - 62));
                out.surfaceY = 63 + (int) Math.floor(out.height);
                if (fallRocks.bare) { out.ledge = true; out.faceSlope = Math.max(out.faceSlope, 2); }
            }
        }
        if (!face || across.lake || across.nearLake) return;
        Column up = below ? across : out, low = below ? out : across;
        if (!below) edge = lastEMin; else { lowRiver = lastRiverTop; lowEdge = lastEMin; }
        if (up.waterTop > up.surfaceY || out.river && edge < FallRocks.FREE) return;
        int lo = Math.max(low.surfaceY, low.waterTop);
        int top = fallRocks.top(x, z, f, beyond, lo, up.surfaceY, edge, rf);
        if (up.surfaceY - lo > 2) out.thinSoil = true;
        if (below ? top <= lo : top >= up.surfaceY) return;
        boolean wet = low.waterTop > low.surfaceY || lo <= lowRiver && lowEdge <= 8;
        out.river = false;
        out.waterTop = Integer.MIN_VALUE;
        out.channelBed = Integer.MAX_VALUE;
        out.surfaceY = top;
        out.height = top - 62.5;
        out.biome = refineBiome(out); // no water here after all: not the river's biome
        out.rubble = fallRocks.rubble;
        if (fallRocks.roof != Integer.MIN_VALUE && !wet) {
            out.lip = 1;
            out.roofLo = fallRocks.roof;
            out.floorY = fallRocks.floor;
        }
        if (top < up.surfaceY - 1) { // else the rim keeps its soil
            out.ledge = true;
            out.faceSlope = 2.5; // bare rock, no trees from afar
        }
        if (out.roofLo != Integer.MIN_VALUE && !holding && !ledgeHeld(x, z, out)) {
            out.lip = 0;
            out.roofLo = Integer.MIN_VALUE;
            out.floorY = 0;
        }
    }

    /** Set while {@link #ledgeHeld} works out the columns round a ledge, whose own ledges are taken as they come. */
    private boolean holding;
    /** Columns of one ledge that are looked at before it counts as hanging in the air. */
    private static final int LEDGE_COLUMNS = 160;

    /**
     * Whether a ledge of {@link FallRocks} reaches rock standing on the ground, column by column through ledges at a shared height. FallRocks
     * itself takes the ground above the fall to go on level behind the ledge; on a steep hillside it doesn't, and a pillar of three blocks
     * hung in the air (seed 42 (943,8093), terrain batch 51). What isn't held is filled down to the ground, by every column of it alike.
     */
    private boolean ledgeHeld(int x, int z, Column c) {
        double edge = lastEMin;
        boolean bar = barLevel;
        int river = lastRiverTop, lake = lastLakeTop;
        java.util.Map<Long, int[]> seen = new java.util.HashMap<>();
        java.util.ArrayDeque<int[]> todo = new java.util.ArrayDeque<>();
        int[] first = {x, z, c.roofLo, c.surfaceY};
        seen.put((long) x << 32 | z & 0xFFFFFFFFL, first);
        todo.add(first);
        boolean held = false;
        holding = true;
        try {
            while (!held && !todo.isEmpty() && seen.size() < LEDGE_COLUMNS) {
                int[] a = todo.poll();
                for (int k = 0; k < 4 && !held; k++) {
                    int nx = a[0] + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = a[1] + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    long key = (long) nx << 32 | nz & 0xFFFFFFFFL;
                    if (seen.containsKey(key)) continue;
                    Column b = new Column();
                    if (falls.isEmpty()) sampleHeight(nx, nz, b); else fallRocks(nx, nz, b);
                    int[] v = {nx, nz, b.roofLo, b.surfaceY};
                    seen.put(key, v);
                    if (Math.max(a[2], v[2]) > Math.min(a[3], v[3])) continue;
                    if (v[2] == Integer.MIN_VALUE) held = true; else todo.add(v);
                }
            }
        } finally {
            holding = false;
        }
        lastEMin = edge; barLevel = bar; lastRiverTop = river; lastLakeTop = lake;
        return held;
    }

    /** {@link #close} of the last tiles asked for, one place per tile of an 8 x 8 square, and the pieces they were made from. */
    private final int[][] closeTo = new int[64][];
    private final long[] closeTile = new long[64];
    private List<Segment> closeOf;

    /**
     * The collected river pieces that can lie within {@link #BANK_REACH} of a column of the 16-block tile, in their order (G5.2.8): the
     * others have no say in it, and they are most of them, as pieces are collected for far more than one tile.
     */
    int[] close(int tx, int tz) {
        if (closeOf != segments) {
            java.util.Arrays.fill(closeTo, null);
            closeOf = segments;
        }
        int slot = (tx & 7) | (tz & 7) << 3, m = 0, n = segments.size();
        long tile = (long) tx << 32 | tz & 0xFFFFFFFFL;
        if (closeTo[slot] != null && closeTile[slot] == tile) return closeTo[slot];
        int[] out = new int[n];
        // The columns' middles lie up to 10.7 blocks from (px, pz); a ragged edge lies a little further out than the half-width.
        double px = (tx << 4) + 8, pz = (tz << 4) + 8, far = BANK_REACH + 11 + 1.5 * LOW_BAY_MAX;
        for (int i = 0; i < n; i++) {
            Segment s = segments.get(i);
            double dx = s.bx - s.ax, dz = s.bz - s.az, len2 = dx * dx + dz * dz;
            double t = len2 > 0 ? Grid.clamp(((px - s.ax) * dx + (pz - s.az) * dz) / len2, 0, 1) : 0;
            double qx = s.ax + dx * t - px, qz = s.az + dz * t - pz, reach = far + Math.max(1, Math.max(s.hwa, s.hwb));
            if (qx * qx + qz * qz < reach * reach) out[m++] = i;
        }
        closeTile[slot] = tile;
        return closeTo[slot] = java.util.Arrays.copyOf(out, m);
    }

    /** The shelf stays this far under the sea. */
    private static final double SHELF_TOP = -2.5;

    /** The ground, its biome and its water at a column, waterfalls as plain sheer faces. */
    private void sampleHeight(int x, int z, Column out) {
        coreSamples++;
        out.blown = 0;
        out.nearLake = out.levee = out.pond = out.bar = false;
        out.splay = 0;
        out.nearSea = false;
        out.lip = 0;
        out.roofLo = Integer.MIN_VALUE;
        out.seaCave = out.arch = out.stack = out.wornSea = false;
        out.fallTop = Integer.MIN_VALUE;
        out.rubble = out.thinSoil = out.fallCave = false;
        double h = ground(x, z);
        final double base = h;
        out.seaCliff = 0;
        out.chalk = false;
        double slope = blended(SLOPE, x, z);
        out.temp = blended(TEMP, x, z);
        out.rain = blended(RAIN, x, z);
        out.slope = slope;
        out.biome = biomeAt(x, z);
        out.lake = false;
        out.river = false;
        out.channelBed = Integer.MAX_VALUE;
        out.waterTop = Integer.MIN_VALUE;

        // Rivers. One smooth water-level field W shared by the water and the banks: each nearby segment votes with
        // its own level, weighted by closeness to its channel edge. Inside a channel W is that river's level; banks
        // rise from W everywhere, so ground never drops below nearby water and bank shaping never ends in a cliff.
        double px = x + 0.5, pz = z + 0.5;
        // Ragged banks: low-frequency width variation (bays, points) plus a little fine jitter in the channel only.
        double lowNoise = rm.noise().surface.noise(x / 37.0 + 900, z / 37.0);
        double fineNoise = rm.noise().surface.noise(x / 9.0, z / 9.0 - 400);
        fallSide(px, pz, fineNoise, out);
        double wSum = 0, lSum = 0, l2Sum = 0, eMin = Double.MAX_VALUE, bestRatio = Double.MAX_VALUE, bestD = 0, bestHw = 1, bestDepth = 1, nearSlope = 0, nearRatio = Double.MAX_VALUE;
        int bestKind = 0;
        int[] close = close(x >> 4, z >> 4);
        double planTop = 0, planFill = Double.NEGATIVE_INFINITY;
        for (int si : close) {
            Segment s = segments.get(si);
            double behind = out.nearFall ? behindFall(si) : 0;
            if (behind >= BANK_REACH) continue;
            double dx = s.bx - s.ax, dz = s.bz - s.az, len2 = dx * dx + dz * dz;
            double t = len2 > 0 ? Grid.clamp(((px - s.ax) * dx + (pz - s.az) * dz) / len2, 0, 1) : 0;
            double qx = s.ax + dx * t - px, qz = s.az + dz * t - pz;
            double d = Math.sqrt(qx * qx + qz * qz);
            double hw = s.hwa + (s.hwb - s.hwa) * t;
            double low = Math.min(LOW_BAY * hw, LOW_BAY_MAX) * lowNoise;
            double hwE = Math.max(1, hw + low);
            // Distance from the ragged edge near the channel, from the smooth edge up the valley side: bays and points
            // shape the bank, but would make the steep upper valley side jump by many blocks per block.
            double eS = Math.max(0, d - hw);
            double e = Math.max(0, d - hwE);
            e += (eS - e) * Grid.smoothstep(RAG_NEAR, RAG_FAR, eS);
            e += behind;
            d += behind;
            if (e >= BANK_REACH) continue;
            double level = s.ha + (s.hb - s.ha) * t;
            double fall = 1 - e / BANK_REACH;
            double w = fall * fall / Math.pow(e + 4, 3);
            wSum += w;
            lSum += w * level;
            l2Sum += w * level * level;
            double hwC = Math.max(1, hw + low + Math.min(FINE_BAY * hw, FINE_BAY_MAX) * fineNoise);
            double ratio = d / hwC;
            // How steep the river with the nearest edge is. Not the one with the best ratio: a flat main river 150 blocks off took over
            // from a steep stream 9 blocks off, and the bank stepped by 3 between them (seed 8675309 (3003,7504)).
            if (e < eMin || e == eMin && ratio < nearRatio) {
                eMin = e;
                nearRatio = ratio;
                nearSlope = Math.abs(s.ha - s.hb) / Math.max(1, Math.sqrt(len2));
            }
            // Built-up bank beside a plan river (see PLAN_FILL_FALL), from each plan river's own level.
            // Water at sea level needs none: the bank stood as a ridge on the sea floor round a river's mouth (G1.5.5.23.3).
            if (s.kind == 2 && level >= 1) {
                double fill = Math.floor(level) + BANK_START - PLAN_FILL_FALL * e;
                if (fill > planFill) { planFill = fill; planTop = Math.floor(level) + BANK_START; }
            }
            if (ratio < bestRatio) { bestRatio = ratio; bestD = d; bestHw = hwC; bestDepth = s.depth; bestKind = s.kind; }
        }

        // Lakes: the highest lake surface whose drawn area holds the block; water wherever ground is below it.
        double gx = (x + 0.5) / cs - 0.5, gz = (z + 0.5) / cs - 0.5;
        int i0 = (int) Math.floor(gx), j0 = (int) Math.floor(gz);
        float lakeS = (float) nearLakes(px, pz, i0, j0);
        out.nearLake = !Float.isNaN(lakeS);
        lastLakeTop = Float.isNaN(lakeS) ? Integer.MIN_VALUE : SEA_TOP + (int) Math.floor(lakeS);
        lastEMin = eMin;
        lastRiverTop = wSum > 0 ? SEA_TOP + (int) Math.floor(Math.max(0, lSum / wSum)) : Integer.MIN_VALUE;

        // Fine detail so close-up terrain isn't faceted. It fades out toward river channels, whose levels follow the
        // smooth ground, and where the ground comes near a lake's water level, so lake shores shelve gently into the
        // water instead of standing as noisy steps.
        double amp = Math.min(22, 0.7 * cs) * Grid.clamp(slope, 0, 1) + 1.5;
        double fade = eMin == Double.MAX_VALUE ? 1 : Grid.smoothstep(0, DETAIL_FADE, eMin);
        fade = Math.min(fade, lakeFade(h, 0, LAKE_DETAIL_FADE, 0));
        // Gullies running downhill (G1.9.14) take over part of the fine detail on slopes. Direction from the smooth
        // ground over +-GULLY_STEP blocks, so it does not jump at cell lines.
        double ggx = (bareGround(x + GULLY_STEP, z) - bareGround(x - GULLY_STEP, z)) / (2 * GULLY_STEP);
        double ggz = (bareGround(x, z + GULLY_STEP) - bareGround(x, z - GULLY_STEP)) / (2 * GULLY_STEP);
        double gs = com.earthterrain.gen.core.Gullies.strength(Math.sqrt(ggx * ggx + ggz * ggz));
        double gully = com.earthterrain.gen.core.Gullies.sample(rm.noise().fineDetail, x, z, ggx, ggz);
        h += fade * amp * ((1 - 0.5 * gs) * fineDetail(rm.noise(), x, z) + GULLY_DEPTH * gully);
        // Cliffs where hard beds cross a slope, benches on the soft ones (G1.9.9). Not within the valley sides of a river
        // (their banks rise from its level) nor near a lake's shore or level.
        double desert = com.earthterrain.gen.core.RockField.desert(out.temp, out.rain);
        double share = com.earthterrain.gen.core.RockField.ENABLED ? com.earthterrain.gen.core.RockField.cliffShare(slope, desert) : 0;
        if (share > 0 && eMin != Double.MAX_VALUE) share *= Grid.smoothstep(DETAIL_FADE, BANK_REACH, eMin);
        if (share > 0) share *= lakeFade(h, LAKE_CLIFF_LO, LAKE_CLIFF_HI, 0);
        out.faceSlope = slope;
        if (share > 0) {
            if (rocks == null) rocks = new com.earthterrain.gen.core.RockField(rm.noise());
            rocks.column(x, z);
            h = rocks.cliff(h, share, desert, steep);
            out.faceSlope = slope * steep[0];
        }
        out.crag = 0;
        if (slope > SlopeCover.CRAG_SLOPE) {
            if (rocks == null) rocks = new com.earthterrain.gen.core.RockField(rm.noise());
            if (share <= 0) rocks.column(x, z);
            // The ground's own steepness here: the smooth slope and the fine detail on it, as the cliff step changes them.
            double d = fade * amp * (1 - 0.5 * gs) / 3, f0 = fineDetail(rm.noise(), x, z);
            double sx = ggx + d * (fineDetail(rm.noise(), x + 3, z) - f0), sz = ggz + d * (fineDetail(rm.noise(), x, z + 3) - f0);
            double face = Math.sqrt(sx * sx + sz * sz) * (share > 0 ? steep[0] : 1);
            out.crag = SlopeCover.crag(rm.noise(), x, z, face, rocks.hardness(h));
        }
        if (smallRelief) {
            // Ledges by rock type (G1.9.24): on layered beds, few on chalk, none on basement or volcanic rock; deserts all.
            double shelves = 1;
            if (slope > com.earthterrain.gen.core.SmallRelief.DESERT_SLOPE_LO && com.earthterrain.gen.core.RockField.ENABLED) {
                if (rocks == null) rocks = new com.earthterrain.gen.core.RockField(rm.noise());
                if (share <= 0) rocks.column(x, z);
                shelves = rocks.shelfWeight(h, desert);
            }
            h = com.earthterrain.gen.core.SmallRelief.apply(rm.noise(), x, z, h, slope, Math.min(fade, lakeFade(h, SHORE_LEVEL, LAKE_DETAIL_FADE, SHORE_OUT)), shelves, desert, riser);
        }
        out.ledge = smallRelief && riser[0] > 0.4;

        // Lake rims hold. Just outside the area a lake is drawn in, the ground can dip below the lake (shallow edge
        // cells that are not lake cells, fine detail on a steep rim): the water would stand above that ground. There
        // the ground rises to a rim flush with the water and falls away gently outside it. River valleys shaped below
        // still cut through the rim.
        double rimFloor = Float.isNaN(lakeS) ? lakeRimFloor() : Double.NEGATIVE_INFINITY;
        double lakeNear = !Float.isNaN(lakeS) ? Math.floor(lakeS) : rimFloor > lastRimTop - OUTLET_REACH ? lastRimTop + 1 : Double.NaN;
        // Near a lower river the rim is the same bank the lake stops at inside its drawn area (see bandFloor): left at the
        // lake's level it stood as a dry wall of 8-11 blocks along the area's edge (seed 42 (-276,4437), G1.9.31).
        if (rimBank && rimFloor > Double.NEGATIVE_INFINITY) rimFloor = Math.min(rimFloor, lakeBank(lastRimTop + 1, px, pz, lowNoise, fineNoise));
        h = Math.max(h, rimFloor);
        // A river channel whose water stands higher than a small lake it crosses covers the lake (a deep pool in the
        // river) instead of the lake being a low hole in the river.
        boolean riverOver = wSum > 0 && bestD < bestHw && Math.floor(lSum / wSum) > Math.floor(lakeS);
        // A lake whose drawn area reaches over a lower river beside it (G1.9.18): its water stood 3-5 blocks over the
        // river's. Near the river the lake stops: a bank rising from the river's water up to the lake's level holds both.
        double bandFloor = Double.NEGATIVE_INFINITY;
        if (!Float.isNaN(lakeS) && !riverOver) {
            double bank = lakeBank(Math.floor(lakeS), px, pz, lowNoise, fineNoise);
            if (bank < Math.floor(lakeS) + 1) h = Math.max(h, bandFloor = bank);
        }
        // The built-up bank of a plan river 2 or more blocks above the lake beside it runs on down into the lake. It stopped at
        // the edge of the lake's drawn area, as a dry wall of up to 20 blocks (seed -2581685313789953974 (11526,-205), G1.5.5.28).
        double highBank = Double.NEGATIVE_INFINITY;
        if (!Float.isNaN(lakeS) && !riverOver && planTop > Math.floor(lakeS) && planFill > h) {
            h = highBank = planFill;
        }
        boolean onBank = Math.floor(highBank) >= Math.floor(lakeS) - 1;
        double lakeGround = 0; // how far the ground itself lies below where it would be dry, before a river's channel is cut into it
        if (!Float.isNaN(lakeS) && h < lakeS && !riverOver && !onBank && bandFloor == Double.NEGATIVE_INFINITY) {
            out.lake = true;
            out.waterTop = SEA_TOP + (int) Math.floor(lakeS);
            lakeGround = Math.floor(lakeS) - 1 - h;
            // A river channel running into the lake through its shelving shore: ground just under the lake surface
            // rounds to the lake's top block and would stand as a dry strip between river and lake (G1.5.5.12). The
            // channel is cut on into the lake instead, at any depth, or its bed ends in an underwater ledge (G1.5.5.21).
            if (wSum > 0 && bestD < bestHw && Math.floor(lSum / wSum) >= Math.floor(lakeS) - 1) {
                double k = bestD / bestHw;
                h = Math.min(h, Math.floor(lakeS) - Math.max(1, bestDepth * (1 - k * k)));
            }
            // Flush shore (water rounds away) between the lake and a river at the lake's own water top a few blocks off:
            // a flat band of dry land at the water level, too wide for the strip fill, cut the two apart (G1.5.5.27).
            // It lies one block under water instead.
            if (wSum > 0 && bestD - bestHw < STRIP && Math.floor(Math.max(0, lSum / wSum)) <= Math.floor(lakeS)
                    && Math.max(0, lSum / wSum) >= Math.floor(lakeS) - 1)
                h = Math.min(h, Math.floor(lakeS) - 1.5);
        }

        if (wSum > 0 && !out.lake) {
            // Rivers solved down to a sea mouth below sea level still flow at sea level until they reach the sea: their
            // channel and valley continue to the coast instead of stopping where the level crosses sea level.
            double level = Math.max(0, lSum / wSum);
            // A river less than a block above a lake (one block higher top), in the lake's drawn area, runs in at the lake's level: its level blends down
            // to the lake only over a few blocks, which left a one-block step or a dry flush rim at the mouth (G1.5.5.27).
            if (!Float.isNaN(lakeS) && Math.floor(level) == Math.floor(lakeS) + 1 && level < lakeS + 1) level = lakeS;
            // A steep stream still a block or more above the lake comes down to it over the first blocks of the lake's area, not
            // in a step along its whole edge (seed 8675309 (3390,7276)).
            else if (!Float.isNaN(lakeS) && level > lakeS) level = Math.max(lakeS, level - Math.min(1, MOUTH_FALL * lakeInside()));
            int waterTop = SEA_TOP + (int) Math.floor(level);
            // An outlet's level comes down past one block below the lake right at its edge, and the blend of its bends wavers
            // round that: the water beside the lake's top was two blocks lower in places (seed 8675309 (4295,7630), G1.5.5.19).
            boolean outlet = level < lakeNear - 1 && level >= lakeNear - 1 - OUTLET_WAVER;
            if (outlet) waterTop = SEA_TOP + (int) lakeNear - 1;
            if (bestD < bestHw) {
                double k = bestD / bestHw;
                // Out in the sea the channel eases into the sea floor instead of ending as a pit.
                double cut = Math.max(1, bestDepth * (1 - k * k) * (waterTop > SEA_TOP ? 1 : 1 - Grid.smoothstep(0, MOUTH_EASE, -h)));
                double bed = waterTop - cut;
                h = Math.min(h, bed - 63);
                out.river = true;
                out.channelBed = waterTop - (int) Math.ceil(bestDepth);
                out.debugKind = bestKind;
                out.waterTop = waterTop;
                // A river running out of or along a lake one block below the lake's water, in or right at its drawn area: the lake's
                // water carries on over the channel, so the drop is in the river, not a step at the lake's edge (G1.9.19).
                double lakeTop = Float.isNaN(lakeS) ? rimFloor + 1 : Math.floor(lakeS);
                if (!outlet && lakeTop == waterTop - SEA_TOP + 1 && h < lakeTop - 1) out.waterTop = waterTop + 1;
                // Bars of sand and gravel inside bends and in wide shallow stretches (G1.7.1.1).
                else if (Floodplains.ENABLED && RiverBars.ENABLED && waterTop > SEA_TOP && giant == null && !out.nearLake && Math.floor(level) == Math.floor(lSum / wSum)) {
                    if (bars == null) bars = new RiverBars(this);
                    h = bars.apply(segments, x, z, h, waterTop - 63, lowNoise, fineNoise, () -> lakeAway() * deltaAway(x + 0.5, z + 0.5));
                    out.bar = bars.bar;
                    // Whether water beside it may stand a block higher: only where the level is about to step up, by a lake, or where a river at
                    // another level is near enough to have a say (the blend climbs fast there: seed 42 (2865,11582), 10 blocks from one 3 higher).
                    double mean = lSum / wSum;
                    barLevel = level - Math.floor(level) < 0.85 && l2Sum / wSum - mean * mean < 0.01 && rimFloor == Double.NEGATIVE_INFINITY && nearSlope < 0.05;
                    out.barGravel = bars.gravel;
                    if (out.bar && 63 + Math.floor(h) >= waterTop) {
                        out.river = false;
                        out.channelBed = Integer.MAX_VALUE;
                    }
                }
            } else {
                // Valley side: gentle near the water, then steeper until it meets natural ground. The ragged edge
                // shapes the first few blocks of bank only.
                double eNear = Math.max(0, Math.min(eMin, bestD - bestHw));
                double e = eNear + (eMin - eNear) * Grid.smoothstep(4, RAG_NEAR + 8, eMin);
                // Valley sides vary slowly in steepness (never lower than the base profile, so water stays in).
                double irregular = 1 + 0.4 * (0.5 + 0.5 * rm.noise().surface.noise(x / 110.0 - 700, z / 110.0 + 250));
                // The bank starts flush with the water (top ground block level with the top water block: surface
                // y = 63 + floor(h) = SEA_TOP + floor(level) at e = 0) and rises from there. It used to start at
                // floor(level) + 1, two blocks above the water surface, so banks stood as walls over every river.
                // The water beside a bank can be up to ~2.5 blocks upstream of it: never start the bank below that water.
                // Beside the channel only: further up the side the nearest piece changes, and a steep one next to a flat one
                // left a step of 2-3 blocks along the line between them, 5-7 high on a steep side (G1.9.15.7).
                double bankLevel = Math.floor(level + 2.5 * Math.min(1, nearSlope) * (1 - Grid.smoothstep(RAG_NEAR, RAG_FAR, eMin)));
                h = Math.min(h, bankLevel + BANK_START + RiverNetwork.bankRise(e) * irregular);
                // A plan river's level comes from the plan, not from the ground here: on a steep hillside the ground
                // beside it can lie below its water. There the bank is built up, flush with the water and falling away
                // at PLAN_FILL_FALL per block, instead of a one-block rim over a drop (G1.5.5.2.2).
                h = Math.max(h, planFill);
                // The same beside a stream on a hillside, from the water beside it only (its own reach further up stands far
                // higher and would wall in a steep stream): one-block rims stood 5-6 over the ground (G1.9.15.7).
                if (bestKind == 1 && level >= 1 && e < STREAM_FILL) h = Math.max(h, Math.floor(level) + BANK_START - e);
                // The valley of a river far below must not cut a lake's rim either: the lake's water would stand over
                // the dry valley side (G1.5.5.25). The rim floor falls away from the lake, so it meets the valley as a slope.
                h = Math.max(h, rimFloor);
                h = Math.max(h, bandFloor);
            }
        }

        if (giant != null && !out.river && !out.bar && !out.lake && wSum > 0)
            h += giantHold * (GiantGround.shape(giant, px, pz, giantBeyond, h, Math.floor(Math.max(0, lSum / wSum)) + BANK_START, Math.max(0, lSum / wSum) + BANK_START, eMin, rm.noise().surface) - h);
        // Levees, backswamps and oxbow lakes beside big slow rivers (G1.7.1).
        BiomeId wetland = null;
        if (Floodplains.ENABLED && wSum > 0 && !out.river && !out.lake && !out.nearLake && !out.bar) {
            if (floodplains == null) floodplains = new Floodplains(this);
            final double e = Math.max(0, Math.min(eMin, bestD - bestHw));
            h = floodplains.apply(segments, x, z, h, e, out.temp, out.rain, () -> lakeAway() * deltaAway(x + 0.5, z + 0.5));
            out.levee = floodplains.levee > 0.4;
            out.splay = floodplains.sand;
            wetland = floodplains.biome(x, z, out.biome, out.temp, out.rain);
            if (floodplains.near) {
                // Standing water counts as a lake's. Only ground lower than it needs the checks in sampleGround, which hold it.
                out.pond = true;
                out.nearLake = h < floodplains.top - 1;
                lastLakeTop = SEA_TOP + floodplains.top;
            }
            if (floodplains.water != Integer.MIN_VALUE) {
                out.lake = true;
                out.waterTop = floodplains.water;
            }
        }

        // The branches and low banks of a river delta (G1.9.15.3), all at sea level.
        boolean branch = false;
        if (!deltas.isEmpty() && !out.lake && (!out.river || out.waterTop <= SEA_TOP)) {
            double shaped = com.earthterrain.gen.core.Deltas.shape(deltas, px, pz, h, lowNoise, fineNoise);
            branch = !out.river && h >= -1 && shaped < -1; // land before, a branch now
            h = out.river ? Math.min(h, shaped) : shaped; // no bank across a stream that reaches the delta
        }

        // High cliffs on some hard, open coasts (G1.7.2.1.10).
        if (SeaCliffs.ENABLED && !out.river && !out.lake && !out.nearLake && base > 0 && base < 150) {
            double lift = seaCliff(x, z, base, slope, eMin, out);
            if (lift > 0) {
                h = Math.max(h, 0) + lift;
                out.seaCliff = lift;
                if (lift > 6 && out.biome == BiomeId.STONY_SHORE) out.biome = BiomeId.BEACH; // the top of a cliff is no shore: gets the land's biome
            }
        }

        // White chalk cliffs on a few open coasts (G1.7.2.1.11): level ground right up to the brink.
        if (ChalkCoast.ENABLED && !out.river && !out.lake && !out.nearLake && base > 0 && base < 150) {
            double top = chalkTop(x, z, eMin);
            if (top > 3) {
                double face = ChalkCoast.face(base, Math.sqrt(ggx * ggx + ggz * ggz)), chalk = top * face;
                out.chalk = true;
                out.thinSoil = true;
                if (chalk > h) {
                    if (face >= 0.97) { out.faceSlope = out.slope = Math.min(out.slope, 0.3); out.crag = 0; }
                    else if (chalk > h + 3) { out.faceSlope = 2.5; out.ledge = true; }
                    out.seaCliff = Math.max(out.seaCliff, chalk - Math.max(h, 0));
                    h = chalk;
                    if (out.seaCliff > 6 && out.biome == BiomeId.STONY_SHORE) out.biome = BiomeId.BEACH;
                }
            }
        }

        // Coves the waves cut into sea cliffs (G1.7.2.1.6).
        boolean cove = false;
        if (coves && Coves.ENABLED && !out.river && !out.lake && h > -6) {
            if (coveCuts == null) coveCuts = new Coves(rm);
            double low = coveCuts.cut(x, z, h);
            if (low < h) {
                if (h - low > 1) out.faceSlope = Math.max(out.faceSlope, coveCuts.steep);
                cove = h >= -1 && low < -1; // land before, sea now
                h = low;
            }
        }

        // The shelf lies on the finished sea floor (G1.9.38), so the shoreline, cliffs and rivers are those without it. Sand and mud even out what is under it.
        if (h < SHELF_TOP && !out.lake && out.waterTop <= SEA_TOP) {
            double lift = blended(LIFT, x, z);
            if (lift > 0) {
                double even = Grid.smoothstep(0, 20, lift);
                h = Math.max(h, Math.min(SHELF_TOP, h + lift - 0.8 * even * (h - base)));
                out.slope *= 1 - 0.8 * even;
                out.faceSlope *= 1 - 0.8 * even;
            }
        }

        out.height = h;
        out.surfaceY = 63 + (int) Math.floor(h);
        if (out.surfaceY < SEA_TOP) out.waterTop = Math.max(out.waterTop, SEA_TOP);
        if (out.waterTop <= out.surfaceY) out.waterTop = Integer.MIN_VALUE;
        out.mapBiome = out.biome;
        out.how = lastHow;
        BiomeId land = refineBiome(out);
        out.biome = land == out.biome ? land : gapped(land, x, z);
        if (wetland != null) out.biome = wetland;
        if (RIVER_WATER && out.waterTop != Integer.MIN_VALUE && !out.pond && (!out.biome.isOcean() || MOUTH_WATER && out.river && base > 0) && (out.river || out.lake || branch || out.biome == BiomeId.RIVER))
            out.biome = com.earthterrain.gen.core.Biomes.river(out.waterTop - SEA_TOP, blended(SEA_LEVEL_TEMP, x, z) - snowWander(x, z), rm.settings().lapseRate());
        if (cove && out.waterTop == SEA_TOP) out.toSea();
        // Wide lakes are deep in the middle (G1.9.32). Last, so water, shores and biomes are those of the map's own bed.
        if (out.lake && out.waterTop > out.surfaceY && LakeBeds.ENABLED) {
            double old = Math.floor(lakeS) - h, shore = lakeShore(gx, gz, i0, j0);
            if (old > 0 && shore > 0) {
                double deep = LakeBeds.deepen(old, lakeGround, shore, rm.noise().surface.noise(x / 130.0 + 500, z / 130.0 - 300), rm.noise().surface.noise(x / 210.0 - 250, z / 210.0 + 650));
                // Beside a river crossing the lake at a level of its own, or the bank to a lower one, the bed falls from theirs.
                double gap = lakeBank(Math.floor(lakeS), px, pz, lowNoise, fineNoise) - Math.floor(lakeS) - 1;
                if (wSum > 0 && Math.floor(lSum / wSum) > Math.floor(lakeS)) gap = Math.min(gap, bestD - bestHw);
                h = Math.floor(lakeS) - Math.min(deep, old + LakeBeds.SIDE * Math.max(0, gap));
                out.height = h;
                out.surfaceY = 63 + (int) Math.floor(h);
            }
        }
    }

    /** Blocks to the nearest cell that is no lake ({@link LakeBeds#shore}), smooth between cells. */
    private double lakeShore(double gx, double gz, int i0, int j0) {
        double fx = gx - i0, fz = gz - j0;
        return Grid.lerp(Grid.lerp(shoreOfCell(i0, j0), shoreOfCell(i0 + 1, j0), fx), Grid.lerp(shoreOfCell(i0, j0 + 1), shoreOfCell(i0 + 1, j0 + 1), fx), fz);
    }

    /** Always from the region that owns the cell, over the owners' cells, so every region gets the same bed. */
    private float shoreOfCell(int gi, int gj) {
        if (!openLake(gi, gj)) return 0;
        RegionMaps r = ownerOfCell(gi, gj);
        int c = r.index(gi, gj);
        float[] known = r.lakeShore;
        if (known == null) r.lakeShore = known = new float[r.n * r.n];
        // Threads may work out the same cell twice, with the same result.
        if (known[c] == 0) known[c] = LakeBeds.shore(this::openLake, gi, gj, cs);
        return known[c];
    }

    /** A lake cell with its ground under water: where a lake's level was lowered to its neighbours', some lake cells are dry flats. */
    private boolean openLake(int gi, int gj) {
        RegionMaps r = ownerOfCell(gi, gj);
        int c = r.index(gi, gj);
        return r.isLake(c) && r.height[c] < lakes(r)[c] - 0.75;
    }
}
