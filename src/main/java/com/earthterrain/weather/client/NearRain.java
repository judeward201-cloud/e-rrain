package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.WeatherSync;
import com.earthterrain.weather.core.RainStreaks;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/** Rain close by: its streaks, rings on water, drops that spring off edges and run down hard walls. {@link SimPrecipRenderer} asks it. */
final class NearRain {
    private static final ResourceLocation STREAKS = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "dynamic/rain_streaks");
    private static final int REACH = 10;
    private static boolean made;

    private NearRain() {}

    static boolean on() {
        return CloudConfig.nearRain();
    }

    /** The streaks' texture. */
    static ResourceLocation streaks() {
        if (!made) {
            made = true;
            NativeImage image = new NativeImage(RainStreaks.WIDTH, RainStreaks.HEIGHT, false);
            int[] p = RainStreaks.picture();
            for (int i = 0; i < p.length; i++) image.setPixelRGBA(i % RainStreaks.WIDTH, i / RainStreaks.WIDTH, p[i]);
            DynamicTexture texture = new DynamicTexture(image);
            Minecraft.getInstance().getTextureManager().register(STREAKS, texture);
            texture.setFilter(true, false); // soft, not in squares
        }
        return STREAKS;
    }

    /** A drop hits the water at (x, y, z). True: a ring is drawn, no splash is needed. */
    static boolean ring(ClientLevel level, BlockPos at, FluidState fluid, double x, double y, double z, RandomSource rnd) {
        if (!fluid.is(FluidTags.WATER) || y > at.getY() + fluid.getHeight(level, at) + 1e-4 || rnd.nextInt(10) < 4) return false;
        Vec3 flow = fluid.getFlow(level, at);
        Minecraft.getInstance().particleEngine.add(RainMark.ring(level, x, y + 0.012, z, flow.x, flow.z));
        return true;
    }

    /** A drop hits the block {@code at}, whose top is at {@code y}: where it ends in a step, water also springs off and falls from its edge. */
    static void edge(ClientLevel level, BlockPos at, double y, RandomSource rnd) {
        Direction to = Direction.from2DDataValue(rnd.nextInt(4));
        int beside = level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX() + to.getStepX(), at.getZ() + to.getStepZ());
        if (beside > at.getY()) return;
        double along = rnd.nextDouble();
        double x = at.getX() + (to.getStepX() == 0 ? along : 0.5 + 0.47 * to.getStepX()), z = at.getZ() + (to.getStepZ() == 0 ? along : 0.5 + 0.47 * to.getStepZ());
        level.addParticle(ParticleTypes.RAIN, x, y, z, 0, 0, 0);
        if (beside < at.getY() && rnd.nextInt(4) == 0 && wet(level, at, to))
            level.addParticle(ParticleTypes.FALLING_WATER, x + 0.06 * to.getStepX(), y - 0.06, z + 0.06 * to.getStepZ(), 0, 0, 0);
    }

    /** Tries {@code n} places round the eye for a drop on a wall. */
    static void walls(ClientLevel level, WeatherSync s, BlockPos eye, int n, RandomSource rnd) {
        for (int k = 0; k < n; k++) {
            int x = eye.getX() + rnd.nextInt(2 * REACH + 1) - REACH, z = eye.getZ() + rnd.nextInt(2 * REACH + 1) - REACH;
            Direction to = Direction.from2DDataValue(rnd.nextInt(4));
            // Over the ground here the sky is open, so rain reaches the wall beside it.
            int low = Math.max(eye.getY() - 6, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z));
            int high = Math.min(eye.getY() + 9, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x + to.getStepX(), z + to.getStepZ()));
            if (high <= low || rnd.nextFloat() > RainStreaks.wall(10 * (s.windU() * to.getStepX() + s.windV() * to.getStepZ()))) continue;
            double y = low + rnd.nextDouble() * (high - low), along = rnd.nextDouble();
            if (SimPrecipRenderer.kind(s, x, low, z, eye.getY()) != com.earthterrain.weather.core.PrecipKind.RAIN) continue;
            if (!wet(level, BlockPos.containing(x + to.getStepX(), y, z + to.getStepZ()), to.getOpposite())) continue;
            double off = 0.5 - 0.012;
            Minecraft.getInstance().particleEngine.add(RainMark.drop(level, x + (to.getStepX() == 0 ? along : 0.5 + off * to.getStepX()), y,
                    z + (to.getStepZ() == 0 ? along : 0.5 + off * to.getStepZ()), to));
        }
    }

    /** Whether drops are seen on this side of the block: a whole face of stone, metal, wood or glass; earth and leaves soak them up. */
    static boolean wet(ClientLevel level, BlockPos at, Direction side) {
        BlockState b = level.getBlockState(at);
        return (b.is(BlockTags.MINEABLE_WITH_PICKAXE) || b.is(BlockTags.IMPERMEABLE) || b.is(BlockTags.PLANKS) || b.is(BlockTags.LOGS)) && b.isFaceSturdy(level, at, side);
    }
}
