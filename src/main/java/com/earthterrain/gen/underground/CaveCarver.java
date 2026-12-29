package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Digs the caves of {@link CaveField} out of a filled chunk, below {@link WaterGuard}'s limit. Runs before ores. */
public final class CaveCarver {
    /** Caves at or below this hold lava; what those above hold is up to {@link Aquifers}. */
    public static final int LAVA_TOP = -490;

    private CaveCarver() {}

    /** Top of the ground in a filled chunk's column whose highest block is {@code top}: below an overhang, if it is one (G1.9.8). */
    static int groundBelow(net.minecraft.world.level.chunk.ChunkAccess chunk, int dx, int dz, int top) {
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        int y = top, low = Math.max(chunk.getMinBuildHeight() + 1, top - LIP);
        while (y > low && !chunk.getBlockState(pos.set(dx, y, dz)).isAir()) y--;
        if (y <= low || y == top) return top;
        while (y > chunk.getMinBuildHeight() && chunk.getBlockState(pos.set(dx, y, dz)).isAir()) y--;
        return y;
    }

    /** Thickest overhang, with some to spare. */
    private static final int LIP = 12;

    public static void carve(CaveField field, CaveEntrances entrances, ColumnSampler sampler, ChunkAccess chunk, java.util.function.Supplier<Aquifers.Chunk> water) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ(), minY = chunk.getMinBuildHeight();
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap top = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        int[] ground = new int[256];
        boolean[] wet = new boolean[256];
        int highest = Integer.MIN_VALUE;
        for (int i = 0; i < 256; i++) {
            int f = floor.getFirstAvailable(i & 15, i >> 4) - 1;
            wet[i] = top.getFirstAvailable(i & 15, i >> 4) - 1 > f;
            if (!wet[i]) f = groundBelow(chunk, i & 15, i >> 4, f);
            ground[i] = f;
            highest = Math.max(highest, WaterGuard.limit(f, wet[i]));
        }
        // Entrances first: their own tubes, under the water rule only (G1.6.1.2).
        List<CaveEntrances.Entrance> near = entrances == null ? List.of() : entrances.near(x0, z0);
        if (!near.isEmpty()) {
            int[] limit = WaterGuard.ceilings(sampler, x0, z0, ground, wet, false);
            for (CaveEntrances.Entrance e : near) {
                int[] span = CaveEntrances.span(e);
                for (int i = 0; i < 256; i++) {
                    int x = x0 + (i & 15), z = z0 + (i >> 4), hi = Math.min(span[1], Math.min(ground[i], limit[i]));
                    for (int y = Math.max(span[0], minY + 4); y <= hi; y++) {
                        if (!CaveEntrances.inside(e, x, y, z)) continue;
                        BlockState s = state(water.get().at(x, y, z));
                        if (s != null) chunk.getSection(chunk.getSectionIndex(y)).setBlockState(i & 15, y & 15, i >> 4, s, false);
                    }
                }
            }
        }
        CaveField.Mask mask = field.fill(x0, z0, 16, minY + 4, highest);
        if (!mask.any) return;
        int[] ceiling = WaterGuard.ceilings(sampler, x0, z0, ground, wet, true);
        long[] bits = mask.bits;
        for (int wi = 0; wi < bits.length; wi++) {
            for (long b = bits[wi]; b != 0; b &= b - 1) {
                int i = wi << 6 | Long.numberOfTrailingZeros(b), y = mask.minY + (i >> 8);
                if (y > ceiling[i & 255]) continue;
                BlockState s = state(water.get().at(x0 + (i & 15), y, z0 + (i >> 4 & 15)));
                if (s != null) chunk.getSection(chunk.getSectionIndex(y)).setBlockState(i & 15, y & 15, i >> 4 & 15, s, false);
            }
        }
    }

    private static final BlockState AIR = Blocks.CAVE_AIR.defaultBlockState(), WATER = Blocks.WATER.defaultBlockState(), LAVA = Blocks.LAVA.defaultBlockState();

    /** The block for an answer of {@link Aquifers}, null for rock that stays. */
    static BlockState state(byte what) {
        return what == Aquifers.AIR ? AIR : what == Aquifers.WATER ? WATER : what == Aquifers.LAVA ? LAVA : null;
    }

    /**
     * Cuts the underground river of this chunk, if one runs through it (G1.6.5). After all other caves and carvers: it fills in what they
     * opened beside or under its water. {@link CaveRivers} held every block of it to {@link WaterGuard}'s limits already.
     */
    public static void carveRiver(CaveRivers rivers, ChunkAccess chunk) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        CaveRiver river = rivers.near(x0, z0);
        if (river == null) return;
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        BlockState air = Blocks.CAVE_AIR.defaultBlockState(), water = Blocks.WATER.defaultBlockState();
        BlockState flow = water.setValue(LiquidBlock.LEVEL, 1), fall = water.setValue(LiquidBlock.LEVEL, 8);
        CaveRiver.Reader r = river.reader();
        for (int i = 0; i < 256; i++) {
            int dx = i & 15, dz = i >> 4;
            if (!r.column(x0 + dx, z0 + dz)) continue;
            int top = floor.getFirstAvailable(dx, dz) - 1;
            // A bank cut into the ground gets the ground's own top.
            BlockState turf = block(chunk, dx, top, dz), soil = block(chunk, dx, top - 1, dz);
            r.place(chunk.getMinBuildHeight() + 1, top, new CaveRiver.Blocks() {
                @Override
                public boolean open(int y) {
                    BlockState was = block(chunk, dx, y, dz);
                    return was.isAir() || !was.getFluidState().isEmpty();
                }

                @Override
                public void put(int y, byte what) {
                    BlockState s = switch (what) {
                        case CaveRiver.AIR -> air;
                        case CaveRiver.WATER -> water;
                        case CaveRiver.FLOW -> flow;
                        case CaveRiver.FALL -> fall;
                        case CaveRiver.GRAVEL -> Blocks.GRAVEL.defaultBlockState();
                        case CaveRiver.TURF -> turf;
                        case CaveRiver.SOIL -> soil;
                        default -> (y < 0 ? Blocks.DEEPSLATE : Blocks.STONE).defaultBlockState();
                    };
                    chunk.getSection(chunk.getSectionIndex(y)).setBlockState(dx, y & 15, dz, s, false);
                }
            });
        }
    }

    private static BlockState block(ChunkAccess chunk, int dx, int y, int dz) {
        return chunk.getSection(chunk.getSectionIndex(y)).getBlockState(dx, y & 15, dz);
    }

    /** What {@link RiverKeep} calls a block. */
    public static int kind(BlockState s) {
        var fluid = s.getFluidState();
        if (!fluid.isEmpty()) return fluid.is(net.minecraft.tags.FluidTags.WATER) && fluid.isSource() ? RiverKeep.STILL : RiverKeep.FLUID;
        if (s.is(net.minecraft.tags.BlockTags.ICE)) return RiverKeep.ICE;
        return s.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO) ? RiverKeep.FULL : RiverKeep.OTHER;
    }
}
