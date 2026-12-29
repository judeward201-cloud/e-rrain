package com.earthterrain.debug;

import com.earthterrain.quake.core.Quake;
import com.earthterrain.quake.core.QuakeRate;
import com.earthterrain.quake.core.Quakes;
import com.earthterrain.quake.core.Shaking;
import com.earthterrain.quake.run.QuakeConfig;
import com.earthterrain.quake.run.Quaking;
import com.earthterrain.volcano.run.Volcanism;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * /tc quake: the quakes felt here in the last days, and the next one (G4.2.2); info: how loaded the faults around are (G4.2.3). /tc quake start [magnitude] [distance] makes one that many blocks
 * north of here; stop leaves out its aftershocks.
 */
final class QuakeCommands {
    private static final int BACK = 30, AHEAD = 32, MOST = 8;

    private QuakeCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("quake").executes(QuakeCommands::list).then(Commands.literal("info").executes(QuakeCommands::info))
                .then(Commands.literal("start").executes(c -> start(c, 4.5, 1000))
                        .then(Commands.argument("magnitude", DoubleArgumentType.doubleArg(2.8, 7.2)).executes(c -> start(c, DoubleArgumentType.getDouble(c, "magnitude"), 1000))
                                .then(Commands.argument("distance", IntegerArgumentType.integer(0, 30_000))
                                        .executes(c -> start(c, DoubleArgumentType.getDouble(c, "magnitude"), IntegerArgumentType.getInteger(c, "distance"))))))
                .then(Commands.literal("stop").executes(c -> say(c, Quaking.stop(c.getSource().getLevel()) + " aftershocks will not come.")));
    }

    private static int say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int nowhere(CommandContext<CommandSourceStack> c) {
        c.getSource().sendFailure(Component.literal("The ground shakes only in the overworld of an E-rrain world."));
        return 0;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        Vec3 p = c.getSource().getPosition();
        double day = Volcanism.day(level);
        List<Quake> past = Quaking.list(level, Math.max(0, day - BACK), day, p.x, p.z);
        if (past == null) return nowhere(c);
        QuakeRate rate = QuakeConfig.howOften();
        StringBuilder s = new StringBuilder(String.format(Locale.ROOT, "Day %.2f, quakes %s. Felt here in the last %d days: %d", day, rate, BACK, past.size()));
        for (int k = past.size() - 1; k >= Math.max(0, past.size() - MOST); k--) s.append("\n ").append(line(level, past.get(k), p, day));
        List<Quake> next = Quaking.list(level, day, day + AHEAD, p.x, p.z);
        s.append(next.isEmpty() ? "\nNone to come in " + AHEAD + " days." : "\nNext: " + line(level, next.get(0), p, day));
        return say(c, s.toString());
    }

    /** How loaded the faults around are: those that would shake this place most, and the next one to break. */
    private static int info(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        Vec3 p = c.getSource().getPosition();
        double day = Volcanism.day(level);
        if (Quaking.list(level, day, day, p.x, p.z) == null) return nowhere(c);
        Quakes quakes = Quaking.of(level);
        if (quakes == null) return say(c, "Earthquakes are set to NEVER: no fault loads up.");
        List<Quakes.Load> all = quakes.loads(day, p.x, p.z, Shaking.FELT);
        if (all.isEmpty()) return say(c, "No rock around here holds enough to be felt.");
        StringBuilder s = new StringBuilder(String.format(Locale.ROOT, "Day %.2f. %d spots around would be felt here if they broke. The strongest:", day, all.size()));
        for (Quakes.Load l : all.subList(0, Math.min(4, all.size()))) s.append("\n ").append(load(l, day));
        Quakes.Load next = all.stream().min(java.util.Comparator.comparingDouble(l -> l.quake().day())).get();
        return say(c, s.append("\nNext to break: ").append(load(next, day)).toString());
    }

    private static String load(Quakes.Load l, double day) {
        Quake q = l.quake();
        return String.format(Locale.ROOT, "%s at %.0f %.0f: %.0f%% loaded, magnitude %.1f, strength %.1f here, breaks in %.1f days unless another quake changes it",
                DOES.get(q.cause()), q.x(), q.z(), 100 * l.full(), q.magnitude(), l.strength(), q.day() - day);
    }

    private static final java.util.Map<Quake.Cause, String> DOES = java.util.Map.of(Quake.Cause.DIVE, "One plate dives", Quake.Cause.FOLD, "Plates fold up",
            Quake.Cause.SLIDE, "Plates slide past", Quake.Cause.RIFT, "Plates part", Quake.Cause.INSIDE, "Weak spot in the plate", Quake.Cause.VOLCANO, "Volcano");

    private static String line(ServerLevel level, Quake q, Vec3 p, double day) {
        double d = q.day() - day;
        return String.format(Locale.ROOT, "%s %.2f days%s: magnitude %.1f%s at %.0f %.0f, %.0f blocks away, strength %.1f here", d > 0 ? "in" : "", Math.abs(d), d > 0 ? "" : " ago",
                q.magnitude(), q.aftershock() ? " (aftershock)" : "", q.x(), q.z(), q.distance(p.x, p.z), Quaking.strength(level, q, p.x, p.z)).trim();
    }

    private static int start(CommandContext<CommandSourceStack> c, double magnitude, int distance) {
        ServerLevel level = c.getSource().getLevel();
        Vec3 p = c.getSource().getPosition();
        List<Quake> made = Quaking.start(level, p.x, p.z - distance, magnitude);
        if (made == null) return nowhere(c);
        Quake q = made.get(0);
        double strength = Quaking.strength(level, q, p.x, p.z);
        return say(c, String.format(Locale.ROOT, "Quake of magnitude %.1f, %d blocks north: strength %.1f here%s. Rumble in %.1f s, shaking in %.1f s. Aftershocks in the next 8 days: %d.",
                magnitude, distance, strength, strength < Shaking.FELT ? " (too weak to feel)" : "", Shaking.rumbleAfter(q, p.x, p.z), Shaking.shakeAfter(q, p.x, p.z), made.size() - 1));
    }
}
