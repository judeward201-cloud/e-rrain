package com.earthterrain.debug;

import com.earthterrain.flood.core.FloodSource;
import com.earthterrain.flood.run.FloodRunner;
import com.earthterrain.flood.run.Floods;
import com.earthterrain.flood.write.FloodTest;
import com.earthterrain.flood.write.FloodWriting;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Floods for testing: /tc flood start river &lt;strength&gt; (times what fits in the channel) at the nearest river, stop (no more water comes),
 * info, end (all flood water goes away), and /tc flood &lt;depth&gt;, a pool without a simulation.
 */
final class FloodCommands {
    private FloodCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("flood")
                .then(Commands.literal("start").then(Commands.literal("river")
                        .then(Commands.argument("strength", DoubleArgumentType.doubleArg(0.1, 100)).executes(FloodCommands::start))))
                .then(Commands.literal("stop").executes(FloodCommands::stop))
                .then(Commands.literal("info").executes(FloodCommands::info))
                .then(Commands.literal("end").executes(FloodCommands::end))
                .then(Commands.argument("depth", DoubleArgumentType.doubleArg(0.1, 16)).executes(FloodCommands::pool));
    }

    private static int say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int no(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendFailure(Component.literal(text));
        return 0;
    }

    private static int start(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        if (!Floods.possible(level)) return no(c, "This dimension does not use the E-rrain generator.");
        double strength = DoubleArgumentType.getDouble(c, "strength");
        BlockPos p = BlockPos.containing(c.getSource().getPosition());
        Floods.startRiver(level, p.getX(), p.getZ(), strength).whenComplete((r, e) -> level.getServer().execute(() -> {
            if (e != null) no(c, "No flood: " + e);
            else if (r == null) no(c, "No river within about 700 blocks.");
            else say(c, String.format("Flood at the river at %d %d (%.0f blocks wide, %.1f deep): %.0f blocks³ a second more, all of it after a minute, for %.0f minutes. "
                            + "/tc flood stop ends it, /tc flood info shows it.", r.x(), r.z(), r.width(), r.depth(), r.source(strength, Floods.MOST).most, FloodSource.LASTS / 60));
        }));
        return say(c, "Looking for the nearest river...");
    }

    private static int stop(CommandContext<CommandSourceStack> c) {
        FloodRunner r = Floods.get(c.getSource().getLevel());
        if (r == null) return no(c, "No flood here.");
        r.endSources();
        return say(c, "No more water comes in. What is there runs off; hollows keep puddles that dry by a quarter block a day. /tc flood end takes all away.");
    }

    private static int end(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        if (FloodTest.sink(level)) return say(c, "The test pool sinks.");
        FloodRunner r = Floods.get(level);
        if (r == null) return no(c, "No flood here. Flood water that is left somewhere goes away by itself.");
        r.clear();
        return say(c, "The flood is over; its water goes away.");
    }

    private static int info(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        FloodRunner r = Floods.get(level);
        String writer = "\n blocks: " + FloodWriting.cost(level);
        if (r == null) return say(c, (FloodWriting.shown(level) != null ? "Only the test pool." : "No flood here.") + writer);
        FloodRunner.Info i = r.info();
        return say(c, String.format("Flood: %d sources, %.0f blocks³ a second come in%s\n tiles of 128 blocks: %d, moving %d, waiting for ground %d\n water %.0f blocks³, gone so far %.0f\n"
                        + " step: %.1f ms per quarter second in %.1f parts (worst %.1f), %d skipped", i.sources(), i.inflow(), i.full() ? " (at the limit: the flood grows no further)" : "",
                i.tiles(), i.moving(), i.waiting(), i.volume(), i.ranOff(), i.millis(), i.steps(), i.worst(), i.skipped()) + writer);
    }

    private static int pool(CommandContext<CommandSourceStack> c) {
        if (!FloodTest.rise(c.getSource().getLevel(), BlockPos.containing(c.getSource().getPosition()), DoubleArgumentType.getDouble(c, "depth"))) {
            return no(c, "A flood runs here: /tc flood end first.");
        }
        return say(c, "Test flood: a pool 48 blocks wide rises here. /tc flood end lets it sink.");
    }
}
