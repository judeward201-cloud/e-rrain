package com.earthterrain.volcano.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.volcano.core.Fountain;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.volcano.core.SteamBlast;
import com.earthterrain.weather.client.ClientWeather;
import com.earthterrain.weather.client.CloudConfig;
import com.earthterrain.weather.client.CloudLayer;
import com.earthterrain.weather.client.CloudProgram;
import com.earthterrain.weather.client.DhClouds;
import com.earthterrain.weather.client.PackMath;
import com.earthterrain.weather.client.PackPaint;
import com.earthterrain.weather.client.ShaderPacks;
import com.earthterrain.weather.client.VolumetricClouds;
import com.earthterrain.weather.core.CloudShape;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL32;

/**
 * Draws the smoke over volcanoes ({@link Plume}) as soft pictures that face the camera, also past the end of the loaded chunks, where
 * Distant Horizons shows the mountain: nearer ground of either covers it. With a shader pack see
 * {@link PackPaint}; if that fails, the pack's own particle program draws it.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class VolcanoSmoke {
    /** Blocks at which smoke has faded into the air. */
    private static final double FAR = 9000;
    private static final int SIZE = 128;

    private record Drawn(float x, float y, float z, float radius, float turn, float r, float g, float b, float alpha, double away, float floor, boolean glows) {}

    private static final Plume.Puff PUFF = new Plume.Puff();
    private static final Fountain.Blob BLOB = new Fountain.Blob();
    private static final CloudShape.Weather W = new CloudShape.Weather();
    private static final CloudShape.Column C = new CloudShape.Column();
    private static VertexBuffer buffer;
    private static CloudProgram program;
    private static final float[] DEPTH = new float[2];
    private static DynamicTexture picture;
    private static boolean broken;

    private VolcanoSmoke() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER && !ShaderPacks.inUse()) draw(e, false);
    }

    /** With a pack the clouds are drawn in this stage too, so this comes late in it. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void renderWithPack(RenderLevelStageEvent e) {
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES && ShaderPacks.inUse()) draw(e, true);
    }

    /** After the clouds; which of them hide a puff is in Shown.clear. */
    private static void draw(RenderLevelStageEvent e, boolean pack) {
        if (ClientVolcanoes.shown.isEmpty() && FlowCloud.none() && ClientBombs.none() && SteamCloud.none() || broken) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float partial = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        List<Drawn> puffs = puffs(e.getCamera().getPosition(), mc.level.getGameTime() + (double) partial, partial, pack && PackPaint.on());
        if (puffs.isEmpty()) return;
        boolean paint = pack && PackPaint.on();
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean clamped = GL11.glIsEnabled(GL32.GL_DEPTH_CLAMP);
        try {
            mesh(puffs, e.getCamera().getLeftVector(), e.getCamera().getUpVector(), pack && !paint);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            GL11.glEnable(GL32.GL_DEPTH_CLAMP); // else the game's far plane cuts it off
            int behind = pack && !paint ? 0 : VolumetricClouds.depthNow(e.getProjectionMatrix(), DEPTH);
            if (paint) PackPaint.begin();
            buffer.bind();
            if (pack && !paint) {
                RenderSystem.setShaderTexture(0, picture.getId());
                mc.gameRenderer.lightTexture().turnOnLightLayer();
                buffer.drawWithShader(e.getModelViewMatrix(), e.getProjectionMatrix(), GameRenderer.getParticleShader());
            } else {
                if (program == null) program = new CloudProgram("core/volcano_smoke", "core/volcano_smoke", "Position", "UV0", "Color", "UV2");
                float[] dh = DhClouds.terms();
                program.use().texture("PuffTex", picture.getId()).texture("DhDepthTex", DhClouds.texture()).texture("NowDepth", behind).set("GameDepth", DEPTH).set("ModelViewMat", e.getModelViewMatrix())
                        .set("ProjMat", e.getProjectionMatrix()).set("DhDepth", dh)
                        .set("ScreenSize", (float) mc.getMainRenderTarget().width, (float) mc.getMainRenderTarget().height);
                buffer.draw();
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GL20.glUseProgram(before);
                if (paint) PackPaint.end(e);
            }
        } catch (Exception ex) {
            if (paint) {
                PackPaint.fail(ex);
                return;
            }
            broken = true;
            EarthTerrain.LOGGER.warn("Volcano smoke can't be drawn", ex);
        } finally {
            VertexBuffer.unbind();
            if (!clamped) GL11.glDisable(GL32.GL_DEPTH_CLAMP);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    /** All puffs worth drawing, farthest first, relative to the camera. For {@link PackPaint} with shares of light as their colour. */
    private static List<Drawn> puffs(Vec3 cam, double ticks, float partial, boolean paint) {
        List<Drawn> out = new ArrayList<>();
        VolumetricClouds.Light light = VolumetricClouds.light(Minecraft.getInstance().level, partial);
        float[] haze = RenderSystem.getShaderFogColor();
        float overcast = paint ? ClientWeather.overcast() : 0;
        float clearAir = 1 - 0.95f * ClientWeather.mist();
        boolean smoke = CloudConfig.volcanoSmoke();
        for (ClientVolcanoes.Shown s : ClientVolcanoes.shown.values()) {
            // Sorted as if it stood before the smoke of the crater, or that would hide its far half.
            double foot = smoke ? 1.2 * Math.max(12, Math.min(150, s.to.width() * 0.45)) : 0;
            spout(out, cam, haze, paint, clearAir, ticks, s.to.key(), s.to.shield(), Fountain.BLOBS, s.high, Fountain.width(s.to.shield(), s.to.width()), s.to.x() + 0.5, s.to.y(), s.to.z() + 0.5, foot);
            if (s.out > 0) spout(out, cam, haze, paint, clearAir, ticks, s.to.key() + 1, true, Fountain.SMALL, 16 * s.out, 2.5, s.to.outX() + 0.5, s.to.outY() + 1, s.to.outZ() + 0.5, 0);
            if (s.smoke <= 0 && s.veil <= 0 || !smoke) continue;
            for (int i = s.smoke > 0 ? 0 : Plume.ALL; i < Plume.ALL + (s.veil > 0 ? Plume.VEIL : 0); i++) {
                boolean veil = i >= Plume.ALL;
                if (veil) Plume.veil(i - Plume.ALL, ticks, s.to.key(), s.veil, s.veilWide, s.windU, s.windV, PUFF);
                else Plume.puff(i, ticks, s.to.key(), s.smoke, s.to.width(), s.windU, s.windV, PUFF);
                double x = s.to.x() + 0.5 + PUFF.x - cam.x, y = s.to.y() + PUFF.y - cam.y, z = s.to.z() + 0.5 + PUFF.z - cam.z, away = Math.sqrt(x * x + y * y + z * z);
                // From close by a puff thins out, so nobody runs into a flat picture.
                double alpha = PUFF.alpha * (veil ? 1 : s.clear[i]) * clearAir * clamp((FAR - away) / 3000) * clamp(away / PUFF.radius - 0.3);
                if (alpha < 0.01) continue;
                float dim = (float) ((0.85 - 0.6 * s.dark) * PUFF.shade), far = (float) (0.65 * clamp(away / FAR));
                // Glowing rock lights the smoke right over the crater, most at night.
                float glow = (float) (s.dark * s.dark * s.smoke * Math.pow(1 - PUFF.age, 24)) * 0.9f;
                float[] c = paint ? PackMath.smoke(dim, overcast, glow) : new float[3];
                if (paint) alpha *= 1 - far; // the pack's sky, whose colour we don't know, shines through instead of haze
                else for (int k = 0; k < 3; k++) {
                    float lit = Math.min(1, dim * (0.8f * light.sky()[k] + 0.4f * light.color()[k]));
                    c[k] = Math.min(1, (lit + (haze[k] - lit) * far) + glow * (k == 0 ? 0.8f : k == 1 ? 0.28f : 0.06f));
                }
                out.add(new Drawn((float) x, (float) y, (float) z, (float) PUFF.radius, (float) PUFF.turn, c[0], c[1], c[2], (float) alpha, away, veil ? -1e4f : (float) (s.to.y() - cam.y), false));
            }
        }
        ClientBombs.puffs(ticks, p -> {
            double x = p.x - cam.x, y = p.y - cam.y, z = p.z - cam.z, away = Math.sqrt(x * x + y * y + z * z);
            boolean rock = p.age < 0;
            // Seen from afar a rock would be less than a pixel.
            double radius = rock ? Math.max(p.radius, away * 0.0022) : p.radius, alpha = p.alpha * clearAir * clamp((FAR - away) / 3000) * (rock ? 1 : clamp(away / p.radius - 0.3));
            if (alpha < 0.01) return;
            float far = (float) (0.65 * clamp(away / FAR)), glow = rock ? 1 : (float) (0.8 * Math.pow(1 - p.age, 14));
            float[] c = paint ? PackMath.smoke(rock ? 0 : (float) (0.4 * p.shade), overcast, glow) : new float[3];
            if (paint) alpha *= rock ? 1 : 1 - far;
            else for (int k = 0; k < 3; k++) {
                float lit = (float) Math.min(1, 0.4 * p.shade * (0.8f * light.sky()[k] + 0.4f * light.color()[k]));
                c[k] = Math.min(1, (rock ? 0 : lit + (haze[k] - lit) * far) + glow * (k == 0 ? 1 : k == 1 ? 0.5f : 0.12f));
            }
            // The rock before its own smoke.
            out.add(new Drawn((float) x, (float) y, (float) z, (float) radius, (float) p.turn, c[0], c[1], c[2], (float) alpha, rock ? away - 2 * radius : away, -1e4f, rock));
        });
        if (smoke) FlowCloud.puffs(ticks, p -> {
            double x = p.x - cam.x, y = p.y - cam.y, z = p.z - cam.z, away = Math.sqrt(x * x + y * y + z * z);
            double alpha = p.alpha * clearAir * clamp((FAR - away) / 3000) * clamp(away / p.radius - 0.3);
            if (alpha < 0.01) return;
            // Darker toward the ground than on its boiling top; brown-grey, not glowing.
            float dim = (float) (0.34 * p.shade * (0.8 + 0.5 * p.age)), far = (float) (0.65 * clamp(away / FAR));
            float[] c = paint ? PackMath.smoke(dim, overcast, 0) : new float[3];
            if (paint) alpha *= 1 - far;
            else for (int k = 0; k < 3; k++) {
                float lit = Math.min(1, dim * (1.04f - 0.05f * k) * (0.8f * light.sky()[k] + 0.4f * light.color()[k]));
                c[k] = lit + (haze[k] - lit) * far;
            }
            out.add(new Drawn((float) x, (float) y, (float) z, (float) p.radius, (float) p.turn, c[0], c[1], c[2], (float) alpha, away, (float) (y - 0.55 * p.radius), false)); // about the ground it rolls over, see FlowPuffs
        });
        if (smoke) steam(ticks, p -> {
            double x = p.x - cam.x, y = p.y - cam.y, z = p.z - cam.z, away = Math.sqrt(x * x + y * y + z * z);
            double alpha = p.alpha * clearAir * clamp(away / p.radius - 0.3);
            if (alpha < 0.01) return;
            float dim = (float) (0.95 * p.shade); // white
            float[] c = paint ? PackMath.smoke(dim, overcast, 0) : new float[3];
            if (!paint) for (int k = 0; k < 3; k++) c[k] = Math.min(1, dim * (0.8f * light.sky()[k] + 0.4f * light.color()[k]));
            out.add(new Drawn((float) x, (float) y, (float) z, (float) p.radius, (float) p.turn, c[0], c[1], c[2], (float) alpha, away, (float) (y - 0.55 * p.radius), false));
        });
        out.sort(Comparator.comparingDouble(Drawn::away).reversed());
        return out;
    }

    /** All that is white: over hot rock in water, over crater lakes, and blasts out of the crater. */
    private static void steam(double ticks, java.util.function.Consumer<Plume.Puff> to) {
        SteamCloud.puffs(ticks, to);
        LakeLook.steam(ticks, to);
        for (ClientVolcanoes.Shown s : ClientVolcanoes.shown.values()) {
            if (ticks < s.blast || ticks >= s.blast + SteamBlast.LIFE) continue;
            for (int i = 0; i < SteamBlast.PUFFS; i++) {
                SteamBlast.puff(i, s.to.key(), s.blast, ticks, s.blastHard, s.windU, s.windV, PUFF);
                PUFF.x += s.to.x() + 0.5;
                PUFF.y += s.to.y();
                PUFF.z += s.to.z() + 0.5;
                if (PUFF.alpha > 0) to.accept(PUFF);
            }
        }
    }

    /** A lava fountain. It glows by itself: neither night nor day changes its colour, only the haze far away. */
    private static void spout(List<Drawn> out, Vec3 cam, float[] haze, boolean paint, float clearAir, double ticks, long key, boolean shield, int all, double high, double wide,
                              double vx, double vy, double vz, double before) {
        for (int i = 0; i < all && high > 0; i++) {
            Fountain.blob(i, all, ticks, key, shield, high, wide, BLOB);
            double x = vx + BLOB.x - cam.x, y = vy + BLOB.y - cam.y, z = vz + BLOB.z - cam.z, away = Math.sqrt(x * x + y * y + z * z);
            double alpha = BLOB.alpha * clearAir * clamp((FAR - away) / 3000) * clamp(away / BLOB.radius - 0.3);
            if (alpha < 0.01) continue;
            float far = (float) (0.4 * clamp(away / FAR));
            float[] c = paint ? PackMath.smoke(0, 0, (float) (0.5 + 0.5 * BLOB.heat)) : Fountain.colour(BLOB.heat);
            if (paint) alpha *= 1 - far;
            else for (int k = 0; k < 3; k++) c[k] += (haze[k] - c[k]) * far;
            out.add(new Drawn((float) x, (float) y, (float) z, (float) Math.max(BLOB.radius, away * 0.0015), (float) (i + ticks / 40), c[0], c[1], c[2], (float) alpha, away - before, -1e4f, true));
        }
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** @param pack whether a shader pack's program draws it: it takes the light, ours the height over the crater's floor instead. */
    private static void mesh(List<Drawn> puffs, Vector3f left, Vector3f up, boolean pack) {
        if (picture == null) picture = picture();
        try (ByteBufferBuilder mem = new ByteBufferBuilder(puffs.size() * 4 * DefaultVertexFormat.PARTICLE.getVertexSize())) {
            BufferBuilder b = new BufferBuilder(mem, VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            for (Drawn p : puffs) {
                for (int k = 0; k < 4; k++) {
                    float u = k == 1 || k == 2 ? 1 : 0, v = k >= 2 ? 1 : 0;
                    double a = p.turn + Math.PI / 4 + k * Math.PI / 2;
                    float l = (float) Math.cos(a) * p.radius * 1.414f, h = (float) Math.sin(a) * p.radius * 1.414f;
                    float y = p.y + left.y * l + up.y * h;
                    b.addVertex(p.x + left.x * l + up.x * h, y, p.z + left.z * l + up.z * h).setUv(u, v).setColor(p.r, p.g, p.b, p.alpha);
                    if (pack) b.setLight(LightTexture.pack(p.glows ? 15 : 0, 15));
                    else b.setUv2((int) Math.max(-32000, Math.min(32000, 8 * (y - p.floor))), 0); // eighths of a block
                }
            }
            MeshData mesh = b.buildOrThrow();
            if (buffer == null) buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            buffer.bind();
            buffer.upload(mesh);
        }
    }

    private static DynamicTexture picture() {
        NativeImage img = new NativeImage(SIZE, SIZE, false);
        int[] grey = Plume.picture(SIZE);
        for (int k = 0; k < grey.length; k++) img.setPixelRGBA(k % SIZE, k / SIZE, grey[k]);
        DynamicTexture t = new DynamicTexture(img);
        t.setFilter(true, false);
        return t;
    }

    /** Which puffs have a cloud between them and the eye. Every few ticks, eased, as clouds drift slowly. */
    static void lookForClouds(Vec3 eye, long ticks) {
        for (ClientVolcanoes.Shown s : ClientVolcanoes.shown.values()) for (int i = 0; i < Plume.ALL; i++) {
            Plume.puff(i, ticks, s.to.key(), s.smoke, s.to.width(), s.windU, s.windV, PUFF);
            float want = PUFF.alpha > 0 && behindCloud(eye, s.to.x() + PUFF.x, s.to.y() + PUFF.y, s.to.z() + PUFF.z) ? 0.1f : 1;
            // A puff just born over the crater has nothing to do with the old one of its number.
            s.clear[i] = PUFF.age < 0.01 ? want : s.clear[i] + Math.max(-0.15f, Math.min(0.15f, want - s.clear[i]));
        }
    }

    private static boolean behindCloud(Vec3 eye, double x, double y, double z) {
        if (!CloudLayer.sample(eye.x, eye.z, W, C)) return false;
        // Where the line of sight goes through the middle of a cloud layer about 40 blocks thick.
        double deck = W.base + 20, t = (deck - eye.y) / (y - eye.y);
        return t > 0 && t < 1 && CloudLayer.sample(eye.x + (x - eye.x) * t, eye.z + (z - eye.z) * t, W, C) && C.top > C.bottom;
    }
}
