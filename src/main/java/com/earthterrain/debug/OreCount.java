package com.earthterrain.debug;

import com.earthterrain.gen.underground.OreHeights;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.Tags;

/**
 * /tc ores &lt;radius&gt;: counts every ore block (tag c:ores) in the chunks around the command's position, generating
 * them if needed, as blocks per 100,000 blocks of rock in height bands. The bands are the same vanilla bands in every
 * dimension, moved with {@link OreHeights}, so a vanilla world and an E-rrain world can be compared line by line.
 */
final class OreCount {
    private static final int[] BANDS = {-64, -48, -32, -16, 0, 16, 32, 63, 80, 112, 160, 224, 320};

    private OreCount() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("ores").then(Commands.argument("radius", IntegerArgumentType.integer(0, 16))
                .executes(c -> run(c.getSource(), IntegerArgumentType.getInteger(c, "radius"))));
    }

    private static int run(CommandSourceStack src, int radius) {
        ServerLevel level = src.getLevel();
        OreHeights h = new OreHeights(level.getMinBuildHeight(), level.getMaxBuildHeight());
        int bands = BANDS.length - 1;
        int[] edges = new int[bands + 1];
        for (int i = 0; i <= bands; i++) edges[i] = (int) Math.round(h.toWorld(BANDS[i]));
        long[] rock = new long[bands];
        Map<String, long[]> ores = new TreeMap<>();
        int cx = SectionPos.blockToSectionCoord(src.getPosition().x), cz = SectionPos.blockToSectionCoord(src.getPosition().z);
        long t0 = System.nanoTime();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) level.getChunk(cx + x, cz + z);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                ChunkAccess chunk = level.getChunk(cx + x, cz + z);
                for (int s = 0; s < chunk.getSectionsCount(); s++) {
                    LevelChunkSection sec = chunk.getSection(s);
                    if (sec.hasOnlyAir()) continue;
                    int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(s));
                    for (int dy = 0; dy < 16; dy++) {
                        int b = 0;
                        while (b < bands - 1 && y0 + dy >= edges[b + 1]) b++;
                        for (int i = 0; i < 256; i++) {
                            var st = sec.getBlockState(i & 15, dy, i >> 4);
                            if (st.is(Tags.Blocks.ORES)) {
                                rock[b]++;
                                ores.computeIfAbsent(name(st.getBlock()), k -> new long[bands])[b]++;
                            } else if (st.is(BlockTags.STONE_ORE_REPLACEABLES) || st.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)) {
                                rock[b]++;
                            }
                        }
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder("ore blocks per 100,000 rock blocks\nfrom Y\tto Y\trock");
        ores.keySet().forEach(k -> sb.append('\t').append(k));
        for (int b = 0; b < bands; b++) {
            sb.append('\n').append(edges[b]).append('\t').append(edges[b + 1] - 1).append('\t').append(rock[b]);
            for (long[] n : ores.values()) sb.append('\t').append(rock[b] == 0 ? "-" : String.valueOf(Math.round(n[b] * 1e5 / rock[b])));
        }
        Path file = src.getServer().getWorldPath(LevelResource.ROOT).resolve("earth_terrain").resolve("ores_" + cx + "_" + cz + ".tsv");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, sb);
        } catch (IOException e) {
            src.sendFailure(Component.literal("Could not write " + file + ": " + e));
            return 0;
        }
        int side = 2 * radius + 1;
        src.sendSuccess(() -> Component.literal(sb + "\n" + side * side + " chunks, ready in " + ms + " ms. Wrote " + file.toAbsolutePath().normalize()), false);
        return 1;
    }

    /** Stone and deepslate versions count as one ore. */
    private static String name(Block b) {
        return BuiltInRegistries.BLOCK.getKey(b).toString().replace("deepslate_", "").replace("minecraft:", "");
    }
}
