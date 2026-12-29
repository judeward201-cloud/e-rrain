package com.earthterrain.hazard;

import com.earthterrain.EarthTerrain;
import com.earthterrain.hazard.core.BlizzardAhead;
import com.earthterrain.hazard.core.BlizzardRules;
import com.earthterrain.hazard.core.Hazard;
import com.earthterrain.weather.GameWeather;
import com.earthterrain.weather.SeasonalSurface;
import com.earthterrain.weather.core.SurfaceWeather;
import com.earthterrain.weather.core.WindExposure;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.network.PacketDistributor;

/** Blizzards in our overworld (G2.5.1.3): where the simulated wind drives simulated snow, near players only. Server thread. */
final class Blizzard {
    /** Blocks that keep a player warm; those that can be lit only while they are. */
    static final TagKey<Block> WARMING = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "warming"));
    private static final int LOOK = 20, TEST_REACH = 256, WARM_REACH = 4;
    /** Wind of a test blizzard, blocks a second at full strength. */
    private static final double TEST_WIND = 18;

    /** What one player goes through. {@code exposure}: share of the wind that reaches them. */
    private static final class Now {
        double power, coming, windX, windZ, exposure, chill;
        int warm;
        boolean fire;
    }

    private record Test(int x, int z, double power, long until) {}

    private final Map<UUID, Now> players = new HashMap<>();
    private Test test;
    long drifts, nanos, ticks;

    private boolean tested(double x, double z) {
        return test != null && Math.hypot(x - test.x, z - test.z) <= TEST_REACH;
    }

    /** How strong a blizzard blows over this place, 0 to 1, whatever shelters it. */
    double power(ServerLevel level, int x, int y, int z) {
        if (tested(x, z)) return test.power;
        SurfaceWeather.Snapshots w = GameWeather.over(level);
        return w == null ? 0 : BlizzardRules.power(w, x, y, z, level.getSeaLevel());
    }

    void test(ServerLevel level, BlockPos at, double power, int ticks) {
        test = power <= 0 ? null : new Test(at.getX(), at.getZ(), power, level.getGameTime() + ticks);
    }

    /** False when no test blizzard was running. */
    boolean stopTest() {
        boolean was = test != null;
        test = null;
        return was;
    }

    void tick(ServerLevel level) {
        long time = level.getGameTime();
        if (test != null && (time >= test.until || time < test.until - 72000)) test = null;
        boolean on = HazardConfig.on(Hazard.BLIZZARD);
        long t0 = System.nanoTime();
        if (level.getServer().getTickCount() % LOOK == 0) look(level, on);
        if (players.isEmpty()) return;
        for (ServerPlayer p : level.players()) {
            Now n = players.get(p.getUUID());
            if (n == null) continue;
            if (n.chill > 0) freeze(level, p, n);
            if (n.power > 0) drift(level, p.getBlockX(), p.getBlockZ(), n);
        }
        nanos += System.nanoTime() - t0;
        ticks++;
    }

    private void look(ServerLevel level, boolean on) {
        players.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
        for (ServerPlayer p : level.players()) {
            Now n = players.get(p.getUUID());
            double[] next = on ? weather(level, p) : new double[4];
            if (n == null) {
                if (next[0] <= 0 && next[1] <= 0) continue;
                players.put(p.getUUID(), n = new Now());
            }
            n.power = next[0];
            n.coming = next[1];
            n.windX = next[2];
            n.windZ = next[3];
            cold(level, p, n);
            PacketDistributor.sendToPlayer(p, new BlizzardSync((float) n.power, (float) n.coming, (float) n.windX, (float) n.windZ));
            if (n.power >= BlizzardAhead.WORTH || n.coming > 0) Hazards.warn(p, Hazard.BLIZZARD);
            if (n.power <= 0 && n.coming <= 0 && n.chill <= 0) players.remove(p.getUUID());
        }
    }

    /** Power here, what shows of one that is coming, and the wind. */
    private double[] weather(ServerLevel level, ServerPlayer p) {
        int x = p.getBlockX(), y = p.getBlockY(), z = p.getBlockZ();
        SurfaceWeather.Snapshots all = GameWeather.over(level);
        SurfaceWeather.Wind w = all == null ? null : all.windAt(x, y, z);
        double u = w == null ? 0 : w.u(), v = w == null ? 0 : w.v(), speed = Math.hypot(u, v);
        double dx = speed < 0.1 ? 1 : u / speed, dz = speed < 0.1 ? 0 : v / speed;
        if (tested(x, z)) return new double[] {test.power, 0, dx * TEST_WIND * (0.5 + 0.5 * test.power), dz * TEST_WIND * (0.5 + 0.5 * test.power)};
        // Under the ground nobody sees or hears it, and it cannot hurt them.
        if (level.getBrightness(LightLayer.SKY, p.blockPosition()) == 0 && y < level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 16) return new double[4];
        return new double[] {power(level, x, y, z), BlizzardWatch.signs(p.getUUID(), level.getGameTime()), u, v};
    }

    // ---- cold ----

    private void cold(ServerLevel level, ServerPlayer p, Now n) {
        if (n.power <= 0 && n.chill <= 0) return;
        n.exposure = 0;
        if (n.power > 0 && level.getBrightness(LightLayer.SKY, p.blockPosition()) > 0) {
            double speed = Math.max(0.1, Math.hypot(n.windX, n.windZ));
            n.exposure = BlizzardRules.exposure(new Ground(level), p.getX(), p.getY() + 1, p.getZ(), n.windX / speed, n.windZ / speed);
        }
        n.warm = 0;
        for (EquipmentSlot s : EquipmentSlot.values())
            if (s.isArmor() && p.getItemBySlot(s).is(ItemTags.FREEZE_IMMUNE_WEARABLES)) n.warm++;
        n.fire = fireNear(level, p.blockPosition());
        boolean spared = p.isCreative() || p.isSpectator() || !HazardConfig.blizzardCold();
        n.chill = spared ? 0 : BlizzardRules.chill(n.chill, n.power, n.exposure, n.warm, n.fire, LOOK / 20.0);
    }

    static boolean fireNear(ServerLevel level, BlockPos at) {
        for (BlockPos b : BlockPos.betweenClosed(at.offset(-WARM_REACH, -2, -WARM_REACH), at.offset(WARM_REACH, 2, WARM_REACH))) {
            BlockState s = level.getBlockState(b);
            if (s.is(WARMING) && s.getOptionalValue(BlockStateProperties.LIT).orElse(true)) return true;
        }
        return false;
    }

    /** The game's own frost on the edge of the screen and its slowness, kept one tick short of its own (faster) damage. */
    private static void freeze(ServerLevel level, ServerPlayer p, Now n) {
        int most = p.getTicksRequiredToFreeze() - 1;
        if (p.getTicksFrozen() < n.chill * most) p.setTicksFrozen((int) (n.chill * most));
        if (n.chill < 1 || level.getGameTime() % (BlizzardRules.HURT_EVERY * 20L) != 0) return;
        // As with hunger: on easy it stops at five hearts, on normal at half a heart.
        Difficulty d = level.getDifficulty();
        float least = d == Difficulty.HARD ? 0 : d == Difficulty.NORMAL ? 1 : 10;
        if (d != Difficulty.PEACEFUL && p.getHealth() > least) p.hurt(level.damageSources().freeze(), 1);
    }

    // ---- drifts ----

    /** Snow in the lee of walls, trees and houses: one layer more on a few columns a tick. It melts like all snow of the weather. */
    private void drift(ServerLevel level, int px, int pz, Now n) {
        double speed = Math.hypot(n.windX, n.windZ);
        if (speed < 1) return;
        RandomSource r = level.random;
        double tries = BlizzardRules.tries(n.power);
        SurfaceWeather.Snapshots weather = GameWeather.over(level);
        if (weather == null) return;
        int[] rise = new int[BlizzardRules.LEE];
        for (int k = (int) tries + (r.nextDouble() < tries % 1 ? 1 : 0); k > 0; k--) {
            int x = px + r.nextInt(2 * BlizzardRules.RADIUS + 1) - BlizzardRules.RADIUS, z = pz + r.nextInt(2 * BlizzardRules.RADIUS + 1) - BlizzardRules.RADIUS;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
            for (int d = 1; d <= rise.length; d++) {
                int ux = (int) Math.floor(x + 0.5 - n.windX / speed * d), uz = (int) Math.floor(z + 0.5 - n.windZ / speed * d);
                LevelChunk c = level.getChunkSource().getChunkNow(ux >> 4, uz >> 4);
                rise[d - 1] = c == null ? 0 : c.getHeight(Heightmap.Types.MOTION_BLOCKING, ux & 15, uz & 15) + 1 - y;
            }
            SurfaceWeather.Column w = weather.at(x, y - level.getSeaLevel(), z);
            if (w != null && SeasonalSurface.drift(level, chunk, new BlockPos(x, y, z), w, most -> BlizzardRules.drift(rise, most))) drifts++;
        }
    }

    /** The world as the wind meets it. */
    private record Ground(ServerLevel level) implements WindExposure.Ground {
        @Override
        public boolean solid(int x, int y, int z) {
            LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            return c != null && c.getBlockState(new BlockPos(x, y, z)).blocksMotion();
        }

        @Override
        public int top(int x, int z) {
            LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            return c == null ? Integer.MIN_VALUE / 2 : c.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
        }
    }

    /** For /tc hazard info. */
    String about(ServerLevel level, BlockPos at, UUID who) {
        String s = String.format("blizzard strength %.2f", power(level, at.getX(), at.getY(), at.getZ()));
        SurfaceWeather.Snapshots all = GameWeather.over(level);
        SurfaceWeather.Wind w = all == null ? null : all.windAt(at.getX(), at.getY(), at.getZ());
        SurfaceWeather.Column c = all == null ? null : all.at(at.getX(), at.getY() - level.getSeaLevel(), at.getZ());
        if (w != null && c != null) s += String.format(" (wind %.1f m/s, precipitation %.2f, %.1f °C)", Math.hypot(w.u(), w.v()), c.precip(), c.tempC());
        s += "; ahead: " + BlizzardWatch.about(who, level.getGameTime());
        Now n = who == null ? null : players.get(who);
        if (n != null) s += String.format("; %.0f%% of the wind reaches you, %d warm pieces, fire near: %s, cold %.0f%%", 100 * n.exposure, n.warm,
                n.fire ? "yes" : "no", 100 * n.chill);
        return s + String.format("; %d drift layers laid, %.0f µs a tick", drifts, ticks == 0 ? 0 : nanos / 1000.0 / ticks);
    }

    void clear() {
        players.clear();
        test = null;
    }
}
