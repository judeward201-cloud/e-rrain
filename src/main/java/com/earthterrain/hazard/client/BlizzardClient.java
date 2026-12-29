package com.earthterrain.hazard.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.hazard.BlizzardSync;
import com.earthterrain.hazard.core.BlizzardRules;
import com.earthterrain.weather.client.ShaderPacks;
import com.earthterrain.weather.client.Wind;
import com.earthterrain.weather.core.BlownFlakes;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** A blizzard as the player sees and hears it: driving snow along the wind, very short sight (through the weather's own mist), and a howling wind. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class BlizzardClient {
    private BlizzardClient() {}

    private static final ResourceLocation DOT = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "textures/particle/soft_dot.png");
    private static final float[] CORNERS = new float[BlownFlakes.MOST * 20], ALPHA = new float[BlownFlakes.MOST];
    /** Heights of the columns round the eye, looked up once a frame. */
    private static final int WIDE = 30;
    private static final int[] TOPS = new int[WIDE * WIDE];
    /** It comes within some seconds and clears up more slowly. */
    private static final float COMES = 0.01f, CLEARS = 0.004f;

    private static final BlizzardSync NONE = new BlizzardSync(0, 0, 0, 0);
    private static volatile BlizzardSync target = NONE;
    private static float power, coming;
    private static double windX, windZ;
    /** Blocks that the wind has come and the flakes have sunk, now and a tick ago; what the gust here makes of the sight. */
    private static double cameX, cameZ, fallen, oldX, oldZ, oldFallen;
    private static float breath = 1, oldBreath = 1;
    private static ClientLevel lastLevel;
    private static BlizzardSound sound;

    public static void receive(BlizzardSync s) {
        target = s;
    }

    /** Mist for the weather's fog, 0 to 1; a little already while the storm is still coming. */
    public static float mist() {
        return Math.max((float) BlizzardRules.mist(power), 0.25f * coming);
    }

    public static float power() { return power; }
    public static double windX() { return windX; }
    public static double windZ() { return windZ; }
    static float coming() { return coming; }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            lastLevel = level;
            target = NONE;
            power = coming = 0;
            sound = null;
        }
        if (level == null || mc.isPaused()) return;
        BlizzardSync t = target;
        power = ease(power, t.power());
        coming = ease(coming, t.coming());
        if (t.power() > 0 || t.coming() > 0) {
            windX += 0.05 * (t.windX() - windX);
            windZ += 0.05 * (t.windZ() - windZ);
        }
        if (power <= 0 && coming <= 0) return;
        if (sound == null || sound.isStopped()) mc.getSoundManager().play(sound = new BlizzardSound());
        if (!level.tickRateManager().runsNormally()) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        double gust = Wind.gust(eye.x, eye.z, 1);
        oldX = cameX; oldZ = cameZ; oldFallen = fallen; oldBreath = breath;
        cameX += windX * gust / 20;
        cameZ += windZ * gust / 20;
        fallen += 1.5 / 20;
        breath += 0.06f * ((float) BlownFlakes.sight(gust) - breath);
    }

    private static float ease(float a, float to) {
        return to > a ? Math.min(to, a + COMES) : Math.max(to, a - CLEARS);
    }

    /** Draws the snow that flies past, in the game's own pass for rain and snow. */
    public static void draw(ClientLevel level, float partial, LightTexture lights, double x, double y, double z) {
        if (power <= 0.001f || level != lastLevel) return;
        ParticleStatus set = Minecraft.getInstance().options.particles().get();
        int count = (int) (BlownFlakes.count(power) * (set == ParticleStatus.ALL ? 1 : set == ParticleStatus.DECREASED ? 0.6f : 0.3f));
        Arrays.fill(TOPS, Integer.MIN_VALUE);
        int ox = Mth.floor(x) - WIDE / 2, oz = Mth.floor(z) - WIDE / 2;
        int n = BlownFlakes.fill(CORNERS, ALPHA, count, x, y, z, oldX + (cameX - oldX) * partial, oldZ + (cameZ - oldZ) * partial, oldFallen + (fallen - oldFallen) * partial,
                windX, windZ, Wind.gusts(), partial, (px, py, pz) -> {
                    int cx = Mth.floor(px) - ox, cz = Mth.floor(pz) - oz;
                    if (cx < 0 || cz < 0 || cx >= WIDE || cz >= WIDE) return false;
                    int k = cz * WIDE + cx;
                    if (TOPS[k] == Integer.MIN_VALUE) TOPS[k] = level.getHeight(Heightmap.Types.MOTION_BLOCKING, cx + ox, cz + oz);
                    return py > TOPS[k];
                });
        if (n == 0) return;
        // Without a pack they take their colour from the fog they fly in; a pack lights them itself.
        boolean pack = ShaderPacks.inUse();
        float[] c = pack ? new float[] {1, 1, 1} : BlownFlakes.tint(RenderSystem.getShaderFogColor());
        int light = pack ? LevelRenderer.getLightColor(level, BlockPos.containing(x, y, z)) : LightTexture.FULL_BRIGHT;
        lights.turnOnLightLayer();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(Minecraft.useShaderTransparency());
        RenderSystem.setShader(GameRenderer::getParticleShader);
        RenderSystem.setShaderTexture(0, DOT);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        for (int k = 0; k < n * 20; k += 5) b.addVertex(CORNERS[k], CORNERS[k + 1], CORNERS[k + 2]).setUv(CORNERS[k + 3], CORNERS[k + 4])
                .setColor(c[0], c[1], c[2], ALPHA[k / 20]).setLight(light);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        lights.turnOffLightLayer();
    }

    /** What the gusts make of the sight now: 1 without a blizzard. */
    public static float breath(float partial) {
        return 1 + Math.min(1, power * 8) * (oldBreath + (breath - oldBreath) * partial - 1);
    }

    static boolean roofed(ClientLevel level, Vec3 cam) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(cam.x), (int) Math.floor(cam.z)) > cam.y;
    }
}
