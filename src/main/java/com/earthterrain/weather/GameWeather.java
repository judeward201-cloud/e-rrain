package com.earthterrain.weather;

import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.weather.core.PrecipKind;
import com.earthterrain.weather.core.SurfaceWeather;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player.BedSleepingProblem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;

/**
 * The simulated weather as the game's rules see it (G2.2.5). The mixins ask here: rain and thunder at a place in our
 * overworld come from the last finished step of the simulation; every other level keeps vanilla's answers. All answers
 * read one immutable copy through a volatile field, so any thread may ask (C2ME), and nothing here waits.
 */
public final class GameWeather {
    private GameWeather() {}

    /** Our overworld, the weather over it, and whether it rains/thunders over any player there. */
    private record Live(ServerLevel level, SurfaceWeather.Snapshots weather, boolean rain, boolean thunder) {}

    private static volatile Live live;

    /** Rain at a place as the client sees it; null = not our weather. Set by the client only. */
    public interface ClientRain {
        @Nullable Boolean at(Level level, BlockPos pos);
    }

    public static volatile ClientRain client;

    public static void register(IEventBus bus) {
        bus.addListener(GameWeather::canSleep);
        bus.addListener(GameWeather::keepSleeping);
    }

    /** True for an overworld with our terrain: there vanilla's rain and thunder are off, also before our weather starts. */
    public static boolean ours(Level level) {
        Live l = live;
        if (l != null && l.level == level) return true;
        return level instanceof ServerLevel s && s.dimension() == Level.OVERWORLD
                && s.getChunkSource().getGenerator() instanceof TerrainChunkGenerator;
    }

    /** Every tick on the server thread: {@code weather} is the copy of the last finished step, null before the first. */
    static void update(ServerLevel level, @Nullable SurfaceWeather.Snapshots weather) {
        if (weather == null) {
            live = null;
            return;
        }
        boolean rain = false, thunder = false;
        for (ServerPlayer p : level.players()) {
            BlockPos at = p.blockPosition();
            rain |= weather.kindAt(at.getX(), 0, at.getZ()) != PrecipKind.NONE;
            thunder |= weather.thunderAt(at.getX(), at.getZ());
        }
        Live l = live;
        if (l == null || l.level != level || l.weather != weather || l.rain != rain || l.thunder != thunder) live = new Live(level, weather, rain, thunder);
    }

    static void clear() {
        live = null;
    }

    /** Level.isRaining without a place: rain or snow over any player; null = ask vanilla. */
    @Nullable
    public static Boolean raining(Level level) {
        Live l = live;
        return l != null && l.level == level ? (Boolean) l.rain : null;
    }

    /** Level.isThundering without a place: a thunderstorm over any player; null = ask vanilla. */
    @Nullable
    public static Boolean thundering(Level level) {
        Live l = live;
        return l != null && l.level == level ? (Boolean) l.thunder : null;
    }

    /** Level.isRainingAt: rain (not snow) falls on this block; null = ask vanilla. */
    @Nullable
    public static Boolean rainingAt(Level level, BlockPos pos) {
        Live l = live;
        Boolean rain = null;
        if (l != null && l.level == level) rain = kind(l, pos) == PrecipKind.RAIN;
        else if (level.isClientSide && client != null) rain = client.at(level, pos);
        if (rain == null || !rain) return rain;
        return level.canSeeSky(pos) && level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).getY() <= pos.getY();
    }

    private static int kind(Live l, BlockPos pos) {
        return l.weather.kindAt(pos.getX(), pos.getY() - l.level.getSeaLevel(), pos.getZ());
    }

    /** Whether rain or snow falls over this place; {@code vanilla} in other levels. */
    public static boolean fallsAt(ServerLevel level, BlockPos pos, boolean vanilla) {
        Live l = live;
        return l != null && l.level == level ? kind(l, pos) != PrecipKind.NONE : vanilla;
    }

    /** Whether a thunderstorm stands over this place; {@code vanilla} in other levels. */
    public static boolean thunderAt(ServerLevel level, BlockPos pos, boolean vanilla) {
        Live l = live;
        return l != null && l.level == level ? l.weather.thunderAt(pos.getX(), pos.getZ()) : vanilla;
    }

    /** The storm over this place for the hazards (G2.5.1), null without one or outside our overworld. */
    @Nullable
    public static SurfaceWeather.Storm stormAt(ServerLevel level, int x, int z) {
        Live l = live;
        return l != null && l.level == level ? l.weather.stormAt(x, z) : null;
    }

    /** The storm over this place if hail falls from it here: below the cloud's top, and not as snow; else null. */
    @Nullable
    public static SurfaceWeather.Storm hailAt(ServerLevel level, BlockPos pos) {
        Live l = live;
        SurfaceWeather.Storm s = l != null && l.level == level ? l.weather.stormAt(pos.getX(), pos.getZ()) : null;
        return s != null && s.hail() && kind(l, pos) == PrecipKind.RAIN ? s : null;
    }

    /** The weather of the last finished step for the hazards (G2.5.1), null outside our overworld or before the first. */
    @Nullable
    public static SurfaceWeather.Snapshots over(ServerLevel level) {
        Live l = live;
        return l != null && l.level == level ? l.weather : null;
    }

    /** How dark the sky is over this place (0-11, vanilla's skyDarken): a local thunderstorm darkens it as vanilla's would. */
    public static int skyDarken(Level level, BlockPos pos, int vanilla) {
        return level instanceof ServerLevel s && thunderAt(s, pos, false) ? stormDarken(level, vanilla) : vanilla;
    }

    /** The darkest sky over any player, for rules that ask once before they look at each player. */
    public static int darkestSky(ServerLevel level, int vanilla) {
        Live l = live;
        return l != null && l.level == level && l.thunder ? stormDarken(level, vanilla) : vanilla;
    }

    private static int stormDarken(Level level, int vanilla) {
        return Math.max(vanilla, SurfaceWeather.stormDarken(level.getTimeOfDay(1)));
    }

    /** What falls into a cauldron here: rain or snow by the simulated temperature; null = by the biome, as in vanilla. */
    @Nullable
    public static Biome.Precipitation precipitationAt(ServerLevel level, BlockPos pos) {
        Live l = live;
        if (l == null || l.level != level) return null;
        return switch (kind(l, pos)) {
            case PrecipKind.RAIN -> Biome.Precipitation.RAIN;
            case PrecipKind.SNOW -> Biome.Precipitation.SNOW;
            default -> Biome.Precipitation.NONE;
        };
    }

    /** True where {@link SeasonalSurface} lays the snow and ice, so vanilla's biome rule must not add its own. */
    public static boolean laysSnow(ServerLevel level) {
        return WeatherConfig.seasonalSnow() && ours(level);
    }

    // ---- sleeping ----

    /** By day a player can sleep while a thunderstorm stands over them. */
    private static void canSleep(CanPlayerSleepEvent e) {
        if (e.getProblem() != BedSleepingProblem.NOT_POSSIBLE_NOW) return;
        ServerPlayer p = e.getEntity();
        if (!thunderAt(p.serverLevel(), e.getPos(), false)) return;
        // Vanilla stops at "not now", before it looks for monsters (ServerPlayer.startSleepInBed).
        boolean safe = p.isCreative() || p.level().getEntitiesOfClass(Monster.class,
                AABB.ofSize(Vec3.atBottomCenterOf(e.getPos()), 16, 10, 16), m -> m.isPreventingPlayerRest(p)).isEmpty();
        e.setProblem(safe ? null : BedSleepingProblem.NOT_SAFE);
    }

    private static void keepSleeping(CanContinueSleepingEvent e) {
        if (e.getProblem() == BedSleepingProblem.NOT_POSSIBLE_NOW && e.getEntity().level() instanceof ServerLevel level
                && thunderAt(level, e.getEntity().blockPosition(), false)) e.setContinueSleeping(true);
    }
}
