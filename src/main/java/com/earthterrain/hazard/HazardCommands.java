package com.earthterrain.hazard;

import com.earthterrain.hazard.core.Hazard;
import com.earthterrain.hazard.core.StormPower;
import com.earthterrain.hazard.core.Strikes;
import com.earthterrain.weather.GameWeather;
import com.earthterrain.weather.core.SurfaceWeather;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * For testing: /tc hazard info, lightning (a strike near here, needs a thunderstorm), hail &lt;strength 0-1&gt; [seconds] (hail within 128 blocks without a storm),
 * blizzard &lt;strength&gt; [seconds] and blizzard stop (within 256 blocks, whatever the weather is).
 */
public final class HazardCommands {
    private HazardCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("hazard")
                .then(Commands.literal("info").executes(HazardCommands::info))
                .then(Commands.literal("lightning").executes(HazardCommands::lightning))
                .then(Commands.literal("hail").then(Commands.argument("strength", DoubleArgumentType.doubleArg(0, 1)).executes(c -> hail(c, 60))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600)).executes(c -> hail(c, IntegerArgumentType.getInteger(c, "seconds"))))))
                .then(Commands.literal("blizzard").then(Commands.literal("stop").executes(HazardCommands::stopBlizzard))
                        .then(Commands.argument("strength", DoubleArgumentType.doubleArg(0.05, 1)).executes(c -> blizzard(c, 120))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600)).executes(c -> blizzard(c, IntegerArgumentType.getInteger(c, "seconds"))))));
    }

    private static int info(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        if (!GameWeather.ours(level)) return no(c, "Hazards run only in an E-rrain overworld.");
        BlockPos p = BlockPos.containing(c.getSource().getPosition());
        SurfaceWeather.Storm s = GameWeather.stormAt(level, p.getX(), p.getZ());
        Hail h = Hazards.HAIL;
        double l = s != null && SurfaceWeather.thunders(s.instability(), s.precip()) ? StormPower.lightning(s.instability(), s.precip()) : -1;
        return say(c, (s == null ? "No storm here." : String.format("Storm here: instability %.1f, precipitation %.2f.", s.instability(), s.precip()))
                + (l < 0 ? " No lightning" : String.format(" Lightning: strength %.2f, %.1f x the game's usual chance", l, Strikes.rate(l)))
                + String.format("; hail strength %.2f.", h.power(level, p.getX(), p.getY(), p.getZ()))
                + String.format("%nSince the start: %d strikes, %d crops, leaves and glass hit by hail, hail costs %.0f µs a tick while it falls.", Lightning.count(), h.hits,
                h.ticks == 0 ? 0 : h.nanos / 1000.0 / h.ticks)
                + "\nHere: " + Hazards.BLIZZARD.about(level, p, c.getSource().getEntity() == null ? null : c.getSource().getEntity().getUUID())
                + String.format("%nSettings: blizzards %s, their cold %s, lightning %s, hail %s, warnings %s, damage to builds %s.", HazardConfig.blizzards(), on(HazardConfig.blizzardCold()),
                on(HazardConfig.on(Hazard.LIGHTNING)), on(HazardConfig.on(Hazard.HAIL)), on(HazardConfig.warnings()), on(HazardConfig.damageBuilds())));
    }

    private static String on(boolean b) {
        return b ? "on" : "off";
    }

    private static int lightning(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        return Lightning.force(level, BlockPos.containing(c.getSource().getPosition())) ? say(c, "Lightning strikes a high place within about 40 blocks, if rain falls there.")
                : no(c, "No thunderstorm here (/weather thunder), or lightning is off.");
    }

    private static int hail(CommandContext<CommandSourceStack> c, int seconds) {
        ServerLevel level = c.getSource().getLevel();
        if (!GameWeather.ours(level)) return no(c, "Hazards run only in an E-rrain overworld.");
        if (!HazardConfig.on(Hazard.HAIL)) return no(c, "Hail is off in the settings.");
        double power = DoubleArgumentType.getDouble(c, "strength");
        Hazards.HAIL.test(level, BlockPos.containing(c.getSource().getPosition()), power, seconds * 20);
        return say(c, power <= 0 ? "The test hail stops." : String.format("Hail of strength %.2f falls within 128 blocks for %d seconds.", power, seconds));
    }

    private static int blizzard(CommandContext<CommandSourceStack> c, int seconds) {
        ServerLevel level = c.getSource().getLevel();
        if (!GameWeather.ours(level)) return no(c, "Hazards run only in an E-rrain overworld.");
        if (!HazardConfig.on(Hazard.BLIZZARD)) return no(c, "Blizzards are off in the settings.");
        double power = DoubleArgumentType.getDouble(c, "strength");
        Hazards.BLIZZARD.test(level, BlockPos.containing(c.getSource().getPosition()), power, seconds * 20);
        return say(c, String.format("A blizzard of strength %.2f blows within 256 blocks for %d seconds. Snow drifts only where it freezes. /tc hazard blizzard stop ends it.", power, seconds));
    }

    private static int stopBlizzard(CommandContext<CommandSourceStack> c) {
        return Hazards.BLIZZARD.stopTest() ? say(c, "The blizzard dies down.") : no(c, "No blizzard from a command here; /weather clear ends one of the weather.");
    }

    private static int say(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int no(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendFailure(Component.literal(text));
        return 0;
    }
}
