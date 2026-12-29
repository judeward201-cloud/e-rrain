package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.CloudShape;
import com.earthterrain.weather.core.PrecipLook;
import com.earthterrain.weather.WeatherSync;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Rain curtains: grey, streaky sheets hanging from the base of distant raining clouds down to the ground (G2.3.1.3),
 * so storms read from kilometres away. Only for blocky clouds, or when the rain veils of the volumetric ones are off. Built from the same cloud field the clouds are drawn from ({@link CloudLayer#sample}),
 * rebuilt every half second around the camera as crossed vertical quads (no billboarding, so no per-frame rebuild), and
 * tinted with the storm grey ({@link ClientWeather#grey}). With a shader pack the pack lights them ({@link PackPaint}).
 * Not drawn above the deck or near the camera (the near rain is {@link SimPrecipRenderer}).
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class RainCurtains {
    /** Sampling grid and reach, blocks. */
    static final int STEP = 96, FAR = 3200;
    private static final int STRIPS = 5;
    private static VertexBuffer buffer;
    private static CloudProgram program;
    private static boolean empty = true;
    private static double anchorX, anchorY, anchorZ;
    private static long builtAt = Long.MIN_VALUE;
    private static final CloudShape.Weather W = new CloudShape.Weather();
    private static final CloudShape.Column C = new CloudShape.Column();
    private static final Matrix4f MV = new Matrix4f();

    private RainCurtains() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER || ShaderPacks.inUse()) return;
        Vec3 cam = e.getCamera().getPosition();
        if (!ready(cam)) return;
        float partial = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        float[] g = ClientWeather.grey(partial);
        float dark = 0.85f - 0.1f * ClientWeather.storm();
        RenderSystem.setShaderColor(g[0] * dark, g[1] * dark, g[2] * dark, 1);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        MV.set(e.getModelViewMatrix()).translate((float) (anchorX - cam.x), (float) (anchorY - cam.y), (float) (anchorZ - cam.z));
        buffer.bind();
        buffer.drawWithShader(MV, e.getProjectionMatrix(), GameRenderer.getPositionColorShader());
        VertexBuffer.unbind();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    /** With a pack the clouds are drawn in this stage too, so this comes late in it. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void renderWithPack(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !PackPaint.on()) return;
        Vec3 cam = e.getCamera().getPosition();
        if (!ready(cam)) return;
        try {
            if (program == null) program = new CloudProgram("clouds/curtain", "clouds/curtain", "Position", "Color");
            PackPaint.begin();
            MV.set(e.getModelViewMatrix()).translate((float) (anchorX - cam.x), (float) (anchorY - cam.y), (float) (anchorZ - cam.z));
            buffer.bind();
            float[] dh = DhClouds.terms();
            program.use().texture("DhDepthTex", DhClouds.texture()).set("DhDepth", dh).set("ModelViewMat", MV).set("ProjMat", e.getProjectionMatrix())
                    .set("Bright", 0.95f - 0.25f * ClientWeather.storm());
            buffer.draw();
            PackPaint.end(e);
        } catch (Exception ex) {
            PackPaint.fail(ex);
        }
    }

    /** Whether there is anything to draw; rebuilds it when it is time. */
    private static boolean ready(Vec3 cam) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !ClientWeather.live() || !CloudLayer.active() || CloudLayer.rainVeils()) return false;
        // Over the deck the curtains would show through the clouds, which don't write depth.
        if (!CloudLayer.sample(cam.x, cam.z, W, C) || cam.y > W.base) return false;
        long now = mc.level.getGameTime();
        if (now - builtAt >= 10 || now < builtAt || Math.abs(cam.x - anchorX) + Math.abs(cam.z - anchorZ) > 64) build(cam, now);
        return !empty;
    }

    private static void build(Vec3 cam, long now) {
        builtAt = now;
        anchorX = cam.x; anchorY = cam.y; anchorZ = cam.z;
        WeatherSync s = ClientWeather.current();
        double[] lean = PrecipLook.slant(s == null ? 0 : s.windU(), s == null ? 0 : s.windV(), false);
        int gx0 = Math.floorDiv((int) cam.x, STEP), gz0 = Math.floorDiv((int) cam.z, STEP), n = FAR / STEP;
        int count = 0;
        try (ByteBufferBuilder mem = new ByteBufferBuilder(1 << 16)) {
            BufferBuilder b = new BufferBuilder(mem, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int i = -n; i <= n; i++) for (int j = -n; j <= n; j++) {
                long h = hash(gx0 + i, gz0 + j);
                double x = (gx0 + i + 0.2 + 0.6 * unit(h, 0)) * STEP, z = (gz0 + j + 0.2 + 0.6 * unit(h, 1)) * STEP;
                double dist = Math.hypot(x - cam.x, z - cam.z);
                if (dist > FAR || !CloudLayer.sample(x, z, W, C) || C.empty() || C.top <= C.bottom) continue;
                float k = PrecipLook.curtain(W.rain, dist, FAR);
                if (k < 0.03f) continue;
                double top = W.base + C.low + 4, bottom = Math.min(top - 16, 48);
                double drop = top - bottom, half = PrecipLook.curtainHalfWidth(drop, unit(h, 2));
                float storm = ClientWeather.storm(), own = PrecipLook.curtainDarkness(W.rain);
                float[] rows = PrecipLook.CURTAIN_ROWS;
                // Leans downwind: the base of the curtain is carried by the wind, less than near drops (it is a sheet).
                double lx = lean[0] * drop * 0.25, lz = lean[1] * drop * 0.25;
                for (int plane = 0; plane < 2; plane++) {
                    double ang = unit(h, 3) * Math.PI + plane * Math.PI / 2, dx = Math.cos(ang) * half, dz = Math.sin(ang) * half;
                    for (int st = 0; st < STRIPS; st++) {
                        double a0 = -1 + 2.0 * st / STRIPS, a1 = -1 + 2.0 * (st + 1) / STRIPS;
                        float alpha = 0.85f * k * (float) (0.45 + 0.55 * unit(h, 4 + st + plane * STRIPS)) * (1 - 0.6f * (float) Math.abs(a0 + a1) / 2);
                        for (int r = 0; r + 1 < rows.length; r++) {
                            // Soft where it leaves the cloud, darker and denser lower down; darkened by its own rain, as
                            // the sky's grey where the camera is may be pale.
                            for (int c = 0; c < 4; c++) {
                                float t = rows[c < 2 ? r : r + 1];
                                float[] look = PrecipLook.curtainShade(t, storm);
                                double side = c == 0 || c == 3 ? a0 : a1;
                                float grey = look[0] * own;
                                b.addVertex((float) (x + dx * side + lx * t - anchorX), (float) (top - t * drop - anchorY), (float) (z + dz * side + lz * t - anchorZ))
                                        .setColor(grey, grey, grey, alpha * look[1]);
                            }
                            count++;
                        }
                    }
                }
            }
            MeshData mesh = b.build();
            empty = mesh == null;
            if (mesh != null) {
                if (buffer == null) buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                buffer.bind();
                buffer.upload(mesh);
                VertexBuffer.unbind();
            }
        }
        quads = count;
    }

    /** Curtain quads in the last build, for the F3 line. */
    static int quads;

    private static long hash(int i, int j) {
        long h = i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 29;
        return h;
    }

    /** A 0..1 number from the hash, one per {@code k}. */
    private static double unit(long h, int k) {
        long v = h * (0x94D049BB133111EBL + k * 0x2545F4914F6CDD1DL);
        v ^= v >>> 32;
        return (v & 0xFFFFFF) / (double) 0x1000000;
    }
}
