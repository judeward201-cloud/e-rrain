package com.earthterrain.weather;

import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.Fronts;
import com.earthterrain.weather.core.NearestRain;
import com.earthterrain.weather.core.JetStream;
import com.earthterrain.weather.core.Season;
import com.earthterrain.weather.core.WeatherGrids;
import com.earthterrain.weather.core.WeatherMapExport;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.io.File;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.TimeArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/** /tc weather, /tc map weather &lt;layer&gt;, /tc season set &lt;day|season&gt;. Merged into the /tc tree. */
public final class WeatherCommands {
    private WeatherCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        var set = Commands.literal("set").then(Commands.argument("day", DoubleArgumentType.doubleArg(0))
                .executes(c -> seasonSet(c, DoubleArgumentType.getDouble(c, "day"), null)));
        for (String season : Season.NAMES) set.then(Commands.literal(season).executes(c -> seasonSet(c, 0, season)));
        d.register(Commands.literal("tc").requires(s -> s.hasPermission(2))
                .then(Commands.literal("weather").executes(WeatherCommands::info)
                        .then(Commands.literal("forward").then(Commands.argument("hours", DoubleArgumentType.doubleArg(0, 240))
                                .executes(WeatherCommands::forward)))
                        .then(Commands.literal("wind")
                                .then(Commands.literal("off").executes(WeatherCommands::windOff))
                                .then(Commands.argument("speed", DoubleArgumentType.doubleArg(0, 60))
                                        .then(Commands.argument("toward", DoubleArgumentType.doubleArg(-360, 360)).executes(WeatherCommands::wind))))
                        .then(Commands.literal("storm").executes(WeatherCommands::storm)))
                .then(Commands.literal("map").then(Commands.literal("weather")
                        .then(Commands.argument("wlayer", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(WeatherMapExport.LAYERS, b))
                                .executes(c -> map(c, false))
                                .then(Commands.literal("background").executes(c -> map(c, true))))))
                .then(Commands.literal("season").then(set)));
        // The same tree as vanilla's: registering it again replaces what each node does and keeps its permission.
        var weather = Commands.literal("weather").requires(s -> s.hasPermission(2));
        for (WeatherGrids.Order o : WeatherGrids.Order.values()) {
            weather.then(Commands.literal(o.name().toLowerCase(java.util.Locale.ROOT)).executes(c -> order(c, o, -1))
                    .then(Commands.argument("duration", TimeArgument.time(1))
                            .executes(c -> order(c, o, IntegerArgumentType.getInteger(c, "duration")))));
        }
        d.register(weather);
    }

    /** /weather in our overworld changes the simulation around the player; elsewhere it is vanilla's. */
    private static int order(CommandContext<CommandSourceStack> ctx, WeatherGrids.Order order, int time) {
        CommandSourceStack src = ctx.getSource();
        if (!GameWeather.ours(src.getLevel())) return vanilla(src, order, time);
        WeatherManager m = manager(src);
        if (m == null) return 0;
        Vec3 at = place(src);
        if (at == null || !m.order(at.x, at.z, order, time, follows(src, at))) {
            src.sendFailure(Component.literal("No weather here, or it is updating; try again in a moment."));
            return 0;
        }
        String what = switch (order) {
            case CLEAR -> "The sky clears for about 8 km around you.";
            case RAIN -> "Rain clouds gather around you (snow where it is cold).";
            case THUNDER -> "A thunderstorm forms over you (with snow where it is cold).";
        };
        // The simulation runs on the world's clock: without it, or with the weather frozen, only the command itself changes something.
        String rule = WeatherManager.frozen(src.getLevel()) ? "doWeatherCycle"
                : !src.getLevel().getGameRules().getBoolean(GameRules.RULE_DAYLIGHT) ? "doDaylightCycle" : null;
        String length = String.format(java.util.Locale.ROOT, time % 1200 == 0 ? "%.0f min" : "%.1f min", time / 1200.0);
        String then = rule != null ? " It stays like that while " + rule + " is false" + (time > 0 ? "; the " + length + " count from when it is true again." : ".")
                : time > 0 ? " It stays like that for " + length + ", then the weather slowly goes its own way."
                : " From there the weather goes on by itself.";
        src.sendSuccess(() -> Component.literal(what + then), true);
        return 1;
    }

    /** What vanilla's WeatherCommand does: sets the timers that the other dimensions follow. */
    private static int vanilla(CommandSourceStack src, WeatherGrids.Order order, int time) {
        ServerLevel world = src.getServer().overworld();
        int t = time != -1 ? time : (switch (order) {
            case CLEAR -> ServerLevel.RAIN_DELAY;
            case RAIN -> ServerLevel.RAIN_DURATION;
            case THUNDER -> ServerLevel.THUNDER_DURATION;
        }).sample(world.getRandom());
        boolean clear = order == WeatherGrids.Order.CLEAR;
        world.setWeatherParameters(clear ? t : 0, clear ? 0 : t, !clear, order == WeatherGrids.Order.THUNDER);
        src.sendSuccess(() -> Component.translatable("commands.weather.set." + order.name().toLowerCase(java.util.Locale.ROOT)), true);
        return time;
    }

    private static WeatherManager manager(CommandSourceStack src) {
        WeatherManager m = WeatherManager.get();
        // With nobody in our overworld the weather stands still: a command starts it at its own place and keeps it going.
        var world = src.getServer().overworld();
        boolean alone = src.getEntity() == null && src.getLevel() == world && world.players().isEmpty() && GameWeather.ours(world);
        if (m != null && alone) m.watch(src.getPosition().x, src.getPosition().z);
        if (m != null && m.stepping()) {
            // Never wait for the worker on the server thread: a long recentre would freeze the tick.
            src.sendFailure(Component.literal("Weather is updating; try again in a moment."));
            return null;
        }
        if (m == null || !m.running()) {
            src.sendFailure(Component.literal(m != null && m.waitingSince != 0 ? "Weather is waiting for the terrain regions around the players to generate."
                    : alone ? "No players here: the weather now starts around this place and keeps going without them. Ask again in a few seconds."
                    : "Weather is not running yet (needs an E-rrain world and a player; first update after 2 s)."));
            return null;
        }
        return m;
    }

    /** Where the command is run; for the server console (at the world's spawn) the nearest player, or its own place without any. */
    private static Vec3 place(CommandSourceStack src) {
        Vec3 here = src.getPosition();
        if (src.getEntity() != null) return here;
        var p = nearest(src.getLevel(), here);
        return p != null ? p.position() : src.getLevel() == src.getServer().overworld() ? here : null;
    }

    /** The nearest player, spectators too (vanilla's own search leaves them out); null without any. */
    private static net.minecraft.server.level.ServerPlayer nearest(ServerLevel level, Vec3 at) {
        return level.players().stream().min(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(at))).orElse(null);
    }

    /** The player a held weather goes along with: the one it was asked for, unless the command names another place. */
    private static java.util.UUID follows(CommandSourceStack src, Vec3 at) {
        var p = src.getEntity() == null ? nearest(src.getLevel(), at) : src.getEntity();
        return p instanceof net.minecraft.server.level.ServerPlayer && p.position().distanceTo(at) < 16 ? p.getUUID() : null;
    }

    /** Added to the answers of commands that need the weather to move. */
    private static String frozenNote(CommandSourceStack src) {
        return WeatherManager.frozen(src.getLevel()) ? " But doWeatherCycle is false: the date changes, the weather itself stays as it is." : "";
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        WeatherManager m = manager(src);
        if (m == null) return 0;
        final Vec3 pos = place(src);
        if (pos == null) {
            src.sendFailure(Component.literal("No player to report the weather for; run it as a player or with a player online."));
            return 0;
        }
        String text = m.withGrid(pos.x, pos.z, g -> {
            int k = g.cellAt(pos.x, pos.z);
            if (k < 0) return "Outside the weather grid (it recentres on the next update).";
            double dir = (Math.toDegrees(Math.atan2(g.u[k], -g.v[k])) + 360) % 360;
            double year = g.settings.yearDays(), dayOfYear = ((g.day % year) + year) % year;
            double cx = g.originX + (k % g.n + 0.5) * g.cs, cz = g.originZ + (k / g.n + 0.5) * g.cs;
            // The lines after "grid cell" are the raw cell; instruments and the client blend the nearest cells.
            String blended = String.format("\n here (blended like instruments): air %.1f°C  pressure %.1f hPa  cloud %.0f%%  precip %.2f",
                    g.sampleAt(g.t, pos.x, pos.z), g.sampleAt(g.p, pos.x, pos.z), g.sampleAt(g.cover, pos.x, pos.z) * 100,
                    g.sampleAt(g.precip, pos.x, pos.z));
            return String.format(
                    "Weather @ %.0f,%.0f  day %.1f of %.0f (%s)%s\n grid cell centred at %.0f,%.0f (raw):\n air %.1f°C (climate %.1f, upper %.1f) humidity %.1f g/kg dew %.1f°C\n"
                            + " pressure %.1f hPa  wind %.0f m/s toward %.0f° (upper %.0f m/s) shear %.2f\n"
                            + " cloud cover %.0f%% water %.2f base Y %.0f top Y %.0f  instability %.1f\n"
                            + " precip %.2f %s  fog %.0f%%  snow %.0f cm  soil %.2f%s\n lows: %d  step %d µs",
                    pos.x, pos.z, dayOfYear, year, Season.name(g.day, year), blended, cx, cz, g.t[k], g.climateTempAt(k), g.tUp[k], g.q[k],
                    AtmosphereGrid.dewPoint(g.q[k]), g.p[k], Math.hypot(g.u[k], g.v[k]) * 10, dir,
                    Math.hypot(g.uUp[k], g.vUp[k]) * 10, g.shear[k], g.cover[k] * 100, g.cloud[k], g.cloudBase[k] + 63,
                    g.cloudTop[k] + 63, g.instab[k], g.precip[k], AtmosphereGrid.PRECIP_NAMES[g.ptype[k]], g.fog[k] * 100,
                    g.snow[k], g.soil[k], g.isWater(k) ? String.format("  sea %.1f°C", g.sst[k]) : "", g.activeLows().size(),
                    m.lastStepMicros);
        });
        String jet = m.withGrid(pos.x, pos.z, g -> {
            JetStream.Sample j = g.jetAt(pos.x, pos.z);
            if (j == null) return "";
            double jd = (Math.toDegrees(Math.atan2(j.u, -j.v)) + 360) % 360;
            return String.format("\n jet %.0f m/s toward %.0f°, core %.1f km toward the %s side (T %.2f, threshold %.2f)",
                    j.speed * 10, jd, Math.abs(j.distance) / 1000, j.distance > 0 ? "cold" : "warm", j.temp, j.threshold);
        });
        String atY = m.withGrid(pos.x, pos.z, g -> {
            float[] w = g.windAt(pos.x, pos.y, pos.z);
            double wd = (Math.toDegrees(Math.atan2(w[0], -w[1])) + 360) % 360;
            return String.format("\n wind at Y %.0f: %.0f m/s toward %.0f° (%.0f%% upper wind)", pos.y, Math.hypot(w[0], w[1]) * 10, wd,
                    AtmosphereGrid.upperShare(pos.y) * 100);
        });
        String front = m.withGrid(pos.x, pos.z, g -> {
            Fronts.Nearest n = Fronts.nearest(g.activeLows(), pos.x, pos.z, g.settings.spin());
            int k = g.cellAt(pos.x, pos.z);
            String fhere = k < 0 ? "" : String.format(" (here: lift %.1f, front temp %+.1f°C, squall %.2f)", g.fLift[k], g.fTemp[k], g.fSquall[k]);
            if (n == null) return "\n fronts: none" + fhere;
            double hs = Math.hypot(n.low().hu, n.low().hv);
            return String.format("\n nearest front: %s, %.1f km toward %.0f°; its low %.0f hPa deep, moving %.0f m/s toward %.0f°%s",
                    n.cold() ? "cold" : "warm", n.distance() / 1000, n.bearingDeg(), n.low().depth, hs * 10,
                    (Math.toDegrees(Math.atan2(n.low().hu, -n.low().hv)) + 360) % 360, fhere);
        });
        String rain = rain(m, pos);
        String wait = m.waitingSince == 0 ? "" : String.format("\n waiting %d s for terrain regions before following the players",
                (System.currentTimeMillis() - m.waitingSince) / 1000);
        String grids = (m.windFixed() ? "\n wind: fixed by /tc weather wind" : "") + m.held(pos.x, pos.z) + (WeatherManager.frozen(src.getLevel()) ? "\n frozen: doWeatherCycle is false" : "")
                + "\n grids: " + m.gridCount();
        var ahead = m.forecast(src.getServer().overworld(), pos.x, pos.y, pos.z);
        String forecast = ahead.isEmpty() ? "\n forecast: being made; ask again in a few seconds"
                : ahead.size() == 1 ? "\n forecast: " + ahead.get(0) : "\n forecast (" + m.forecastCost() + "):\n  " + String.join("\n  ", ahead);
        src.sendSuccess(() -> Component.literal(text + jet + atY + front + rain + grids + wait + forecast), false);
        return 1;
    }

    /** The nearest rain: on the active grid, else on the coarser and wider background grid. */
    private static String rain(WeatherManager m, Vec3 pos) {
        NearestRain near = m.withGrid(pos.x, pos.z, g -> NearestRain.find(g, pos.x, pos.z));
        NearestRain r = near != null ? near : m.withBackground(pos.x, pos.z, g -> NearestRain.find(g, pos.x, pos.z));
        if (r == null) return m.withBackground(pos.x, pos.z, g -> String.format("\n nearest rain: none on the %.0f km weather map", g.n * g.cs / 1000.0));
        String kind = AtmosphereGrid.PRECIP_NAMES[r.type()];
        if (r.here()) return String.format("\n nearest rain: here (%s %.2f)", kind, r.precip());
        return String.format("\n nearest rain: %s %.2f, %.1f km toward %.0f°%s", kind, r.precip(), r.distance() / 1000, r.bearingDeg(),
                near == null ? " (background grid)" : "");
    }

    private static int map(CommandContext<CommandSourceStack> ctx, boolean background) {
        CommandSourceStack src = ctx.getSource();
        WeatherManager m = manager(src);
        if (m == null) return 0;
        String layer = StringArgumentType.getString(ctx, "wlayer");
        if (!WeatherMapExport.LAYERS.contains(layer)) {
            src.sendFailure(Component.literal("Unknown layer. Layers: " + WeatherMapExport.LAYERS));
            return 0;
        }
        File dir = src.getServer().getWorldPath(LevelResource.ROOT).resolve("earth_terrain").resolve("maps").toFile();
        String[] about = new String[1];
        java.util.function.Function<AtmosphereGrid, String> export = g -> {
            File f = new File(dir, String.format("weather_%s%s_day%.2f.png", background ? "bg_" : "", layer, g.day));
            try {
                WeatherMapExport.write(g, layer, f);
                about[0] = WeatherMapExport.describe(g);
                return null;
            } catch (Exception e) {
                return e.toString();
            }
        };
        Vec3 here = place(src), pos = here != null ? here : src.getPosition();
        String err = background ? m.withBackground(pos.x, pos.z, export) : m.withGrid(pos.x, pos.z, export);
        if (err != null) {
            src.sendFailure(Component.literal("Export failed: " + err));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Wrote weather_" + (background ? "bg_" : "") + layer + "_*.png to " + dir.getAbsolutePath() + "\n " + about[0]), false);
        return 1;
    }

    private static int forward(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        WeatherManager m = manager(src);
        if (m == null) return 0;
        double hours = DoubleArgumentType.getDouble(ctx, "hours");
        // Only the weather jumps ahead (world time stays): the sim sub-steps through the gap on the next update.
        m.dayOffset += hours / 24;
        src.sendSuccess(() -> Component.literal(String.format("Weather moves %.1f hours ahead on the next update (world time unchanged).", hours) + frozenNote(src)), false);
        return 1;
    }

    private static int storm(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        WeatherManager m = manager(src);
        if (m == null) return 0;
        Vec3 at = place(src);
        if (at == null || !m.storm(at.x, at.z)) {
            src.sendFailure(Component.literal("No weather here, or it is updating; try again in a moment."));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("A deep tropical low forms nearby and passes beside you: thunderstorm towers and heavy rain, and a gale (15-20 m/s) from about 1-4 minutes on, for a few minutes. Run it again for more." + frozenNote(src)), true);
        return 1;
    }

    /** Test tool: the same wind everywhere, for ships, instruments and clouds. */
    private static int wind(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        WeatherManager m = manager(src);
        if (m == null) return 0;
        double speed = DoubleArgumentType.getDouble(ctx, "speed"), toward = (DoubleArgumentType.getDouble(ctx, "toward") + 360) % 360;
        if (!m.fixWind(speed, toward)) {
            src.sendFailure(Component.literal("No weather here, or it is updating; try again in a moment."));
            return 0;
        }
        src.sendSuccess(() -> Component.literal(String.format("Wind fixed at %.1f m/s toward %.0f° (0 = north, 90 = east) at every height, within 2 s, until /tc weather wind off or a restart. "
                + "Ships still feel gusts (config ship gusts).", speed, toward)), true);
        return 1;
    }

    private static int windOff(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        WeatherManager m = manager(src);
        if (m == null) return 0;
        boolean was = m.letWindGo();
        src.sendSuccess(() -> Component.literal(was ? "The wind is the simulation's own again." : "The wind was not fixed."), was);
        return 1;
    }

    /** Jumps to a day of the year, or with a season name to the middle of that season. */
    private static int seasonSet(CommandContext<CommandSourceStack> ctx, double day, String season) {
        CommandSourceStack src = ctx.getSource();
        WeatherManager m = manager(src);
        if (m == null) return 0;
        double now = m.day(src.getLevel());
        double year = m.yearDays(), want = season == null ? day : Season.middle(season, year);
        double cur = ((now % year) + year) % year;
        // Jump forward to the requested day of the year (the sim sub-steps through the gap).
        m.dayOffset += ((want - cur) % year + year) % year;
        src.sendSuccess(() -> Component.literal(String.format("Season day set to %.1f%s; the weather catches up over the next update.", want, season == null ? "" : " (middle of " + season + ")") + frozenNote(src)), false);
        return 1;
    }
}
