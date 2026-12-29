package com.earthterrain.debug;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.FarBlocks;
import com.earthterrain.gen.chunk.FarColumn;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.BiomeId;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * /tc far &lt;x&gt; &lt;z&gt; &lt;chunks&gt;: compares the far terrain made for Distant Horizons ({@link FarColumn}) with real
 * chunks around a spot, per biome: ground height, what the ground is, and how much is under leaves and how high. Makes the chunks.
 */
final class FarCompare {
    private static final class Tally {
        int n, off, top, realLeaf, farLeaf, realSnow, farSnow;
        long diff, realCrown, farCrown;
        int worst;
        final Map<String, Integer> tops = new HashMap<>(), leaves = new HashMap<>();
    }

    private FarCompare() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("far").then(Commands.argument("x", IntegerArgumentType.integer())
                .then(Commands.argument("z", IntegerArgumentType.integer())
                        .then(Commands.argument("chunks", IntegerArgumentType.integer(0, 8)).executes(c -> run(c.getSource(),
                                IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z"),
                                IntegerArgumentType.getInteger(c, "chunks"))))));
    }

    private static int run(CommandSourceStack src, int x0, int z0, int r) {
        ServerLevel level = src.getLevel();
        if (!(level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator gen)) {
            src.sendFailure(Component.literal("This dimension does not use the E-rrain generator."));
            return 0;
        }
        FarColumn<BlockState> far = new FarColumn<>(new ColumnSampler(gen.manager()), new FarBlocks(gen), level.getMinBuildHeight(), level.getMaxBuildHeight());
        Map<BiomeId, Tally> tallies = new TreeMap<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int cz = (z0 >> 4) - r; cz <= (z0 >> 4) + r; cz++) for (int cx = (x0 >> 4) - r; cx <= (x0 >> 4) + r; cx++) {
            LevelChunk chunk = level.getChunk(cx, cz);
            far.prepare(cx << 4, cz << 4, (cx << 4) + 15, (cz << 4) + 15);
            for (int i = 0; i < 256; i++) {
                int x = (cx << 4) + (i & 15), z = (cz << 4) + (i >> 4);
                int crown = Integer.MIN_VALUE;
                boolean snow = false;
                BlockState b = Blocks.AIR.defaultBlockState();
                String leaf = null;
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                for (; y > level.getMinBuildHeight(); y--) {
                    b = chunk.getBlockState(p.set(x, y, z));
                    if (b.is(BlockTags.LEAVES)) {
                        if (crown == Integer.MIN_VALUE) { crown = y; leaf = name(b); }
                    } else if (b.is(Blocks.SNOW)) snow = true;
                    else if (b.blocksMotion() && !b.is(BlockTags.LOGS) && !b.is(Blocks.ICE)) break;
                }
                List<FarColumn.Run<BlockState>> runs = far.build(x, z, true);
                Tally t = tallies.computeIfAbsent(far.col.biome, k -> new Tally());
                t.n++;
                int d = far.col.surfaceY - y;
                t.diff += d;
                if (d != 0) t.off++;
                if (Math.abs(d) > Math.abs(t.worst)) t.worst = d;
                BlockState ground = null;
                boolean farSnow = false;
                for (FarColumn.Run<BlockState> run : runs) {
                    if (run.state().is(BlockTags.LEAVES)) { t.farLeaf++; t.farCrown += run.top() - 1 - far.col.surfaceY; }
                    if (run.state().is(Blocks.SNOW)) farSnow = true;
                    if (run.top() == far.col.surfaceY + 1) { ground = run.state(); break; }
                }
                if (crown != Integer.MIN_VALUE) { t.realLeaf++; t.realCrown += crown - y; t.leaves.merge(leaf, 1, Integer::sum); }
                if (snow) t.realSnow++;
                if (farSnow) t.farSnow++;
                if (ground != null && ground.is(b.getBlock())) t.top++;
                else t.tops.merge(name(b) + "<-" + (ground == null ? "?" : name(ground)), 1, Integer::sum);
            }
        }
        StringBuilder s = new StringBuilder("Far terrain against real chunks (far - real)");
        tallies.forEach((biome, t) -> s.append(String.format(java.util.Locale.ROOT,
                "\n%s n %d: height off %.0f%% mean %.2f worst %d; ground same %.0f%% %s; leaves real %.0f%% high %.1f %s, far %.0f%% high %.1f; snow real %.0f%% far %.0f%%",
                biome, t.n, pc(t.off, t), t.diff / (double) t.n, t.worst, pc(t.top, t), most(t.tops), pc(t.realLeaf, t),
                t.realCrown / Math.max(1.0, t.realLeaf), most(t.leaves), pc(t.farLeaf, t), t.farCrown / Math.max(1.0, t.farLeaf), pc(t.realSnow, t), pc(t.farSnow, t))));
        src.sendSuccess(() -> Component.literal(s.toString()), false);
        return 1;
    }

    private static double pc(int part, Tally t) {
        return 100.0 * part / t.n;
    }

    private static String name(BlockState b) {
        Block k = b.getBlock();
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(k).getPath();
    }

    private static String most(Map<String, Integer> m) {
        return m.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(3)
                .map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", ", "(", ")"));
    }
}
