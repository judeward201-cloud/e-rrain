package com.earthterrain.debug;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.MapExport;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.region.RegionManager;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.io.File;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/** /tc info, /tc map &lt;layer&gt;, /tc region status, /tc ores &lt;radius&gt;, /tc structures &lt;radius&gt;, /tc far &lt;x&gt; &lt;z&gt; &lt;chunks&gt;, /tc locate entrance [mouth|sinkhole]|cave_river, /tc genspeed [reset], /tc placed &lt;pos&gt;, /tc flood &lt;depth&gt;|end. */
public final class TcCommands {
    private TcCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("tc").requires(s -> s.hasPermission(2))
                .then(Commands.literal("info").executes(TcCommands::info))
                .then(Commands.literal("map").then(Commands.argument("layer", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(MapExport.LAYERS, b))
                        .executes(TcCommands::map)))
                .then(OreCount.command())
                .then(StructureCount.command())
                .then(FarCompare.command())
                .then(Commands.literal("genspeed")
                        .executes(c -> { c.getSource().sendSuccess(() -> Component.literal(com.earthterrain.gen.chunk.GenTimes.report()), false); return 1; })
                        .then(Commands.literal("reset").executes(c -> {
                            com.earthterrain.gen.chunk.GenTimes.reset();
                            c.getSource().sendSuccess(() -> Component.literal("Generation timers reset."), false);
                            return 1;
                        })))
                .then(Commands.literal("locate").then(Commands.literal("entrance").executes(c -> locateEntrance(c, 0))
                        .then(Commands.literal("mouth").executes(c -> locateEntrance(c, 1)))
                        .then(Commands.literal("sinkhole").executes(c -> locateEntrance(c, 2))))
                        .then(Commands.literal("cave_river").executes(TcCommands::locateCaveRiver)))
                .then(Commands.literal("region").then(Commands.literal("status").executes(TcCommands::status)))
                .then(Commands.literal("flood").then(Commands.literal("end").executes(c -> {
                            com.earthterrain.flood.write.FloodTest.sink(c.getSource().getLevel());
                            c.getSource().sendSuccess(() -> Component.literal("The test flood sinks."), false);
                            return 1;
                        }))
                        .then(Commands.argument("depth", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.1, 16)).executes(c -> {
                            double depth = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "depth");
                            com.earthterrain.flood.write.FloodTest.rise(c.getSource().getLevel(), BlockPos.containing(c.getSource().getPosition()), depth);
                            c.getSource().sendSuccess(() -> Component.literal("Test flood: a pool 48 blocks wide rises here. /tc flood end lets it sink."), false);
                            return 1;
                        })))
                .then(Commands.literal("placed").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(TcCommands::placed))));
    }

    /** Who placed a block, and how many marks its chunk holds (G3.3.1). */
    private static int placed(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        ServerLevel level = ctx.getSource().getLevel();
        var marks = com.earthterrain.placed.PlayerBlocks.of(level.getChunkAt(pos));
        String s = String.format("%s at %s: %s; %d marked in this chunk, watched from the start: %s", level.getBlockState(pos).getBlock().getName().getString(),
                pos.toShortString(), com.earthterrain.placed.PlayerBlocks.origin(level, pos), marks == null ? 0 : marks.count(),
                marks != null && marks.watchedFromStart() ? "yes" : "no");
        ctx.getSource().sendSuccess(() -> Component.literal(s), false);
        return marks == null ? 0 : marks.count();
    }

    private static RegionManager manager(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        if (level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator g) return g.manager();
        src.sendFailure(Component.literal("This dimension does not use the E-rrain generator."));
        return null;
    }

    private static int locateEntrance(CommandContext<CommandSourceStack> ctx, int only) {
        CommandSourceStack src = ctx.getSource();
        if (!(src.getLevel().getChunkSource().getGenerator() instanceof TerrainChunkGenerator g)) {
            src.sendFailure(Component.literal("This dimension does not use the E-rrain generator."));
            return 0;
        }
        Vec3 p = src.getPosition();
        int x = (int) Math.floor(p.x), z = (int) Math.floor(p.z);
        var e = g.caveEntrances().nearest(x, z, 24, only);
        if (e == null) {
            src.sendFailure(Component.literal((only == 1 ? "No cave mouth" : only == 2 ? "No sinkhole" : "No cave entrance") + " within about 2300 blocks."));
            return 0;
        }
        int d = (int) Math.round(Math.hypot(e.x() - x, e.z() - z));
        String kind = e.kind() == 1 ? "Cave mouth" : "Sinkhole";
        src.sendSuccess(() -> Component.literal(String.format("%s at %d %d %d (%d blocks away)", kind, e.x(), e.y(), e.z(), d)), false);
        return d;
    }

    private static int locateCaveRiver(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!(src.getLevel().getChunkSource().getGenerator() instanceof TerrainChunkGenerator g)) {
            src.sendFailure(Component.literal("This dimension does not use the E-rrain generator."));
            return 0;
        }
        Vec3 p = src.getPosition();
        int x = (int) Math.floor(p.x), z = (int) Math.floor(p.z);
        var r = g.caveRivers().nearest(x, z, 4);
        if (r == null) {
            src.sendFailure(Component.literal("No cave river within about 4000 blocks."));
            return 0;
        }
        int d = (int) Math.round(Math.hypot(r.headX - x, r.headZ - z));
        src.sendSuccess(() -> Component.literal(String.format("Cave river: sinkhole at %d %d %d (%d blocks away), %s; %.0f blocks to its lake at %d %d %d",
                r.headX, r.groundY, r.headZ, d, r.fedByStream() ? "a stream runs into it" : "fed by a spring", r.length, r.endX, r.endLevel(), r.endZ)), false);
        return d;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RegionManager rm = manager(src);
        if (rm == null) return 0;
        Vec3 p = src.getPosition();
        int x = (int) Math.floor(p.x), z = (int) Math.floor(p.z);
        ColumnSampler.Column c = new ColumnSampler.Column();
        new ColumnSampler(rm).sample(x, z, c);
        int cs = rm.settings.cellSize(), n = rm.settings.cellsPerRegion();
        int gi = Math.floorDiv(x, cs), gj = Math.floorDiv(z, cs);
        RegionMaps r = rm.region(Math.floorDiv(gi, n), Math.floorDiv(gj, n));
        int cell = r.index(gi, gj);
        String wind = String.format("%.0f° speed %.2f", (Math.toDegrees(Math.atan2(r.windU[cell], -r.windV[cell])) + 360) % 360, r.windSpeed[cell]);
        src.sendSuccess(() -> Component.literal(String.format(
                "E-rrain @ %d,%d region (%d,%d)\n height %.0f (Y %d) biome %s\n temp %.1f°C rain %.2f slope %.2f\n wind %s\n flow %.1f river %s lake %s HAND %.0f\n decoration: not implemented (milestone 6)",
                x, z, r.rx, r.rz, c.height, c.surfaceY, c.biome.vanillaName(), c.temp * 50 - 15, c.rain, c.slope, wind,
                r.flow[cell], c.river, c.lake, r.hand[cell])), false);
        return 1;
    }

    private static int map(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RegionManager rm = manager(src);
        if (rm == null) return 0;
        String layer = StringArgumentType.getString(ctx, "layer");
        if (!MapExport.LAYERS.contains(layer)) {
            src.sendFailure(Component.literal("Unknown layer. Layers: " + MapExport.LAYERS));
            return 0;
        }
        Vec3 p = src.getPosition();
        int rb = rm.regionBlocks();
        RegionMaps r = rm.region(Math.floorDiv((int) Math.floor(p.x), rb), Math.floorDiv((int) Math.floor(p.z), rb));
        File dir = src.getServer().getWorldPath(LevelResource.ROOT).resolve("earth_terrain").resolve("maps").toFile();
        File file = new File(dir, layer + "_r." + r.rx + "." + r.rz + ".png");
        try {
            MapExport.write(r, layer, file);
        } catch (Exception e) {
            src.sendFailure(Component.literal("Export failed: " + e));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Wrote " + file.getAbsolutePath()), false);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        RegionManager rm = manager(src);
        if (rm == null) return 0;
        long g = rm.generated.get();
        StringBuilder stages = new StringBuilder();
        rm.stageTotals.forEach((k, v) -> stages.append(k).append('=').append(g == 0 ? 0 : v.get() / g).append("ms "));
        src.sendSuccess(() -> Component.literal(String.format(
                "Regions: %d generated, %d loaded from disk, avg %d ms, cached %d, queued %d, cache hits %d\n avg per stage: %s",
                g, rm.loaded.get(), g == 0 ? 0 : rm.totalMs.get() / g, rm.cached(), rm.queued(), rm.hits.get(), stages)), false);
        return 1;
    }
}
