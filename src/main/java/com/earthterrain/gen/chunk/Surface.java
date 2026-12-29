package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Strata;
import com.earthterrain.gen.core.WorldNoise;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Chooses surface-band blocks for one column. Immutable apart from the per-column fields set by {@link #begin}. */
final class Surface {
    private static final BlockState COBBLE = Blocks.COBBLESTONE.defaultBlockState(), MOSSY_COBBLE = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    static final BlockState STONE = Blocks.STONE.defaultBlockState();
    static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    static final BlockState WATER = Blocks.WATER.defaultBlockState();
    /** Water coming down a waterfall (G1.9.15.2.1), as the game's own flow leaves it: running over the lip, then falling. */
    private static final BlockState FALL_LIP = WATER.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 1),
            FALLING = WATER.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 8);

    /** The water block at y above a column's ground. */
    static BlockState water(ColumnSampler.Column c, int y) {
        return y <= c.waterTop ? WATER : y == c.fallTop ? FALL_LIP : FALLING;
    }
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState(), TUFF = Blocks.TUFF.defaultBlockState(),
            CALCITE = Blocks.CALCITE.defaultBlockState(), GRANITE = Blocks.GRANITE.defaultBlockState(),
            DIORITE = Blocks.DIORITE.defaultBlockState(), BASALT = Blocks.BASALT.defaultBlockState();
    /** Blocks of each {@link RockField} rock, by {@link Strata}'s thin layers (stone, andesite, tuff, calcite) in it. */
    private static final BlockState[][] ROCKS = new BlockState[6][];
    static {
        ROCKS[RockField.SHALE] = new BlockState[]{STONE, STONE, TUFF, TUFF};
        ROCKS[RockField.SANDSTONE] = new BlockState[]{STONE, STONE, STONE, STONE};
        ROCKS[RockField.LIMESTONE] = new BlockState[]{STONE, STONE, STONE, CALCITE};
        ROCKS[RockField.CHALK] = new BlockState[]{CALCITE, CALCITE, STONE, CALCITE};
        ROCKS[RockField.VOLCANIC] = new BlockState[]{ANDESITE, BASALT, TUFF, BASALT};
        ROCKS[RockField.BASEMENT] = new BlockState[]{STONE, GRANITE, STONE, DIORITE};
    }
    /** Sandstone beds carry bands of real sandstone where it rains less than this. */
    static final double DRY = 0.22;
    private static final BlockState[] BADLANDS = {
            Blocks.TERRACOTTA.defaultBlockState(), Blocks.ORANGE_TERRACOTTA.defaultBlockState(),
            Blocks.TERRACOTTA.defaultBlockState(), Blocks.YELLOW_TERRACOTTA.defaultBlockState(),
            Blocks.WHITE_TERRACOTTA.defaultBlockState(), Blocks.RED_TERRACOTTA.defaultBlockState(),
            Blocks.TERRACOTTA.defaultBlockState(), Blocks.BROWN_TERRACOTTA.defaultBlockState()};
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState SANDSTONE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState RED_SAND = Blocks.RED_SAND.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState SNOW = Blocks.SNOW_BLOCK.defaultBlockState();
    private static final BlockState PACKED_ICE = Blocks.PACKED_ICE.defaultBlockState();
    private static final BlockState COARSE = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState PACKED_MUD = Blocks.PACKED_MUD.defaultBlockState();

    private final WorldNoise wn;
    private final long seed;
    private final RockField rocks;

    // Per-column state.
    private ColumnSampler.Column col;
    private int soilDepth, snowDepth;
    /** Outside deserts, sandstone bands start this far below the surface, so none is exposed (G1.9.23). */
    private int sandCover;
    private boolean beach;
    private boolean rocky, underwater, dry;
    /** On a splay's sand; on a part of a bar high enough for grass. */
    private boolean sandy, grown;
    /** Shore by coast type (G1.7.3.4): hard rock at the waterline gives shingle, soft rock sand. */
    private boolean shingle;
    private int colX, colZ;
    private double pick;

    Surface(WorldNoise wn) {
        this.wn = wn;
        this.seed = wn.seed;
        this.rocks = new RockField(wn);
    }

    static int bandDepth(ColumnSampler.Column c) {
        return Math.max(c.slope, c.faceSlope) > 1 ? 80 : 48;
    }

    void begin(int x, int z, ColumnSampler.Column c) {
        col = c;
        rocks.column(x, z);
        colX = x;
        colZ = z;
        // Sandstone shows only in deserts (G1.9.23, user: it looks ugly next to grass, dirt and other rock); elsewhere
        // it stays deeper than any cliff face here can reach.
        sandCover = RockField.sandCover(c.biome == BiomeId.DESERT || c.biome == BiomeId.BADLANDS, Math.max(c.slope, c.faceSlope));
        dry = c.rain + 0.03 * wn.surface.noise(x / 60.0 - 20, z / 60.0 + 70) < DRY;
        double h01 = Simplex.hash01(seed ^ 0x5EED, x, z);
        rocky = SlopeCover.bare(c, h01) || c.biome == BiomeId.STONY_PEAKS || c.biome == BiomeId.STONY_SHORE;
        underwater = c.waterTop > c.surfaceY;
        pick = 0.5 + 0.5 * wn.surface.noise(x / 12.0, z / 12.0);
        soilDepth = 3 + (int) (pick * 2);
        sandy = c.splay > 0 && c.splay > 0.3 + 0.35 * h01 * (1 - pick) + 0.12 * pick;
        grown = c.bar && silty(c.biome) && c.waterBeside != Integer.MIN_VALUE && c.surfaceY > c.waterBeside && pick > 0.62 && h01 < 0.75;
        double snowSlopeLimit = 0.75 + 0.6 * (0.5 + 0.5 * wn.surface.noise(x / 90.0 + 50, z / 90.0));
        // Snow ground only in snowy biomes, so snow always comes with that biome's trees (spruce, not oak or dark oak).
        boolean snowZone = com.earthterrain.gen.core.Biomes.snowy(c.biome) && c.temp < 0.2 && c.slope < snowSlopeLimit && c.height > 120;
        snowDepth = snowZone ? 1 + (int) (pick * 3) : 0;
        if (snowZone && c.temp < 0.1) rocky = rocky && c.slope > 1.35;
        beach = c.nearSea && c.slope < 1.2 && c.biome != BiomeId.SWAMP && c.biome != BiomeId.MANGROVE_SWAMP
                && c.biome != BiomeId.SALT_MARSH && snowDepth == 0;
        boolean coastal = c.surfaceY < ColumnSampler.SEA_TOP + 40;
        shingle = coastal && !c.river && !c.lake && shingleRock(rocks.rock(ColumnSampler.SEA_TOP + 1));
        // Chalk shows white where it stands in a slope near the sea, as chalk cliffs do.
        if (coastal && c.faceSlope > 0.9 && rocks.rock(c.surfaceY) == RockField.CHALK) rocky = true;
    }

    /** Crystalline rock breaks into pebbles; sandstone, limestone, shale and chalk wear to sand and mud. */
    static boolean shingleRock(int rock) {
        return rock == RockField.BASEMENT || rock == RockField.VOLCANIC;
    }

    BlockState strata(int y) {
        if (y < 0) return DEEPSLATE;
        int rock = rocks.rock(y), layer = rocks.layer(y);
        if (rock == RockField.SANDSTONE && dry && layer != Strata.STONE && (col == null || col.surfaceY - y >= sandCover)) return SANDSTONE;
        if (rock == RockField.CHALK && col != null && col.chalk) return CALCITE; // sea cliffs of whole chalk: white from top to bottom
        if (rock == RockField.CHALK && flint(y)) return GRAVEL;
        return ROCKS[rock][layer];
    }

    /** Gravel pockets in chalk (for flint): a ball 2-3 blocks in radius in about every seventh 12-block cube. */
    private boolean flint(int y) {
        int cx = Math.floorDiv(colX, 12), cy = Math.floorDiv(y, 12), cz = Math.floorDiv(colZ, 12);
        long s = seed ^ 0xF117L + cy * 0x9E3779B97F4A7C15L;
        if (Simplex.hash01(s, cx, cz) > 0.14) return false;
        double r = 2 + Simplex.hash01(s + 1, cx, cz), dx = colX - cx * 12 - 3.5 - 4 * Simplex.hash01(s + 2, cx, cz),
                dy = y - cy * 12 - 3.5 - 4 * Simplex.hash01(s + 3, cx, cz), dz = colZ - cz * 12 - 3.5 - 4 * Simplex.hash01(s + 4, cx, cz);
        return dx * dx + dy * dy + dz * dz < r * r;
    }

    /** Null for air: above the ground, and between an overhang and the ground under it. */
    BlockState at(int y) {
        if (col.blown != 0) return y > col.surfaceY ? null : col.blown == 1 && y > col.surfaceY - LostGround.DEEP ? LostGround.rubble(seed, colX, y, colZ) : strata(y);
        if (col.fallCave) {
            if (col.gap(y)) return null;
            if (y > col.roofLo + 1) return plain(y);
            // Bare rock on the floor and in the roof's two lowest blocks, so nothing over them falls.
            BlockState st = strata(y);
            return st == GRAVEL ? CALCITE : st;
        }
        if (col.seaCave) {
            if (col.gap(y)) return col.caveWater(y) ? Blocks.WATER.defaultBlockState() : null;
            if (y > col.roofLo + 1) return plain(y);
            // Shingle on the floor; the two lowest blocks of the roof are rock, so nothing over them falls.
            BlockState st = strata(y);
            if (y <= col.floorY) return y == col.floorY && pick > 0.35 ? GRAVEL : st;
            return st == GRAVEL ? CALCITE : st;
        }
        if (col.lip == 0) return plain(y);
        if (y > col.surfaceY || col.gap(y)) return null;
        // Overhangs (G1.9.8): bare rock, or a river bank's turf. Nothing that falls: no sand or gravel.
        BlockState st = col.lip == 2 && y > col.surfaceY - 4 ? plain(y) : col.lip == 2 && y > col.groundY() - 2 ? DIRT : strata(y);
        if (st == GRAVEL) return col.lip == 2 ? COARSE : CALCITE;
        return st == SAND ? SANDSTONE : st == RED_SAND ? BADLANDS[1] : st;
    }

    /** Biomes with grass on soil, where the silt of a levee shows. */
    private static boolean silty(BiomeId b) {
        return com.earthterrain.gen.core.Biomes.isLand(b) && !com.earthterrain.gen.core.Biomes.snowy(b) && b != BiomeId.DESERT && b != BiomeId.BADLANDS && b != BiomeId.MANGROVE_SWAMP;
    }

    private BlockState plain(int y) {
        int depth = col.surfaceY - y;
        if (depth < 0) return null;
        if (col.rubble && depth < 2) {
            return switch (FallRocks.stone(seed, colX, y, colZ, com.earthterrain.gen.core.Rocks.damp(col.biome))) {
                case ANDESITE -> ANDESITE;
                case MOSSY_COBBLESTONE -> MOSSY_COBBLE;
                case COBBLESTONE -> COBBLE;
                default -> STONE;
            };
        }
        // Bars in rivers: gravel and sand in patches; on the highest parts the first grass.
        if (col.bar && depth < 4) {
            if (depth == 0 && !underwater && grown) return pick < 0.5 ? COARSE : GRASS;
            return pick < col.barGravel ? GRAVEL : SAND;
        }
        if (underwater) {
            if (depth < 3) {
                if (col.biome == BiomeId.SWAMP || col.biome == BiomeId.MANGROVE_SWAMP) return MUD;
                if (col.river || col.lake) return pick < 0.45 ? SAND : pick < 0.8 ? GRAVEL : CLAY;
                int waterDepth = col.waterTop - col.surfaceY;
                return waterDepth > 30 || shingle ? GRAVEL : SAND;
            }
            return strata(y);
        }
        // A thin beach at the waterline of almost every low coast, even beside stony shore; not on cliffs or in swamps.
        if (beach && depth < 3) return shingle ? (depth < 2 ? GRAVEL : strata(y)) : depth < 2 ? SAND : SANDSTONE;
        if (snowDepth > 0 && depth < snowDepth) return SNOW;
        if (snowDepth > 0 && col.biome == BiomeId.FROZEN_PEAKS && depth < snowDepth + 2) return PACKED_ICE;
        if (rocky || col.thinSoil && depth > 0 && snowDepth == 0) return strata(y);
        // The fan of sand and silt behind a broken levee, thinning out toward its ragged edge.
        if (sandy && depth < 3 && silty(col.biome)) return depth == 0 && pick > 0.8 ? COARSE : depth < 2 || pick < 0.5 ? SAND : PACKED_MUD;
        // A levee is what floods dropped beside the river: grass with bare patches of silt and sand, silt below.
        if (col.levee && depth < 4 && silty(col.biome)) {
            if (depth == 0) return pick < 0.14 ? SAND : pick < 0.26 ? COARSE : pick > 0.9 ? PACKED_MUD : GRASS;
            return pick < 0.14 ? SAND : pick < 0.5 ? PACKED_MUD : DIRT;
        }
        switch (col.biome) {
            case DESERT -> { return depth < 4 ? SAND : depth < 8 ? SANDSTONE : strata(y); }
            case BEACH -> { return depth < 4 ? SAND : depth < 6 ? SANDSTONE : strata(y); }
            case BADLANDS -> {
                if (depth == 0) return RED_SAND;
                return depth < 24 ? BADLANDS[Math.floorMod(y / 3, BADLANDS.length)] : strata(y);
            }
            case MANGROVE_SWAMP -> { return depth < 3 ? MUD : strata(y); }
            case JAGGED_PEAKS, FROZEN_PEAKS, SNOWY_SLOPES -> { return depth < 2 ? (snowDepth > 0 ? SNOW : STONE) : strata(y); }
            // E-rrain biomes: vanilla blocks only, mixed in noise patches.
            case ALPINE_TUNDRA -> { if (depth == 0) return pick < 0.3 ? COARSE : pick > 0.85 ? MOSS : GRASS; return depth <= 2 ? DIRT : strata(y); }
            case COLD_STEPPE -> { if (depth == 0) return pick < 0.22 ? COARSE : pick > 0.9 ? GRAVEL : GRASS; return depth <= soilDepth ? DIRT : strata(y); }
            case TEMPERATE_RAINFOREST, CLOUD_FOREST -> { if (depth == 0) return pick < 0.35 ? MOSS : pick < 0.6 ? PODZOL : GRASS; return depth <= soilDepth + 1 ? DIRT : strata(y); }
            case BOREAL_BOG -> { if (depth == 0) return pick < 0.45 ? MOSS : pick < 0.7 ? MUD : PODZOL; return depth <= 3 ? MUD : depth <= 5 ? DIRT : strata(y); }
            case FLOODPLAIN_FOREST -> { if (depth == 0) return pick < 0.2 ? MUD : GRASS; return depth <= 2 ? DIRT : depth <= 5 ? CLAY : strata(y); }
            case MEDITERRANEAN_SCRUB -> { if (depth == 0) return pick < 0.45 ? COARSE : GRASS; return depth <= 2 ? DIRT : strata(y); }
            case SALT_MARSH -> { if (depth == 0) return pick < 0.4 ? MUD : pick < 0.55 ? SAND : GRASS; return depth <= 3 ? PACKED_MUD : strata(y); }
            default -> {
                if (depth == 0) return GRASS;
                return depth <= soilDepth ? DIRT : strata(y);
            }
        }
    }
}
