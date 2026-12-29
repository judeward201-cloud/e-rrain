package com.earthterrain.gen.structure;

import com.earthterrain.gen.underground.Aquifers;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

/**
 * What a structure's {@code terrain_adaptation} asks of the ground (G1.6.4). Vanilla adds it to its noise, which this
 * generator doesn't have, so houses stood in the air, ancient cities were solid rock and caves ran through strongholds.
 * On the surface: {@link StructurePads}. Underground vanilla's own numbers say what must be rock and what must be air.
 */
public final class StructureGround {
    private StructureGround() {}

    /** Above this caves are closed again; below minus {@link #OPEN} rock is cleared (a city's cavern). */
    private static final double CLOSE = 0.3, OPEN = 0.2;
    /** Blocks past a piece where those can be reached. */
    public static final int REACH = 8;
    /** Rock left between a cleared cavern and the ground. */
    private static final int ROOF = 10;
    /** Blocks under a house where caves are closed. */
    private static final int FOOTING = 6;

    /** The terraces of the surface structures that touch a chunk, or null. */
    public static StructurePads pads(StructureManager sm, ChunkPos pos) {
        StructurePads pads = null;
        for (StructureStart s : sm.startsForStructure(pos, s -> s.terrainAdaptation() == TerrainAdjustment.BEARD_THIN)) {
            for (StructurePiece p : s.getPieces()) {
                Beardifier.Rigid r = rigid(p, TerrainAdjustment.BEARD_THIN);
                if (r == null || r.terrainAdjustment() != TerrainAdjustment.BEARD_THIN || !p.isCloseToChunk(pos, StructurePads.REACH)) continue;
                if (pads == null) pads = new StructurePads();
                BoundingBox b = r.box();
                pads.add(b.minX(), b.minZ(), b.maxX(), b.maxZ(), b.minY() + r.groundLevelDelta() - 1);
            }
        }
        return pads;
    }

    /** As {@link Beardifier} reads a piece: null for one that follows the ground, such as a village street. */
    private static Beardifier.Rigid rigid(StructurePiece p, TerrainAdjustment a) {
        if (p instanceof net.neoforged.neoforge.common.world.PieceBeardifierModifier m) {
            return m.getTerrainAdjustment() == TerrainAdjustment.NONE ? null : new Beardifier.Rigid(m.getBeardifierBox(), m.getTerrainAdjustment(), m.getGroundLevelDelta());
        }
        if (p instanceof PoolElementStructurePiece e) {
            return e.getElement().getProjection() == StructureTemplatePool.Projection.RIGID ? new Beardifier.Rigid(p.getBoundingBox(), a, e.getGroundLevelDelta()) : null;
        }
        return new Beardifier.Rigid(p.getBoundingBox(), a, 0);
    }

    /**
     * After the caves are cut: closes them where a structure needs rock and clears the cavern of one that needs air, but never the side of
     * a pool or cave river ({@link Aquifers.Chunk#mayClear}).
     */
    public static void afterCaves(StructureManager sm, ChunkAccess chunk, Supplier<Aquifers.Chunk> water) {
        ChunkPos pos = chunk.getPos();
        List<Beardifier.Rigid> near = new ArrayList<>();
        for (StructureStart s : sm.startsForStructure(pos, s -> s.terrainAdaptation() != TerrainAdjustment.NONE)) {
            for (StructurePiece p : s.getPieces()) {
                Beardifier.Rigid r = p.isCloseToChunk(pos, 12) ? rigid(p, s.getStructure().terrainAdaptation()) : null;
                if (r != null) near.add(r);
            }
        }
        if (near.isEmpty()) return;
        int x0 = pos.getMinBlockX(), z0 = pos.getMinBlockZ(), minY = chunk.getMinBuildHeight() + 1;
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        List<Beardifier.Rigid> deep = new ArrayList<>();
        for (Beardifier.Rigid r : near) {
            if (r.terrainAdjustment() == TerrainAdjustment.BEARD_THIN) footing(chunk, r.box(), r.box().minY() + r.groundLevelDelta() - 1);
            else deep.add(r);
        }
        At at = new At();
        ObjectArrayList<Beardifier.Rigid> here = new ObjectArrayList<>();
        for (int i = 0; i < 256 && !deep.isEmpty(); i++) {
            at.x = x0 + (i & 15);
            at.z = z0 + (i >> 4);
            here.clear();
            int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
            boolean clears = false;
            for (Beardifier.Rigid r : deep) {
                BoundingBox b = r.box();
                if (at.x < b.minX() - REACH || at.x > b.maxX() + REACH || at.z < b.minZ() - REACH || at.z > b.maxZ() + REACH) continue;
                here.add(r);
                low = Math.min(low, b.minY() - REACH);
                high = Math.max(high, b.maxY() + REACH);
                clears |= r.terrainAdjustment() == TerrainAdjustment.BEARD_BOX;
            }
            if (here.isEmpty()) continue;
            Beardifier beard = new Beardifier(here.iterator(), new ObjectArrayList<JigsawJunction>().iterator());
            int ground = floor.getFirstAvailable(i & 15, i >> 4) - 1;
            for (at.y = Math.max(minY, low); at.y <= Math.min(high, ground); at.y++) {
                LevelChunkSection sec = chunk.getSection(chunk.getSectionIndex(at.y));
                BlockState was = sec.getBlockState(i & 15, at.y & 15, i >> 4);
                boolean open = was.isAir() || was.is(Blocks.LAVA);
                if (!open && (!clears || !was.getFluidState().isEmpty() || at.y > ground - ROOF)) continue; // a cave river's water stays
                double v = beard.compute(at);
                if (open ? v > CLOSE : v < -OPEN && water.get().mayClear(at.x, at.y, at.z)) {
                    sec.setBlockState(i & 15, at.y & 15, i >> 4, open ? rock(at.y) : Blocks.CAVE_AIR.defaultBlockState(), false);
                }
            }
        }
    }

    /** No cave opens right under a house. */
    private static void footing(ChunkAccess chunk, BoundingBox b, int top) {
        ChunkPos pos = chunk.getPos();
        for (int z = Math.max(b.minZ() - 1, pos.getMinBlockZ()); z <= Math.min(b.maxZ() + 1, pos.getMaxBlockZ()); z++) {
            for (int x = Math.max(b.minX() - 1, pos.getMinBlockX()); x <= Math.min(b.maxX() + 1, pos.getMaxBlockX()); x++) {
                for (int y = Math.max(chunk.getMinBuildHeight() + 1, top - FOOTING); y <= top; y++) {
                    LevelChunkSection sec = chunk.getSection(chunk.getSectionIndex(y));
                    if (!sec.getBlockState(x & 15, y & 15, z & 15).is(Blocks.CAVE_AIR)) continue;
                    sec.setBlockState(x & 15, y & 15, z & 15, y > top - 3 ? Blocks.DIRT.defaultBlockState() : rock(y), false);
                }
            }
        }
    }

    private static BlockState rock(int y) {
        return (y < 0 ? Blocks.DEEPSLATE : Blocks.STONE).defaultBlockState();
    }

    private static final class At implements DensityFunction.FunctionContext {
        int x, y, z;

        @Override
        public int blockX() {
            return x;
        }

        @Override
        public int blockY() {
            return y;
        }

        @Override
        public int blockZ() {
            return z;
        }
    }
}
