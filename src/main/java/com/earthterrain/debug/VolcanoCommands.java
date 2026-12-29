package com.earthterrain.debug;

import com.earthterrain.volcano.core.Activity;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.EruptionClock.Stage;
import com.earthterrain.volcano.core.Restless;
import com.earthterrain.volcano.run.Bombs;
import com.earthterrain.volcano.run.Buryings;
import com.earthterrain.volcano.run.Flows;
import com.earthterrain.volcano.run.Lavas;
import com.earthterrain.volcano.run.Mudflows;
import com.earthterrain.volcano.run.Volcanism;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * /tc volcano: the volcanoes near by that can erupt, with what they do and when they erupt next (G4.1.1.6). /tc volcano start
 * [smoke|rumbling|eruption|cooling|flow|fountain|bombs|bombs here|top] lets the nearest one begin now, with that stage (lava comes with the eruption); stop ends that again.
 */
final class VolcanoCommands {
    private static final int REACH = 20_000, MOST = 8;
    private static final Map<Stage, String> DOES = Map.of(Stage.QUIET, "quiet", Stage.SMOKE, "smokes", Stage.RUMBLING, "rumbles", Stage.ERUPTION, "ERUPTS",
            Stage.COOLING, "cools");

    private VolcanoCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var start = Commands.literal("start").executes(c -> start(c, Stage.SMOKE));
        for (Stage s : Stage.values()) if (s != Stage.QUIET) start.then(Commands.literal(s.name().toLowerCase(Locale.ROOT)).executes(c -> start(c, s)));
        start.then(Commands.literal("flow").executes(VolcanoCommands::flow));
        start.then(Commands.literal("mud").executes(VolcanoCommands::mud));
        start.then(Commands.literal("fountain").executes(VolcanoCommands::fountain));
        start.then(Commands.literal("top").executes(VolcanoCommands::top));
        start.then(Commands.literal("bombs").executes(c -> bombs(c, false)).then(Commands.literal("here").executes(c -> bombs(c, true))));
        return Commands.literal("volcano").executes(VolcanoCommands::list).then(start).then(Commands.literal("stop").executes(VolcanoCommands::stop));
    }

    private static List<Volcanism.State> near(CommandContext<CommandSourceStack> c) {
        Vec3 p = c.getSource().getPosition();
        List<Volcanism.State> all = Volcanism.list(c.getSource().getLevel(), p.x, p.z, REACH);
        if (all == null) c.getSource().sendFailure(Component.literal("Volcanoes erupt only in the overworld of an E-rrain world."));
        else if (all.isEmpty()) c.getSource().sendFailure(Component.literal("No volcano that can erupt within " + REACH + " blocks."));
        return all == null ? List.of() : all;
    }

    private static int say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        List<Volcanism.State> all = near(c);
        if (all.isEmpty()) return 0;
        double day = Volcanism.day(c.getSource().getLevel());
        StringBuilder s = new StringBuilder(String.format(Locale.ROOT, "Day %.2f. Volcanoes that can erupt within %d blocks: %d", day, REACH, all.size()));
        for (Volcanism.State v : all.subList(0, Math.min(MOST, all.size()))) {
            s.append(String.format(Locale.ROOT, "\n %s, %.0f blocks away: %s%s, %s, chamber %.0f%% full, %s", place(v), v.distance(), v.volcano().shield() ? "shield" : "steep",
                    v.volcano().sea() ? " in the sea" : "", v.activity() == Activity.ACTIVE ? "active" : "sleeping", 100 * v.full(), when(v, day)));
            String top = Volcanism.top(c.getSource().getLevel(), v);
            if (top != null) s.append(", ").append(top);
        }
        if (Lavas.about() != null) s.append('\n').append(Lavas.about());
        if (com.earthterrain.volcano.run.LostTops.about() != null) s.append('\n').append(com.earthterrain.volcano.run.LostTops.about());
        if (Bombs.about() != null) s.append('\n').append(Bombs.about());
        if (Flows.cost() != null) s.append('\n').append(Flows.cost());
        if (Mudflows.about() != null) s.append('\n').append(Mudflows.about());
        if (com.earthterrain.volcano.run.SignGround.about() != null) s.append('\n').append(com.earthterrain.volcano.run.SignGround.about());
        if (Buryings.about(c.getSource().getLevel()) != null) s.append('\n').append(Buryings.about(c.getSource().getLevel()));
        return say(c, s.toString()) * all.size();
    }

    private static String place(Volcanism.State v) {
        return String.format(Locale.ROOT, "%.0f %d %.0f", v.volcano().x(), v.y(), v.volcano().z());
    }

    private static String when(Volcanism.State v, double day) {
        Eruption e = v.eruption();
        if (e == null) return "eruptions are switched off";
        String by = v.started() ? " (started by command)" : "";
        return DOES.get(v.stage()) + by + switch (v.stage()) {
            case QUIET -> (v.restless() <= 0 ? "" : String.format(Locale.ROOT, ", but magma pushes up: %.0f%% of the way%s", 100 * v.restless(),
                    v.restless() < Restless.STEAMS ? " (small quakes)" : v.restless() < Restless.BLASTS ? " (quakes, steam)" : " (quakes, steam blasts, lake sinks)"))
                    + String.format(Locale.ROOT, "; smokes in %.1f days, erupts in %.1f", e.smoke() - day, e.start() - day);
            case SMOKE, RUMBLING -> String.format(Locale.ROOT, "; erupts in %.2f days", e.start() - day);
            case ERUPTION -> String.format(Locale.ROOT, "; ends in %.2f days", e.end() - day);
            case COOLING -> String.format(Locale.ROOT, "; cold in %.2f days", e.cold() - day);
        };
    }

    private static int start(CommandContext<CommandSourceStack> c, Stage from) {
        List<Volcanism.State> all = near(c);
        if (all.isEmpty()) return 0;
        ServerLevel level = c.getSource().getLevel();
        Volcanism.State v = all.get(0);
        Eruption e = Volcanism.start(level, v.volcano(), from);
        double day = Volcanism.day(level);
        return say(c, String.format(Locale.ROOT, "The volcano at %s (%.0f blocks away) %s now. In days from now: rumbling %.2f, eruption %.2f, end %.2f, cold %.2f. Lava runs from the eruption on (/tc volcano says where); steep ones may send a pyroclastic flow down.%s",
                place(v), v.distance(), DOES.get(from), e.rumbling() - day, e.start() - day, e.end() - day, e.cold() - day,
                v.distance() > Volcanism.REACH ? " Too far to see it from here: go within " + Volcanism.REACH + " blocks." : ""));
    }

    /** A pyroclastic flow from the nearest steep volcano (G4.1.1.13). */
    private static int flow(CommandContext<CommandSourceStack> c) {
        for (Volcanism.State v : near(c)) {
            if (Volcanism.flow(c.getSource().getLevel(), v.volcano())) return say(c, String.format(Locale.ROOT,
                    "A pyroclastic flow comes down from the volcano at %s (%.0f blocks away) as soon as its way is worked out, in some seconds.", place(v), v.distance()));
        }
        c.getSource().sendFailure(Component.literal("No steep volcano that can erupt within " + REACH + " blocks."));
        return 0;
    }

    /** The nearest steep volcano blows its top off, for good (G4.1.1.12). */
    private static int top(CommandContext<CommandSourceStack> c) {
        String why = "no volcano near by";
        for (Volcanism.State v : near(c)) {
            why = Volcanism.top(c.getSource().getLevel(), v.volcano());
            if (why == null) return say(c, String.format(Locale.ROOT,
                    "The volcano at %s (%.0f blocks away) blows its top off as soon as its new shape is worked out: first a cloud, 25 s later the mountain goes. This cannot be undone.", place(v), v.distance()));
        }
        c.getSource().sendFailure(Component.literal("No top is lost within " + REACH + " blocks: " + why + "."));
        return 0;
    }

    /** A mudflow out of the ash of the nearest pyroclastic flow, without rain. */
    private static int mud(CommandContext<CommandSourceStack> c) {
        if (near(c).isEmpty()) return 0;
        return say(c, Volcanism.mud(c.getSource().getLevel(), c.getSource().getPosition().x, c.getSource().getPosition().z));
    }

    /** Lava spouts from the nearest volcano (G4.1.1.14). */
    private static int fountain(CommandContext<CommandSourceStack> c) {
        List<Volcanism.State> all = near(c);
        if (all.isEmpty()) return 0;
        Volcanism.State v = all.get(0);
        if (Volcanism.fountain(c.getSource().getLevel(), v.volcano())) return say(c, String.format(Locale.ROOT, "Lava spouts from the volcano at %s (%.0f blocks away).", place(v), v.distance()));
        c.getSource().sendFailure(Component.literal("The crater at " + place(v) + " is under water."));
        return 0;
    }

    /** Twelve bombs from the nearest volcano, or one that comes down where the player stands (G4.1.1.10). */
    private static int bombs(CommandContext<CommandSourceStack> c, boolean here) {
        List<Volcanism.State> all = near(c);
        if (all.isEmpty()) return 0;
        Volcanism.State v = all.get(0);
        if (here && v.distance() > 2000) {
            c.getSource().sendFailure(Component.literal(String.format(Locale.ROOT, "Too far: bombs fly 2000 blocks at most, the volcano at %s is %.0f away.", place(v), v.distance())));
            return 0;
        }
        double time = Volcanism.bombs(c.getSource().getLevel(), v.volcano(), 12, here ? c.getSource().getPosition() : null);
        if (time >= 0) return say(c, String.format(Locale.ROOT, "The volcano at %s (%.0f blocks away) throws %s", place(v), v.distance(), here ? String.format(Locale.ROOT, "a bomb at this very place: %.0f s to get away.", time) : "12 bombs."));
        c.getSource().sendFailure(Component.literal("The crater at " + place(v) + " is under water."));
        return 0;
    }

    private static int stop(CommandContext<CommandSourceStack> c) {
        for (Volcanism.State v : near(c)) {
            if (v.started() && Volcanism.stop(c.getSource().getLevel(), v.volcano())) return say(c, "The volcano at " + place(v) + " goes on as if you had not started it.");
        }
        c.getSource().sendFailure(Component.literal("No eruption started by command within " + REACH + " blocks."));
        return 0;
    }
}
