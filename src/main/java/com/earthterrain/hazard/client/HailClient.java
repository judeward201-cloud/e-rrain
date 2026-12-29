package com.earthterrain.hazard.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.hazard.HazardSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Hail as the player sees and hears it: white stones that fall fast, bounce and lie on the ground for a moment, and their clatter. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class HailClient {
    private HailClient() {}

    /** Blocks around the camera in which stones fall, and most stones that start in a tick. */
    private static final int REACH = 14, MOST = 26;

    private static volatile float target;
    private static float power;
    private static ClientLevel lastLevel;
    private static int soundIn;

    public static void receive(float p) {
        target = p;
    }

    /** Share of the usual rain that is drawn and heard: less while stones fall, so that it reads as hail. */
    public static float rainShare() {
        return 1 - 0.65f * Math.min(1, power * 4);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            lastLevel = level;
            target = power = 0;
        }
        if (level == null || mc.isPaused()) return;
        power += Math.max(-0.02f, Math.min(0.02f, target - power));
        if (power <= 0.001f || !level.tickRateManager().runsNormally()) return;
        RandomSource r = level.random;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        ParticleStatus set = mc.options.particles().get();
        float n = (4 + (MOST - 4) * power) * Math.min(1, power * 10) / (set == ParticleStatus.ALL ? 1 : set == ParticleStatus.DECREASED ? 2 : 5);
        Vec3 heard = null;
        for (int k = (int) n + (r.nextFloat() < n % 1 ? 1 : 0); k > 0; k--) {
            double x = cam.x + (r.nextDouble() * 2 - 1) * REACH, z = cam.z + (r.nextDouble() * 2 - 1) * REACH, y = cam.y + 5 + r.nextDouble() * 8;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            if (top <= level.getMinBuildHeight() || top > y || top < cam.y - 40) continue; // a roof or a cliff: they land above, out of sight
            mc.particleEngine.add(new HailParticle(level, x, y, z, power));
            heard = new Vec3(x, top, z);
        }
        if (--soundIn > 0 || heard == null && n >= 1 && !roofed(level, cam)) return;
        soundIn = 9 + r.nextInt(6);
        boolean in = roofed(level, cam);
        if (heard == null) heard = cam.add(0, 4, 0);
        level.playLocalSound(heard.x, heard.y, heard.z, HazardSounds.HAIL.get(), SoundSource.WEATHER, (in ? 0.25f : 0.4f) + 0.5f * power, (in ? 0.65f : 0.95f) + 0.15f * r.nextFloat(), false);
    }

    private static boolean roofed(ClientLevel level, Vec3 cam) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(cam.x), (int) Math.floor(cam.z)) > cam.y;
    }
}
