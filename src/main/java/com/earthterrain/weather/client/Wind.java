package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.hazard.client.BlizzardClient;
import com.earthterrain.weather.WeatherSync;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.Gusts;
import com.earthterrain.weather.core.WindForce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The wind round the player as one sees it: {@link Gusts} on the simulated wind, and the leaves, sand and snow they carry over the ground. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class Wind {
    /** Blocks round the eye, and columns looked at in a tick. */
    private static final int REACH = 22, TRIES = 60;
    /** Wind in a gust (blocks/s) from which dry snow, leaves and sand are carried. */
    private static final double SNOW_FROM = 7, LEAF_FROM = 7, SAND_FROM = 10;

    private static final Gusts GUSTS = new Gusts();
    /** Blocks/s, eased: the server tells it only every two seconds. */
    private static double windX, windZ, rough;
    private static ClientLevel last;

    private Wind() {}

    public static Gusts gusts() {
        return GUSTS;
    }

    /** The wind at a place now as a share of the simulated one. */
    public static double gust(double x, double z, double partial) {
        return CloudConfig.windSeen() ? GUSTS.at(x, z, partial, rough) : 1;
    }

    static double windX() { return windX; }
    static double windZ() { return windZ; }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        WeatherSync s = ClientWeather.current();
        boolean fresh = level != last;
        last = level;
        if (level == null || s == null || mc.isPaused() || !level.tickRateManager().runsNormally()) return;
        double share = fresh ? 1 : 0.05, storm = BlizzardClient.power() > 0 ? 1 : 0;
        windX += share * ((storm > 0 ? BlizzardClient.windX() : 10 * s.windU()) - windX);
        windZ += share * ((storm > 0 ? BlizzardClient.windZ() : 10 * s.windV()) - windZ);
        rough += share * (Math.max(storm, WindForce.roughness(s.instability(), s.precip())) - rough);
        GUSTS.tick(windX, windZ);
        if (ClientWeather.live() && CloudConfig.windSeen()) ground(mc, level, s);
    }

    private static void ground(Minecraft mc, ClientLevel level, WeatherSync s) {
        double speed = Math.hypot(windX, windZ);
        ParticleStatus set = mc.options.particles().get();
        if (speed * 1.5 < Math.min(SNOW_FROM, LEAF_FROM) || set == ParticleStatus.MINIMAL) return;
        RandomSource r = level.random;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean dry = s.precip() < 0.02f, frost = s.tempC() < -1 || s.ptype() == AtmosphereGrid.SNOW && !dry;
        for (int k = set == ParticleStatus.ALL ? TRIES : TRIES / 2; k > 0; k--) {
            // Up the wind, so that most of it comes past the eye.
            double x = eye.x + (r.nextDouble() * 2 - 1) * REACH - windX * 0.5, z = eye.z + (r.nextDouble() * 2 - 1) * REACH - windZ * 0.5;
            double blows = speed * GUSTS.at(x, z, 1, rough);
            if (blows < SNOW_FROM) continue;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            if (Math.abs(top - eye.y) > 14) continue;
            BlockState on = level.getBlockState(at.set(x, top, z)), under = level.getBlockState(at.set(x, top - 1, z));
            if (on.is(Blocks.SNOW) || under.is(BlockTags.SNOW)) {
                if (!frost || r.nextFloat() > GUSTS.band(x, z) * Math.min(1, (blows - SNOW_FROM) / 6)) continue;
                double high = top + (on.is(Blocks.SNOW) ? on.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS) / 8.0 : 0);
                mc.particleEngine.add(new BlownParticle(level, x, high + 0.05 + 0.2 * r.nextFloat(), z, BlownParticle.Kind.SNOW, 0xF4F8FF));
            } else if (under.is(BlockTags.LEAVES)) {
                // The tree's own colour in this season; needles stay on.
                if (blows < LEAF_FROM || r.nextFloat() > 0.12 * Math.min(1, (blows - LEAF_FROM) / 8) || under.is(Blocks.SPRUCE_LEAVES)) continue;
                int colour = mc.getBlockColors().getColor(under, level, at, 0);
                if (colour == -1) colour = under.is(Blocks.CHERRY_LEAVES) ? 0xF3B5D0 : 0x6F8A3C;
                mc.particleEngine.add(new BlownParticle(level, x, top - 2 * r.nextFloat() + 0.1, z, BlownParticle.Kind.LEAF, colour));
            } else if (dry && blows > SAND_FROM && (under.is(BlockTags.SAND) || under.is(Blocks.DIRT) || under.is(Blocks.COARSE_DIRT) || under.is(Blocks.RED_SAND))) {
                if (r.nextFloat() > GUSTS.band(x, z) * Math.min(1, (blows - SAND_FROM) / 8)) continue;
                mc.particleEngine.add(new BlownParticle(level, x, top + 0.05 + 0.3 * r.nextFloat(), z, BlownParticle.Kind.SAND, under.getMapColor(level, at).col));
            }
        }
    }
}
