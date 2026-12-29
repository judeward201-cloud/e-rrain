package com.earthterrain.weather.client;

import com.earthterrain.hazard.client.HailClient;
import com.earthterrain.weather.WeatherSync;
import com.earthterrain.weather.core.PrecipKind;
import com.earthterrain.weather.core.PrecipLook;
import com.earthterrain.weather.core.RainStreaks;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * Vanilla's rain/snow drawing and splash ticking (LevelRenderer.renderSnowAndRain / tickRain, 1.21.1) with one change:
 * each column's rain or snow comes from the simulated weather ({@link PrecipKind}), not the biome, so dry biomes rain
 * and cold summits snow when the weather says so (G2.3.2).
 */
final class SimPrecipRenderer {
    private static final ResourceLocation RAIN = ResourceLocation.withDefaultNamespace("textures/environment/rain.png");
    private static final ResourceLocation SNOW = ResourceLocation.withDefaultNamespace("textures/environment/snow.png");
    private static final float[] SIZE_X = new float[1024], SIZE_Z = new float[1024];
    private static int rainSoundTime;

    static {
        for (int i = 0; i < 32; i++) {
            for (int j = 0; j < 32; j++) {
                float f = j - 16, f1 = i - 16, f2 = Mth.sqrt(f * f + f1 * f1);
                SIZE_X[i << 5 | j] = -f1 / f2;
                SIZE_Z[i << 5 | j] = f / f2;
            }
        }
    }

    private SimPrecipRenderer() {}

    static int kind(WeatherSync s, int x, int groundY, int z, double playerY) {
        return PrecipKind.at(s.ptype(), s.tempC(), groundY - playerY, PrecipKind.column(x, z));
    }

    static void render(ClientLevel level, WeatherSync s, int ticks, float partialTick, LightTexture lightTexture,
                       double camX, double camY, double camZ) {
        float f = level.getRainLevel(partialTick) * (1 - CloudLayer.aboveDeck());
        if (f <= 0.01f) return;
        // G2.3.1.3: slanted with the wind, heavier, darker and faster in storms.
        float storm = ClientWeather.storm();
        float shade = PrecipLook.shade(storm), speed = PrecipLook.speed(storm);
        float ra = PrecipLook.alpha(1, s.precip(), storm) * HailClient.rainShare(); // rain: heavier with the rate and storm
        float[] g = storm > 0.02f ? ClientWeather.grey(partialTick) : null;
        float cr = shade, cg = shade, cb = shade;
        if (g != null) { float t = 0.5f * storm; cr = cr * (1 - t) + g[0] * 1.4f * t; cg = cg * (1 - t) + g[1] * 1.4f * t; cb = cb * (1 - t) + g[2] * 1.5f * t; }
        boolean near = NearRain.on();
        float[] sheet = new float[20];
        if (near && g != null) {
            float[] c = RainStreaks.tint(g, storm);
            cr = c[0]; cg = c[1]; cb = c[2];
        } else if (near) cr = cg = cb = 1;
        lightTexture.turnOnLightLayer();
        int i = Mth.floor(camX), j = Mth.floor(camY), k = Mth.floor(camZ);
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buf = null;
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        int l = Minecraft.useFancyGraphics() ? (storm > 0.3f ? 13 : 10) : 5;
        RenderSystem.depthMask(Minecraft.useShaderTransparency());
        int mode = -1;
        float f1 = ticks + partialTick;
        RenderSystem.setShader(GameRenderer::getParticleShader);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int j1 = k - l; j1 <= k + l; j1++) {
            for (int k1 = i - l; k1 <= i + l; k1++) {
                int l1 = (j1 - k + 16) * 32 + k1 - i + 16;
                double d0 = SIZE_X[l1] * 0.5, d1 = SIZE_Z[l1] * 0.5;
                int i2 = level.getHeight(Heightmap.Types.MOTION_BLOCKING, k1, j1);
                int j2 = Math.max(j - l, i2), k2 = Math.max(j + l, i2), l2 = Math.max(i2, j);
                if (j2 == k2) continue;
                int kind = kind(s, k1, i2, j1, camY);
                if (kind == PrecipKind.NONE) continue;
                // The lean of each column: gusts go through the rain in waves.
                double gust = Wind.gust(k1, j1, partialTick) / 10;
                double[] rs = PrecipLook.slant(Wind.windX() * gust, Wind.windZ() * gust, false);
                double[] ss = PrecipLook.slant(Wind.windX() * gust, Wind.windZ() * gust, true);
                RandomSource rnd = RandomSource.create((long) (k1 * k1 * 3121 + k1 * 45238971 ^ j1 * j1 * 418711 + j1 * 13761));
                pos.set(k1, l2, j1);
                int light = LevelRenderer.getLightColor(level, pos);
                if (kind == PrecipKind.RAIN) {
                    if (mode != 0) {
                        if (mode >= 0) BufferUploader.drawWithShader(buf.buildOrThrow());
                        mode = 0;
                        RenderSystem.setShaderTexture(0, near ? NearRain.streaks() : RAIN);
                        buf = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
                    }
                    int i3 = ticks & 131071;
                    int j3 = k1 * k1 * 3121 + k1 * 45238971 + j1 * j1 * 418711 + j1 * 13761 & 0xFF;
                    float f2 = (3.0F + rnd.nextFloat()) * speed;
                    float f4 = (-((i3 + j3) + partialTick) / 32.0F * f2) % 32.0F;
                    double d2 = k1 + 0.5 - camX, d3 = j1 + 0.5 - camZ;
                    float f6 = (float) Math.sqrt(d2 * d2 + d3 * d3) / l;
                    float a = Math.min(1, ((1.0F - f6 * f6) * 0.5F + 0.5F) * f * ra);
                    float yt = (float) (k2 - camY), yb = (float) (j2 - camY);
                    if (near) a = Math.min(1, a * 0.8f * RainStreaks.close(f6 * l) * RainStreaks.lit((light & 0xFFFF) >> 4));
                    RainStreaks.sheet(sheet, k1 + 0.5 - camX, j1 + 0.5 - camZ, d0, d1, yt, yb, rs, near ? j3 / 256f * 7 % 1 : 0, j2 * 0.25F + f4, k2 * 0.25F + f4);
                    for (int c = 0; c < 20; c += 5)
                        buf.addVertex(sheet[c], sheet[c + 1], sheet[c + 2]).setUv(sheet[c + 3], sheet[c + 4]).setColor(cr, cg, cb, a).setLight(light);
                } else {
                    if (mode != 1) {
                        if (mode >= 0) BufferUploader.drawWithShader(buf.buildOrThrow());
                        mode = 1;
                        RenderSystem.setShaderTexture(0, SNOW);
                        buf = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
                    }
                    float f8 = -((ticks & 511) + partialTick) / 512.0F * (1 + storm);
                    float f9 = (float) (rnd.nextDouble() + f1 * 0.01 * (float) rnd.nextGaussian());
                    float f10 = (float) (rnd.nextDouble() + (f1 * (float) rnd.nextGaussian()) * 0.001);
                    double d4 = k1 + 0.5 - camX, d5 = j1 + 0.5 - camZ;
                    float f11 = (float) Math.sqrt(d4 * d4 + d5 * d5) / l;
                    float a = Math.min(1, ((1.0F - f11 * f11) * 0.3F + 0.5F) * f * PrecipLook.alpha(1, s.precip(), storm));
                    int sky = (light >> 16 & 65535) * 3 + 240 >> 2, blk = (light & 65535) * 3 + 240 >> 2;
                    float yt = (float) (k2 - camY), yb = (float) (j2 - camY);
                    float tx = (float) (-ss[0] * yt), tz = (float) (-ss[1] * yt), bx = (float) (-ss[0] * yb), bz = (float) (-ss[1] * yb);
                    buf.addVertex((float) (k1 - camX - d0 + 0.5) + tx, yt, (float) (j1 - camZ - d1 + 0.5) + tz).setUv(f9, j2 * 0.25F + f8 + f10).setColor(1, 1, 1, a).setUv2(blk, sky);
                    buf.addVertex((float) (k1 - camX + d0 + 0.5) + tx, yt, (float) (j1 - camZ + d1 + 0.5) + tz).setUv(1 + f9, j2 * 0.25F + f8 + f10).setColor(1, 1, 1, a).setUv2(blk, sky);
                    buf.addVertex((float) (k1 - camX + d0 + 0.5) + bx, yb, (float) (j1 - camZ + d1 + 0.5) + bz).setUv(1 + f9, k2 * 0.25F + f8 + f10).setColor(1, 1, 1, a).setUv2(blk, sky);
                    buf.addVertex((float) (k1 - camX - d0 + 0.5) + bx, yb, (float) (j1 - camZ - d1 + 0.5) + bz).setUv(f9, k2 * 0.25F + f8 + f10).setColor(1, 1, 1, a).setUv2(blk, sky);
                }
            }
        }
        if (mode >= 0) BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        lightTexture.turnOffLightLayer();
    }

    static void tick(ClientLevel level, WeatherSync s, int ticks, Camera camera) {
        Minecraft mc = Minecraft.getInstance();
        float f = level.getRainLevel(1.0F) * (1 - CloudLayer.aboveDeck()) / (Minecraft.useFancyGraphics() ? 1.0F : 2.0F);
        if (f <= 0) return;
        RandomSource rnd = RandomSource.create(ticks * 312987231L);
        BlockPos cam = BlockPos.containing(camera.getPosition());
        BlockPos hit = null;
        float share = HailClient.rainShare(); // less rain to see and hear while it hails
        int n = (int) (100.0F * f * f * share) / (mc.options.particles().get() == ParticleStatus.DECREASED ? 2 : 1);
        boolean near = NearRain.on();
        if (near && s.precip() > 0 && mc.options.particles().get() != ParticleStatus.MINIMAL) NearRain.walls(level, s, cam, n / 2, rnd);
        for (int a = 0; a < n; a++) {
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, cam.offset(rnd.nextInt(21) - 10, 0, rnd.nextInt(21) - 10));
            if (top.getY() <= level.getMinBuildHeight() || top.getY() > cam.getY() + 10 || top.getY() < cam.getY() - 10) continue;
            if (kind(s, top.getX(), top.getY(), top.getZ(), camera.getPosition().y) != PrecipKind.RAIN) continue;
            hit = top.below();
            if (mc.options.particles().get() == ParticleStatus.MINIMAL) break;
            double d0 = rnd.nextDouble(), d1 = rnd.nextDouble();
            BlockState bs = level.getBlockState(hit);
            FluidState fs = level.getFluidState(hit);
            double h = Math.max(bs.getCollisionShape(level, hit).max(Direction.Axis.Y, d0, d1), fs.getHeight(level, hit));
            ParticleOptions p = !fs.is(FluidTags.LAVA) && !bs.is(Blocks.MAGMA_BLOCK) && !CampfireBlock.isLitCampfire(bs)
                    ? ParticleTypes.RAIN : ParticleTypes.SMOKE;
            if (near && p == ParticleTypes.RAIN) {
                if (NearRain.ring(level, hit, fs, hit.getX() + d0, hit.getY() + h, hit.getZ() + d1, rnd)) continue;
                if (fs.isEmpty()) NearRain.edge(level, hit, hit.getY() + h, rnd);
            }
            level.addParticle(p, hit.getX() + d0, hit.getY() + h, hit.getZ() + d1, 0, 0, 0);
        }
        if (hit != null && rnd.nextInt(3) < rainSoundTime++) {
            rainSoundTime = 0;
            if (hit.getY() > cam.getY() + 1 && level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, cam).getY() > cam.getY()) {
                level.playLocalSound(hit, SoundEvents.WEATHER_RAIN_ABOVE, SoundSource.WEATHER, 0.1F * share, 0.5F, false);
            } else {
                level.playLocalSound(hit, SoundEvents.WEATHER_RAIN, SoundSource.WEATHER, 0.2F * share, 1.0F, false);
            }
        }
    }
}
