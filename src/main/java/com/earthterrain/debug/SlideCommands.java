package com.earthterrain.debug;

import com.earthterrain.slide.run.Landslides;
import com.earthterrain.slide.run.SlideWatch;
import com.earthterrain.slide.core.Slope;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Landslides for testing: /tc slide (unstable places near here), start [seconds of signs] (the nearest slope that can come down does), rain &lt;mm&gt;
 * (water into the ground round the players, needs the setting), info.
 */
final class SlideCommands {
    private SlideCommands() {}

    private static final int RADIUS = 600;

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("slide").executes(SlideCommands::near)
                .then(Commands.literal("start").executes(c -> start(c, 20))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600)).executes(c -> start(c, IntegerArgumentType.getInteger(c, "seconds")))))
                .then(Commands.literal("rain").then(Commands.argument("mm", DoubleArgumentType.doubleArg(1, 1000)).executes(SlideCommands::rain)))
                .then(Commands.literal("info").executes(c -> say(c, String.join("\n ", Landslides.info(c.getSource().getLevel())))));
    }

    private static int say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int no(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendFailure(Component.literal(text));
        return 0;
    }

    private static final String NOT_HERE = "Landslides only happen in the overworld of the E-rrain generator.";

    private static int near(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        if (!Landslides.possible(level)) return no(c, NOT_HERE);
        BlockPos p = BlockPos.containing(c.getSource().getPosition());
        Landslides.spots(level, p.getX(), p.getZ(), RADIUS).whenComplete((all, e) -> {
            if (e != null) {
                no(c, "No answer: " + e);
                return;
            }
            // One line for each slope: cells beside a worse one say nothing new.
            List<SlideWatch.Spot> best = new ArrayList<>();
            for (SlideWatch.Spot s : all) if (best.size() < 8 && best.stream().noneMatch(b -> Math.hypot(b.x() - s.x(), b.z() - s.z()) < 100)) best.add(s);
            StringBuilder out = new StringBuilder(String.format("%d unstable cells of 32 blocks within %d blocks%s", all.size(), RADIUS, best.isEmpty() ? "." : ", the worst:"));
            for (SlideWatch.Spot s : best) {
                Slope o = s.slope();
                out.append(String.format("\n %d %d: risk %.2f, %.0f blocks of %s, comes down with %s", s.x(), s.z(), o.risk(), o.thick(),
                        o.kind().name().toLowerCase(java.util.Locale.ROOT), Double.isInfinite(o.rainToFail()) ? "a quake only" : String.format("%.0f mm of water over the usual", o.rainToFail())));
            }
            say(c, out.toString());
        });
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> c, int seconds) {
        ServerLevel level = c.getSource().getLevel();
        if (!Landslides.possible(level)) return no(c, NOT_HERE);
        BlockPos p = BlockPos.containing(c.getSource().getPosition());
        Landslides.start(level, p.getX(), p.getZ(), seconds * 20).whenComplete((s, e) -> {
            if (e != null) no(c, "No slide: " + e);
            else if (s == null) no(c, "No slope within 400 blocks can come down.");
            else say(c, String.format("The slope at %.0f %.0f comes down after %d s of signs (once it is worked out, a few seconds): about %.0f blocks. It cannot be undone. /tc slide info", s.x(), s.z(), seconds, s.volume()));
        });
        return say(c, "Looking for the nearest slope that can come down...");
    }

    private static int rain(CommandContext<CommandSourceStack> c) {
        double mm = DoubleArgumentType.getDouble(c, "mm");
        if (!Landslides.rain(c.getSource().getLevel(), mm)) return no(c, "No ground is watched: slidesHowOften in config/earth_terrain-landslides.toml is NEVER, or the maps are still made.");
        return say(c, String.format("%.0f mm more water in the ground round all players. A slope that gives way shows signs for a minute.", mm));
    }
}
