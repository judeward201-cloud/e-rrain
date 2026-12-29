package com.earthterrain.volcano.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.volcano.core.SteamPuffs;
import com.earthterrain.volcano.run.SteamSync;
import com.earthterrain.weather.client.CloudConfig;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The steam a player sees and hears where hot rock lies in water (G4.1.1.17); {@link VolcanoSmoke} draws it. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class SteamCloud {
    /** How much of its way to a new strength steam goes in a tick; blocks from which it hisses. */
    private static final float EASE = 0.02f;
    private static final int HEARD = 32;

    private static final class Place {
        final int x, y, z;
        float strength, to;

        Place(int[] p) {
            x = p[0];
            y = p[1];
            z = p[2];
        }
    }

    private static final Map<BlockPos, Place> places = new HashMap<>();
    private static final Plume.Puff PUFF = new Plume.Puff();
    private static ClientLevel level;

    private SteamCloud() {}

    public static void receive(SteamSync sync) {
        if (Minecraft.getInstance().level != level) reset();
        for (Place p : places.values()) p.to = 0;
        for (int[] p : sync.places()) places.computeIfAbsent(new BlockPos(p[0], p[1], p[2]), k -> new Place(p)).to = p[3] / 100f;
    }

    private static void reset() {
        level = Minecraft.getInstance().level;
        places.clear();
    }

    static boolean none() {
        return places.isEmpty();
    }

    /** Hands out every puff there is at a time in game ticks. The same object each time. */
    static void puffs(double ticks, Consumer<Plume.Puff> to) {
        for (Place p : places.values()) for (int i = 0; i < SteamPuffs.PUFFS; i++) {
            SteamPuffs.puff(i, ticks, p.x, p.y, p.z, p.strength, 0.02, 0.01, PUFF);
            PUFF.alpha *= Math.min(1, p.strength * 5);
            if (PUFF.alpha > 0) to.accept(PUFF);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) reset();
        if (places.isEmpty() || level == null || mc.isPaused()) return;
        places.values().removeIf(p -> {
            p.strength += Math.max(-EASE, Math.min(EASE, p.to - p.strength));
            return p.to == 0 && p.strength <= 0;
        });
        if (level.getGameTime() % 10 != 0 || !CloudConfig.volcanoSound()) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        for (Place p : places.values()) {
            if (eye.distanceToSqr(p.x, p.y, p.z) > HEARD * HEARD || level.random.nextInt(12) != 0) continue;
            level.playLocalSound(p.x + 0.5, p.y, p.z + 0.5, SoundEvents.FIRE_EXTINGUISH, SoundSource.AMBIENT, 0.15f + 0.25f * p.strength, 0.5f + 0.4f * level.random.nextFloat(), false);
            return;
        }
    }
}
