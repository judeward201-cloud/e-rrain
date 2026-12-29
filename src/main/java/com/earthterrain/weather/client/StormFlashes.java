package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.hazard.core.StormLight;
import com.earthterrain.weather.core.CloudField;
import com.earthterrain.weather.core.CloudShape;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/** Runs {@link StormLight} for the clouds on screen, hands its glows to the cloud shaders and lets far thunder follow them. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class StormFlashes {
    /** Blocks to which thunder carries, blocks a tick it travels (340 m/s), ticks between two of these thunders. */
    private static final double HEARD = 2500, SOUND = 17;
    private static final int QUIET = 160;
    /** Light of a full swell, in the unit of march.fsh. */
    static final float FULL = 4;

    private static StormLight light = new StormLight();
    private static List<StormLight.Storm> storms = List.of();
    private static CloudField field;
    private static ClientLevel level;
    private static long thundered;

    private StormFlashes() {}

    private static boolean on() {
        return CloudConfig.stormGlow() && !Minecraft.getInstance().options.hideLightningFlash().get() && CloudLayer.active();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            light = new StormLight();
            storms = List.of();
            field = null;
            thundered = 0;
        }
        if (level == null || mc.isPaused()) return;
        CloudField now = on() ? CloudLayer.weather() : null;
        if (now != field) {
            field = now;
            storms = now == null ? List.of() : StormLight.storms(now);
        }
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        StormLight.Swell s = light.tick(level.getGameTime(), storms, eye.x, eye.z);
        if (s == null || !s.last()) return;
        double far = Math.hypot(s.x() - eye.x, s.z() - eye.z);
        long time = level.getGameTime();
        if (far > HEARD || time - thundered < QUIET && time >= thundered) return;
        thundered = time;
        float loud = (float) (0.55 * Math.pow(1 - far / HEARD, 1.5));
        if (loud > 0.02f) mc.getSoundManager().playDelayed(new SimpleSoundInstance(SoundEvents.LIGHTNING_BOLT_THUNDER.getLocation(), SoundSource.WEATHER, loud, 0.5f + 0.15f * level.random.nextFloat(),
                net.minecraft.client.resources.sounds.SoundInstance.createUnseededRandom(), false, 0, net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE, s.x(), eye.y, s.z(), false), (int) (far / SOUND));
    }

    /** The cloud over a real bolt lights up too. */
    @SubscribeEvent
    public static void bolt(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() && e.getEntity() instanceof LightningBolt b && on()) light.strike(b.getX(), b.getZ());
    }

    private static final CloudShape.Weather W = new CloudShape.Weather();
    private static final CloudShape.Column C = new CloudShape.Column();

    /** The glows of this frame: four numbers each for the place from the camera and the radius, then as many brightnesses. */
    static VolumetricClouds.Glow now(Vec3 cam, float partial) {
        double time = light.now(partial);
        float[] places = new float[VolumetricClouds.GLOWS * 4], bright = new float[VolumetricClouds.GLOWS];
        int n = 0;
        if (on()) for (StormLight.Swell s : light.running()) {
            double b = s.at(time);
            if (n == VolumetricClouds.GLOWS || b < 0.004 || !CloudLayer.sample(s.x(), s.z(), W, C)) continue;
            double x = s.x() - cam.x, z = s.z() - cam.z;
            double far = Math.hypot(x, z), near = 1 - StormLight.forward(far);
            places[n * 4] = (float) (x * near);
            places[n * 4 + 1] = (float) (W.base + s.high() - cam.y);
            places[n * 4 + 2] = (float) (z * near);
            places[n * 4 + 3] = (float) s.radius();
            bright[n++] = (float) (FULL * b * StormLight.dim(far));
        }
        return n == 0 ? null : new VolumetricClouds.Glow(n, places, bright);
    }
}
