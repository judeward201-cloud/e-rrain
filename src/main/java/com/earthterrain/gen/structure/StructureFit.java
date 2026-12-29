package com.earthterrain.gen.structure;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.StructureWater;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.underground.CaveRivers;
import com.earthterrain.gen.underground.OreHeights;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;

/**
 * Checks every structure start of our worlds, vanilla's or a mod's, right after it is laid out and before it counts
 * (G1.6.4; called by {@code StructureMixin}). Its rules go by what a structure says about itself (its step, its terrain
 * adaptation, its pieces), not by name:
 * <ul>
 * <li>Underground ones stay under the ground and the sea floor: they are moved down until they do.
 * <li>Ones made for a fixed height in vanilla's shallow sea are let down to the sea floor.
 * <li>Surface ones need ground that is level enough under each piece, and no river or lake. If their own chunk has none,
 *     the flattest places a few chunks away are tried; with none, the structure is left out.
 * </ul>
 */
public final class StructureFit {
    private StructureFit() {}

    /** Chunks a structure may stand away from its own: small ones up to 6, a village hardly 3 ({@link #inReach}). */
    private static int mostChunks(BoundingBox b) {
        return Math.max(3, Math.min(6, 7 - Math.max(b.getXSpan(), b.getZSpan()) / 32));
    }

    /** Places laid out in full; the others are only looked at. */
    private static final int MOST_TRIES = 4;
    private static final LevelHeightAccessor VANILLA = LevelHeightAccessor.create(OreHeights.VANILLA_MIN, OreHeights.VANILLA_TOP - OreHeights.VANILLA_MIN);
    private static final OreHeights HEIGHTS = new OreHeights(TerrainChunkGenerator.MIN_Y, TerrainChunkGenerator.MIN_Y + TerrainChunkGenerator.HEIGHT);

    /** Heights a structure's own start height is read against. */
    public static LevelHeightAccessor vanillaHeights() {
        return VANILLA;
    }

    /**
     * Start height of a jigsaw structure that doesn't start on the surface. If it wants a biome that isn't there (an
     * ancient city asks for the deep dark), it is looked for further down.
     */
    public static int startHeight(int vanillaY, Structure.GenerationContext ctx) {
        int y = StructureRules.startHeight(HEIGHTS, vanillaY, ctx.random().nextDouble());
        if (y >= 0) return y;
        int x = QuartPos.fromBlock(ctx.chunkPos().getMinBlockX()), z = QuartPos.fromBlock(ctx.chunkPos().getMinBlockZ());
        for (int at = y; at >= TerrainChunkGenerator.MIN_Y + 64; at -= 32) {
            if (ctx.validBiome().test(ctx.biomeSource().getNoiseBiome(x, QuartPos.fromBlock(at), z, ctx.randomState().sampler()))) return at;
        }
        return y;
    }

    /** The start as it should be built: itself, moved, laid out at a better place near by, or none. */
    public static StructureStart fit(StructureStart start, Structure.GenerationContext ctx) {
        TerrainChunkGenerator gen = (TerrainChunkGenerator) ctx.chunkGenerator();
        ColumnSampler cs = ColumnSampler.forThread(gen.manager());
        CaveRivers rivers = gen.caveRivers();
        Structure structure = start.getStructure();
        List<StructurePiece> pieces = start.getPieces();
        ColumnSampler.Column c = new ColumnSampler.Column();
        if (underground(structure, pieces)) {
            int over = Integer.MIN_VALUE, bottom = Integer.MAX_VALUE;
            for (StructurePiece p : pieces) {
                BoundingBox b = p.getBoundingBox();
                over = Math.max(over, b.maxY() - ground(cs, b, c)[0]);
                bottom = Math.min(bottom, b.minY());
            }
            int stretch = stretchGuess(structure, pieces);
            int dy = StructureRules.sink(over + stretch, bottom + stretch, ctx.heightAccessor().getMinBuildHeight());
            if (dy == StructureRules.CANNOT) return StructureStart.INVALID_START;
            dy += stretch;
            int round = riverRoom(structure);
            List<int[]> crossed = crossed(rivers, pieces, round);
            if (!crossed.isEmpty()) {
                int least = ctx.heightAccessor().getMinBuildHeight() + StructureRules.FLOOR - bottom, most = Math.max(dy, -over - StructureRules.COVER);
                dy = StructureRules.clear(crossed, round, dy, least, most);
                if (dy == StructureRules.CANNOT) return StructureStart.INVALID_START;
            }
            return move(start, dy);
        }
        if (sits(cs, structure, pieces, c) && offRivers(rivers, structure, pieces)) return start;
        int down = toSeaFloor(cs, pieces, c);
        if (down != 0 && down != StructureRules.CANNOT) return move(start, down);
        // Vanilla lays a monument out again from its chunk when it is loaded, so it can't stand elsewhere.
        if (structure instanceof OceanMonumentStructure) return StructureStart.INVALID_START;
        return elsewhere(cs, rivers, start, ctx, c);
    }

    /** Blocks between a structure and an underground river: more round one whose surroundings are closed or cleared. */
    private static int riverRoom(Structure s) {
        return s.terrainAdaptation() == TerrainAdjustment.NONE ? 3 : StructureGround.REACH + 1;
    }

    /** The pieces an underground river passes over, under or through: their heights and the river's there. */
    private static List<int[]> crossed(CaveRivers rivers, List<StructurePiece> pieces, int round) {
        List<int[]> out = new ArrayList<>();
        for (StructurePiece p : pieces) {
            BoundingBox b = p.getBoundingBox();
            int[] s = rivers.span(b.minX() - round, b.minZ() - round, b.maxX() + round, b.maxZ() + round);
            if (s != null) out.add(new int[]{b.minY(), b.maxY(), s[0], s[1]});
        }
        return out;
    }

    /** No piece of a surface structure stands on a sinkhole or in the stream that runs into it, nor reaches down into a river's cave. */
    private static boolean offRivers(CaveRivers rivers, Structure structure, List<StructurePiece> pieces) {
        int round = riverRoom(structure);
        for (int[] p : crossed(rivers, pieces, round)) if (p[0] - round <= p[3] && p[1] + round >= p[2]) return false;
        return true;
    }

    /** Structures that belong in the rock: their own step or adaptation says so, and their height is not the surface's. */
    private static boolean underground(Structure s, List<StructurePiece> pieces) {
        if (s instanceof SurfaceStart j && j.earthTerrain$startsOnSurface()) return false;
        TerrainAdjustment a = s.terrainAdaptation();
        boolean deep = s.step() == GenerationStep.Decoration.UNDERGROUND_STRUCTURES || s.step() == GenerationStep.Decoration.UNDERGROUND_DECORATION
                || a == TerrainAdjustment.BURY || a == TerrainAdjustment.BEARD_BOX || a == TerrainAdjustment.ENCAPSULATE;
        // One small box (buried treasure) finds the ground itself.
        return deep && (pieces.size() > 1 || pieces.get(0).getBoundingBox().getYSpan() > 1);
    }

    /** Move for a mod's own kind of structure in vanilla's deep zone, read as vanilla heights like a mod's ore is. */
    private static int stretchGuess(Structure s, List<StructurePiece> pieces) {
        if (s.getClass().getName().startsWith("net.minecraft.")) return 0;
        int y = pieces.get(0).getBoundingBox().getCenter().getY();
        return y < OreHeights.VANILLA_MIN || y >= 0 ? 0 : (int) HEIGHTS.toWorld(y) - y;
    }

    /** Whether a surface structure sits well where it is. */
    private static boolean sits(ColumnSampler cs, Structure s, List<StructurePiece> pieces, ColumnSampler.Column c) {
        boolean adapts = s.terrainAdaptation() != TerrainAdjustment.NONE, buried = s.terrainAdaptation() == TerrainAdjustment.BURY;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        BoundingBox all = null;
        boolean onLand = false;
        for (StructurePiece p : pieces) {
            BoundingBox b = p.getBoundingBox();
            if (StructureWater.onWater(cs, b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ(), c)) return false;
            int[] g = ground(cs, b, c); // the middle of the piece comes last
            if (all == null) onLand = c.waterTop == Integer.MIN_VALUE;
            else if (onLand && c.waterTop > c.surfaceY && b.maxY() >= c.waterTop) return false; // from the shore into the sea
            low = Math.min(low, g[0]);
            high = Math.max(high, g[1]);
            all = all == null ? b : new BoundingBox(Math.min(all.minX(), b.minX()), b.minY(), Math.min(all.minZ(), b.minZ()),
                    Math.max(all.maxX(), b.maxX()), b.maxY(), Math.max(all.maxZ(), b.maxZ()));
            if (p instanceof PoolElementStructurePiece e) {
                if (e.getElement().getProjection() != StructureTemplatePool.Projection.RIGID) continue;
                int floor = b.minY() + e.getGroundLevelDelta() - 1;
                if (!StructureRules.levelEnough(floor - g[0], buried ? 0 : g[1] - floor, adapts)) return false;
            } else if (standsAboveSea(b, g)) {
                return false;
            }
        }
        if (pieces.get(0) instanceof PoolElementStructurePiece || low < ColumnSampler.SEA_TOP) return true;
        // Pieces of vanilla's older kind take their height from the ground when they are built. A single one at a height
        // of its own (ruined portals) has looked at the ground already.
        if (pieces.size() == 1 && !waits(all)) return true;
        return StructureRules.flatEnough(high - low, Math.min(all.getXSpan(), all.getZSpan()));
    }

    /** At vanilla's stand-in heights: 64 (temples, huts) or 90 (templates), until the ground is known. */
    private static boolean waits(BoundingBox b) {
        return b.minY() == 64 || b.minY() == 90;
    }

    private static boolean standsAboveSea(BoundingBox b, int[] ground) {
        return ground[1] < ColumnSampler.SEA_TOP && !waits(b) && b.maxY() <= ColumnSampler.SEA_TOP
                && b.minY() - ground[1] > StructureRules.MOST_ABOVE_SEA_FLOOR;
    }

    private static int toSeaFloor(ColumnSampler cs, List<StructurePiece> pieces, ColumnSampler.Column c) {
        int bottom = Integer.MAX_VALUE, low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (StructurePiece p : pieces) {
            BoundingBox b = p.getBoundingBox();
            int[] g = ground(cs, b, c);
            if (p instanceof PoolElementStructurePiece || !standsAboveSea(b, g)) return 0;
            bottom = Math.min(bottom, b.minY());
            low = Math.min(low, g[0]);
            high = Math.max(high, g[1]);
        }
        return StructureRules.toSeaFloor(bottom, low, high);
    }

    /** Lowest and highest ground block at the corners and the middle of a piece's footprint. */
    private static int[] ground(ColumnSampler cs, BoundingBox b, ColumnSampler.Column c) {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int i = 0; i < 5; i++) {
            int x = i == 4 ? b.minX() + b.maxX() >> 1 : (i & 1) == 0 ? b.minX() : b.maxX();
            int z = i == 4 ? b.minZ() + b.maxZ() >> 1 : i < 2 ? b.minZ() : b.maxZ();
            cs.sample(x, z, c);
            low = Math.min(low, c.groundY());
            high = Math.max(high, c.groundY());
        }
        return new int[]{low, high};
    }

    private record Place(int dx, int dz, int drop) {}

    private static StructureStart elsewhere(ColumnSampler cs, CaveRivers rivers, StructureStart start, Structure.GenerationContext ctx, ColumnSampler.Column c) {
        ChunkPos home = ctx.chunkPos();
        BoundingBox box = start.getBoundingBox();
        int reach = Math.max(6, Math.min(40, Math.max(box.getXSpan(), box.getZSpan()) / 2));
        List<Place> places = new ArrayList<>();
        for (int[] m : StructureRules.nearby(mostChunks(box), home.x * 5 + home.z * 3)) {
            int x = home.getMinBlockX() + 8 + m[0] * 16, z = home.getMinBlockZ() + 8 + m[1] * 16, low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
            boolean dry = true;
            for (int i = 0; i < 5 && dry; i++) {
                cs.sample(i == 4 ? x : x + ((i & 1) * 2 - 1) * reach, i == 4 ? z : z + ((i >> 1) * 2 - 1) * reach, c);
                dry = c.waterTop == Integer.MIN_VALUE || c.waterTop <= c.surfaceY;
                low = Math.min(low, c.surfaceY);
                high = Math.max(high, c.surfaceY);
            }
            if (dry) places.add(new Place(m[0], m[1], high - low));
        }
        places.sort(Comparator.comparingInt(Place::drop)); // a stable sort: the nearest of equals first
        for (Place p : places.subList(0, Math.min(MOST_TRIES, places.size()))) {
            ChunkPos at = new ChunkPos(home.x + p.dx, home.z + p.dz);
            Optional<Structure.GenerationStub> stub = start.getStructure().findValidGenerationPoint(new Structure.GenerationContext(ctx.registryAccess(),
                    ctx.chunkGenerator(), ctx.biomeSource(), ctx.randomState(), ctx.structureTemplateManager(), ctx.seed(), at, ctx.heightAccessor(), ctx.validBiome()));
            if (stub.isEmpty()) continue;
            StructureStart s = new StructureStart(start.getStructure(), home, start.getReferences(), stub.get().getPiecesBuilder().build());
            if (s.isValid() && inReach(home, s.getBoundingBox()) && sits(cs, s.getStructure(), s.getPieces(), c)
                    && offRivers(rivers, s.getStructure(), s.getPieces())) return s;
        }
        return StructureStart.INVALID_START;
    }

    /** Chunks look for structures that touch them only in starts up to 8 chunks away. */
    private static boolean inReach(ChunkPos home, BoundingBox b) {
        return b.minX() >> 4 >= home.x - 8 && b.maxX() >> 4 <= home.x + 8 && b.minZ() >> 4 >= home.z - 8 && b.maxZ() >> 4 <= home.z + 8;
    }

    private static StructureStart move(StructureStart start, int dy) {
        if (dy == 0) return start;
        List<StructurePiece> pieces = start.getPieces();
        for (StructurePiece p : pieces) {
            p.move(0, dy, 0);
            if (!(p instanceof PoolElementStructurePiece e)) continue;
            JigsawJunction[] old = e.getJunctions().toArray(JigsawJunction[]::new);
            e.getJunctions().clear();
            for (JigsawJunction j : old) {
                e.addJunction(new JigsawJunction(j.getSourceX(), j.getSourceGroundY() + dy, j.getSourceZ(), j.getDeltaY(), j.getDestProjection()));
            }
        }
        return new StructureStart(start.getStructure(), start.getChunkPos(), start.getReferences(), new PiecesContainer(pieces));
    }

    /** A jigsaw structure that may start on the surface (put on every one by {@code JigsawStructureMixin}). */
    public interface SurfaceStart {
        boolean earthTerrain$startsOnSurface();
    }
}
