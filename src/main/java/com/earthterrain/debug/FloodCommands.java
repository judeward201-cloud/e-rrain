package com.earthterrain.debug;

import com.earthterrain.flood.FloodConfig;
import com.earthterrain.flood.core.FloodSource;
import com.earthterrain.flood.run.FloodRunner;
import com.earthterrain.flood.run.Floods;
import com.earthterrain.flood.run.RiverWatch;
import com.earthterrain.flood.watch.Catchment;
import com.earthterrain.flood.watch.Gauge;
import com.earthterrain.flood.write.FloodTest;
import com.earthterrain.flood.write.FloodWriting;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Floods for testing: /tc flood start river &lt;strength&gt; (times what fits in the channel) at the nearest river, stop (no more water comes),
 * info, end (all flood water goes away), watch (the rivers watched near here), rain &lt;mm&gt; (water into their catchments), and /tc flood &lt;depth&gt;, a pool without a simulation.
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
                .then(Commands.literal("watch").executes(FloodCommands::watch))
                .then(Commands.literal("rain").then(Commands.argument("mm", DoubleArgumentType.doubleArg(0.1, 1000)).executes(FloodCommands::rain)))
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
                            + "/tc flood stop ends it, /tc flood info shows it.", r.x(), r.z(), r.width(), r.depth(), r.source(strength, Floods.MOST).most(), FloodSource.LASTS / 60));
        }));
        return say(c, "Looking for the nearest river...");
    }

    private static int stop(CommandContext<CommandSourceStack> c) {
        FloodRunner r = Floods.get(c.getSource().getLevel());
        if (r == null || r.over()) return no(c, "No flood here.");
        r.endSources();
        return say(c, "No more water comes in. What is there runs off; hollows keep puddles that dry by a quarter block a day. /tc flood end takes all away.");
    }

    private static int end(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        if (FloodTest.sink(level)) return say(c, "The test pool sinks.");
        FloodRunner r = Floods.get(level);
        if (r == null || r.over()) return no(c, "No flood here. Flood water that is left somewhere goes away by itself.");
        r.clear();
        return say(c, "The flood is over; its water goes away.");
    }

    private static int info(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        FloodRunner r = Floods.get(level);
        String writer = "\n blocks: " + FloodWriting.cost(level);
        if (r != null && r.watching()) writer += "\n watch: " + r.rivers().size() + " rivers (/tc flood watch), " + Floods.watchCost(level);
        if (r == null || r.over()) return say(c, (FloodWriting.shown(level) != null ? "Only the test pool." : "No flood here.") + writer);
        FloodRunner.Info i = r.info();
        String costs = writer;
        return say(c, String.format("Flood: %d sources, %.0f blocks³ a second come in%s\n tiles of 128 blocks: %d, moving %d, waiting for ground %d\n water %.0f blocks³, gone so far %.0f\n"
                        + " step: %.1f ms per quarter second in %.1f parts (worst %.1f), %d skipped", i.sources(), i.inflow(), i.full() ? " (at the limit: the flood grows no further)" : "",
                i.tiles(), i.moving(), i.waiting(), i.volume(), i.ranOff(), i.millis(), i.steps(), i.worst(), i.skipped()) + costs);
    }

    private static final String OFF = "No rivers are watched: the setting howOften in config/earth_terrain-floods.toml is NEVER, or they are still looked for.";

    private static int watch(CommandContext<CommandSourceStack> c) {
        FloodRunner r = Floods.get(c.getSource().getLevel());
        if (r == null || !r.watching() || r.rivers().isEmpty()) return no(c, OFF);
        Vec3 at = c.getSource().getPosition();
        List<RiverWatch.Status> all = new ArrayList<>(r.rivers());
        all.sort(Comparator.comparing((RiverWatch.Status s) -> s.state() == RiverWatch.State.NORMAL)
                .thenComparingDouble(s -> Math.hypot(s.gauge().x() - at.x, s.gauge().z() - at.z)));
        StringBuilder out = new StringBuilder(String.format("%d rivers watched, how often: %s. Flow in times the normal one; over %.0f it floods.", all.size(), FloodConfig.howOften(), Catchment.START));
        for (RiverWatch.Status s : all.subList(0, Math.min(12, all.size()))) {
            Gauge g = s.gauge();
            out.append(String.format("\n %d %d: %.2f x normal, %s", g.x(), g.z(), s.times(), switch (s.state()) {
                case NORMAL -> s.times() > Catchment.START ? "high, waits for room" : "calm";
                case RISES -> "about to flood";
                case FLOODS -> String.format("floods, %.0f blocks³ a second more at %d %d", s.pours(), g.pourX(), g.pourZ());
                case QUIET -> "high, left alone until it is down";
            }));
            out.append(String.format(" (%.1f km², answers in %.0f h)", g.cells() * 0.001024, g.hours()));
        }
        if (all.size() > 12) out.append("\n and ").append(all.size() - 12).append(" more");
        return say(c, out.toString());
    }

    private static int rain(CommandContext<CommandSourceStack> c) {
        double mm = DoubleArgumentType.getDouble(c, "mm");
        if (!Floods.rain(c.getSource().getLevel(), mm)) return no(c, OFF);
        return say(c, String.format("%.0f mm of water poured into all watched catchments. Rivers over %.0f x normal (/tc flood watch) flood in about an hour of the game.", mm, Catchment.START));
    }

    private static int pool(CommandContext<CommandSourceStack> c) {
        if (!FloodTest.rise(c.getSource().getLevel(), BlockPos.containing(c.getSource().getPosition()), DoubleArgumentType.getDouble(c, "depth"))) {
            return no(c, "A flood runs here: /tc flood end first.");
        }
        return say(c, "Test flood: a pool 48 blocks wide rises here. /tc flood end lets it sink.");
    }
}
