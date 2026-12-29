package com.earthterrain.hazard.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.WeatherSync;
import com.earthterrain.weather.client.ClientWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * One hailstone. It falls with the wind to the height of the ground, bounces once or twice and lies there for two seconds. Collisions use the height map only, so
 * hundreds of them cost little. Not a registered particle type: only {@link HailClient} makes them.
 */
final class HailParticle extends TextureSheetParticle {
    private static final double FALL = 0.85;
    private int bounces = 2;

    HailParticle(ClientLevel level, double x, double y, double z, float power) {
        super(level, x, y, z);
        WeatherSync w = ClientWeather.current();
        // The wind is in 10 m/s, the speed in blocks a tick; stones are heavy and drift less than rain.
        xd = w == null ? 0 : clamp(w.windU() * 0.25);
        zd = w == null ? 0 : clamp(w.windV() * 0.25);
        yd = -FALL * (0.85 + 0.3 * random.nextFloat());
        gravity = 0;
        hasPhysics = false;
        setSize(0.1f, 0.1f);
        quadSize = (0.05f + 0.07f * power) * (0.7f + 0.6f * random.nextFloat());
        lifetime = 80;
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        setSprite(atlas.getSprite(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "hailstone")));
    }

    private static double clamp(double v) {
        return Math.max(-0.4, Math.min(0.4, v));
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        if (onGround) return;
        if (bounces < 2) yd -= 0.06;
        double nx = x + xd, ny = y + yd, nz = z + zd;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(nx), (int) Math.floor(nz));
        if (ny <= ground) {
            if (ground - y > 0.5) { // blown into a wall
                remove();
                return;
            }
            if (!level.getFluidState(BlockPos.containing(nx, ground - 0.5, nz)).isEmpty()) {
                remove();
                return;
            }
            ny = ground + quadSize * 0.6;
            if (bounces-- > 0) {
                yd = (0.12 + 0.16 * random.nextFloat()) * (bounces + 1) / 2;
                xd = xd * 0.2 + (random.nextFloat() - 0.5) * 0.12;
                zd = zd * 0.2 + (random.nextFloat() - 0.5) * 0.12;
            } else {
                onGround = true;
                lifetime = age + 20 + random.nextInt(30);
            }
        }
        setPos(nx, ny, nz);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
    }
}
