package com.earthterrain.slide.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.write.FloodWaterBlock;
import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.placed.core.PlacedBlocks;
import com.earthterrain.slide.BuildDamage;
import com.earthterrain.slide.SlideConfig;
import com.earthterrain.slide.write.SlideGround;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The blocks of the world for one slide (G4.3.4, G4.3.5): what is ground, what grows on it and what somebody built, and what the rubble is made of:
 * of what the slide has torn off lately. Never loads a chunk. Server thread.
 */
public final class SlideBlocks implements SlideGround {
    /** Earth and rock that may slide. */
    static final TagKey<Block> GROUND = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "slides"));
    /** To the players only: no neighbour reacts, so nothing pops off or starts to flow. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Blocks under the ground in which a cellar keeps a slide off, and most logs of one tree. */
    private static final int CELLAR = 20, TREE = 300;

    private final ServerLevel level;
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    /** Rubble is drawn from what was torn off last. */
    private final BlockState[] pile = new BlockState[64];
    private int piled;
    private boolean own;
    private final double wet;
    private int logs, changed;
    private final List<BlockState> trunks = new ArrayList<>();

    /** @param wet how full of water the ground is, 0..1: wet dirt lies there as mud */
    SlideBlocks(ServerLevel level, double wet) {
        this.level = level;
        this.wet = wet;
        BlockState[] first = {Blocks.COARSE_DIRT.defaultBlockState(), Blocks.DIRT.defaultBlockState(), Blocks.DIRT.defaultBlockState(), Blocks.GRAVEL.defaultBlockState(),
                Blocks.COARSE_DIRT.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState()};
        for (int i = 0; i < pile.length; i++) pile[i] = first[i % first.length];
    }

    /** For mudflows: what they lay down is always this, whatever ground they come over. */
    public SlideBlocks(ServerLevel level, java.util.function.IntFunction<BlockState> of) {
        this(level, 1);
        for (int i = 0; i < pile.length; i++) pile[i] = of.apply(i);
        own = true;
    }

    // ---- what a block is ----

    private LevelChunk chunk(int x, int z) {
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4);
    }

    /** Water, lava and the ice on it; flood water is none, it gives way. */
    private static boolean isWater(BlockState s) {
        return !s.getFluidState().isEmpty() && !s.is(FloodWaterBlock.BLOCK.get()) || s.is(Blocks.ICE) || s.is(Blocks.FROSTED_ICE);
    }

    /** Trees, plants, snow, flood water: what stands on natural ground. */
    private static boolean grows(BlockState s) {
        return s.canBeReplaced() || s.is(FloodWaterBlock.BLOCK.get()) || s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS)
                || s.is(BlockTags.REPLACEABLE_BY_TREES) || s.is(BlockTags.CORAL_PLANTS) || s.is(Blocks.CACTUS) || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.BAMBOO)
                || s.is(Blocks.BAMBOO_SAPLING) || s.is(Blocks.SNOW) || s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM) || s.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.PUMPKIN) || s.is(Blocks.MELON) || s.is(Blocks.BEE_NEST) || s.is(Blocks.COCOA)
                || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.COBWEB) || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUDDY_MANGROVE_ROOTS) || s.is(Blocks.MOSS_CARPET)
                || s.is(Blocks.AZALEA) || s.is(Blocks.FLOWERING_AZALEA) || s.is(Blocks.POINTED_DRIPSTONE);
    }

    /** Something a player placed, or, as nobody can tell in land from before the marks, anything that is not plainly land. Villages count too. */
    private static boolean built(BlockState s, PlacedBlocks marks, int x, int y, int z) {
        if (s.isAir() || isWater(s)) return false;
        if (marks != null && marks.has(x, y, z)) return true;
        if (grows(s)) return false;
        return !s.is(GROUND) || (marks == null || !marks.watchedFromStart()) && s.is(Blocks.COBBLESTONE);
    }

    /** What slides leave standing when builds only suffer a little: stone, brick, concrete, metal. */
    private static boolean strong(BlockState s) {
        float hard = s.getBlock().defaultDestroyTime();
        return hard < 0 || s.is(BlockTags.MINEABLE_WITH_PICKAXE) && hard >= 0.7f;
    }

    /** The ground of one column, whether water lies on it and whether something is built on it or close under it. */
    public record Look(int top, boolean water, boolean built) {}

    /** Null if the chunk isn't loaded. */
    public Look look(int x, int z) {
        LevelChunk c = chunk(x, z);
        if (c == null) return null;
        PlacedBlocks marks = PlayerBlocks.of(c);
        boolean water = false, built = false;
        int y = c.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15), lowest = level.getMinBuildHeight();
        for (; y > lowest; y--) {
            BlockState s = c.getBlockState(at.set(x, y, z));
            if (s.isAir()) continue;
            if (isWater(s)) water = true;
            else if (built(s, marks, x, y, z)) built = true;
            else if (s.is(GROUND)) break;
        }
        if (marks != null && !marks.isBlank()) for (int d = 1; d <= CELLAR && !built; d++) built = marks.has(x, y - d, z);
        return new Look(y, water, built);
    }

    /** For mudflows: Y of the top of the water or ice that is the first thing from above, but for plants and air; the lowest number if something else is. The chunk is loaded. */
    public int water(int x, int z) {
        LevelChunk c = chunk(x, z);
        for (int y = c.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15); y > level.getMinBuildHeight(); y--) {
            BlockState s = c.getBlockState(at.set(x, y, z));
            if (s.isAir() || !isWater(s) && grows(s)) continue;
            return water(x, z, y) ? y : Short.MIN_VALUE;
        }
        return Short.MIN_VALUE;
    }

    public boolean water(int x, int z, int y) {
        BlockState s = chunk(x, z).getBlockState(at.set(x, y, z));
        return isWater(s) && !s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
    }

    // ---- for the writer ----

    @Override
    public boolean ready(int cx, int cz) {
        // The neighbours too: a falling tree tells the blocks beside it, and that must not load anything.
        return chunk(cx << 4, cz << 4) != null && chunk(cx + 1 << 4, cz << 4) != null && chunk(cx - 1 << 4, cz << 4) != null
                && chunk(cx << 4, cz + 1 << 4) != null && chunk(cx << 4, cz - 1 << 4) != null;
    }

    @Override
    public int top(int x, int z) {
        return look(x, z).top;
    }

    @Override
    public boolean spared(int x, int z) {
        Look l = look(x, z);
        return l.water || l.built && SlideConfig.builds() == BuildDamage.OFF;
    }

    private void set(LevelChunk c, int x, int y, int z, BlockState s, int flags) {
        level.setBlock(new BlockPos(x, y, z), s, flags);
        changed++;
    }

    @Override
    public void sweep(int x, int z, boolean hard) {
        LevelChunk c = chunk(x, z);
        PlacedBlocks marks = PlayerBlocks.of(c);
        BuildDamage damage = SlideConfig.builds();
        for (int y = c.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15); y > level.getMinBuildHeight(); y--) {
            BlockState s = c.getBlockState(at.set(x, y, z));
            if (s.isAir()) continue;
            boolean built = built(s, marks, x, y, z);
            if (!built && s.is(GROUND) || isWater(s)) return;
            if (built) {
                if (hard && (damage == BuildDamage.ALL && s.getBlock().defaultDestroyTime() >= 0 || damage == BuildDamage.WEAK && !strong(s))) set(c, x, y, z, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            } else if (s.is(BlockTags.LOGS)) {
                fell(x, y, z);
            } else {
                set(c, x, y, z, Blocks.AIR.defaultBlockState(), FLAGS);
            }
        }
    }

    /** Takes a whole tree, also what stands beside the slide; its leaves wither by themselves. */
    private void fell(int x, int y, int z) {
        ArrayDeque<BlockPos> next = new ArrayDeque<>();
        next.add(new BlockPos(x, y, z));
        for (int n = 0; !next.isEmpty() && n < TREE; ) {
            BlockPos p = next.poll();
            LevelChunk c = chunk(p.getX(), p.getZ());
            if (c == null || !ready(p.getX() >> 4, p.getZ() >> 4)) continue;
            BlockState s = c.getBlockState(p);
            if (!s.is(BlockTags.LOGS) || built(s, PlayerBlocks.of(c), p.getX(), p.getY(), p.getZ())) continue;
            set(c, p.getX(), p.getY(), p.getZ(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            n++;
            logs++;
            if (trunks.size() < 32 && s.hasProperty(RotatedPillarBlock.AXIS)) trunks.add(s);
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) if (!q.equals(p)) next.add(q.immutable());
        }
    }

    @Override
    public int cut(int x, int z, int y) {
        LevelChunk c = chunk(x, z);
        PlacedBlocks marks = PlayerBlocks.of(c);
        int from = c.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15), ground = 0;
        // Under a wall that stands the ground stays: no build is left hanging in the air.
        for (int h = from; h > y; h--) if (built(c.getBlockState(at.set(x, h, z)), marks, x, h, z)) return 0;
        for (int h = from; h > y; h--) {
            BlockState s = c.getBlockState(at.set(x, h, z));
            if (s.isAir() || isWater(s)) continue;
            if (s.is(GROUND)) {
                ground++;
                if (!own) pile[piled++ & 63] = rubble(s);
            }
            set(c, x, h, z, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        return ground;
    }

    @Override
    public int fill(int x, int z, int y) {
        LevelChunk c = chunk(x, z);
        PlacedBlocks marks = PlayerBlocks.of(c);
        int put = 0;
        for (int h = look(x, z).top + 1; h <= y && h < level.getMaxBuildHeight(); h++) {
            BlockState s = c.getBlockState(at.set(x, h, z));
            if (built(s, marks, x, h, z) || isWater(s)) continue;
            set(c, x, h, z, pick(x, h, z, marks), FLAGS);
            put++;
        }
        return put;
    }

    @Override
    public void churn(int x, int z) {
        LevelChunk c = chunk(x, z);
        int y = look(x, z).top;
        BlockState s = c.getBlockState(at.set(x, y, z));
        if (!s.is(GROUND) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.GRAVEL) || s.is(Blocks.MUD) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.DIRT)) return;
        set(c, x, y, z, pick(x, y, z, PlayerBlocks.of(c)), FLAGS);
    }

    @Override
    public void trunk(int x, int z, boolean alongX) {
        if (logs < 3 || trunks.isEmpty()) return;
        int y = top(x, z), most = Math.min(logs, 3 + (x * 7 + z * 13 >> 1 & 3)), n = 0;
        while (n < most) {
            int tx = alongX ? x + n : x, tz = alongX ? z : z + n;
            if (!ready(tx >> 4, tz >> 4) || spared(tx, tz) || top(tx, tz) != y) break;
            n++;
        }
        if (n < 2) return;
        BlockState log = trunks.get(Math.floorMod(x * 31 + z, trunks.size())).setValue(RotatedPillarBlock.AXIS, alongX ? Direction.Axis.X : Direction.Axis.Z);
        for (int k = 0; k < n; k++) set(null, alongX ? x + k : x, y + 1, alongX ? z : z + k, log, FLAGS);
        logs -= n;
    }

    @Override
    public int changed() {
        int n = changed;
        changed = 0;
        return n;
    }

    /** What a block of ground is once it has gone down a slope. */
    private static BlockState rubble(BlockState s) {
        if (s.is(Blocks.MUD) || s.is(Blocks.CLAY) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.GRAVEL) || s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.TUFF)
                || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.CALCITE) || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.ANDESITE) || s.is(Blocks.DIORITE)
                || s.is(Blocks.GRANITE) || s.is(Blocks.BASALT) || s.is(Blocks.COBBLED_DEEPSLATE)) return s;
        if (s.is(BlockTags.DIRT)) return Blocks.DIRT.defaultBlockState();
        if (s.is(Blocks.DEEPSLATE)) return Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        return Blocks.COBBLESTONE.defaultBlockState();
    }

    private BlockState pick(int x, int y, int z, PlacedBlocks marks) {
        long h = net.minecraft.util.Mth.getSeed(x, y, z);
        BlockState s = pile[(int) (h >>> 20 & 63)];
        // Gravel would sink in the water the mud runs over.
        if (own && s.is(Blocks.GRAVEL) && water(x, z, y - 1)) return Blocks.MUD.defaultBlockState();
        // In land without marks cobblestone passes for a build.
        if (s.is(Blocks.COBBLESTONE) && (marks == null || !marks.watchedFromStart())) return Blocks.GRAVEL.defaultBlockState();
        if (!s.is(Blocks.DIRT)) return s;
        double d = (h >>> 30 & 1023) / 1024.0;
        return d < 0.6 * wet ? Blocks.MUD.defaultBlockState() : d > 0.75 ? Blocks.GRAVEL.defaultBlockState() : d > 0.5 ? Blocks.COARSE_DIRT.defaultBlockState() : s;
    }

    /** For the picture of the falling earth: a block of the rubble. */
    public BlockState sample(int k) {
        return pile[k & 63];
    }
}
