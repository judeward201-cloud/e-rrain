package com.earthterrain.volcano.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.volcano.core.Bomb;
import com.earthterrain.volcano.core.BombPuffs;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.volcano.run.BombSync;
import com.earthterrain.weather.client.CloudConfig;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The volcanic bombs a player sees and hears (G4.1.1.10); {@link VolcanoSmoke} draws them. The server says where they strike. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class ClientBombs {
    private static final ResourceLocation FALLS = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_bomb_falls"),
            STRIKES = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_bomb");
    /** Ticks before the strike at which it is heard coming, blocks from the strike within which; blocks to which the strike is heard, and sound goes in a tick. */
    private static final int AHEAD = 50;
    private static final double NEAR = 110, HEARD = 700, SOUND = 17;

    private static final class Seen {
        final Bomb bomb;
        BombSync.Hit hit;
        boolean heard;

        Seen(Bomb bomb) {
            this.bomb = bomb;
        }

        /** Seconds after the throw at which it struck. */
        double end() {
            return hit == null ? Double.POSITIVE_INFINITY : bomb.time(hit.time());
        }
    }

    private static final Map<Integer, Seen> bombs = new HashMap<>();
    private static final Plume.Puff PUFF = new Plume.Puff();
    private static ClientLevel level;

    private ClientBombs() {}

    public static void receive(BombSync sync) {
        if (Minecraft.getInstance().level != level) reset();
        if (level == null) return;
        for (Bomb b : sync.thrown()) bombs.put(b.id(), new Seen(b));
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        for (BombSync.Hit h : sync.hits()) {
            Seen s = bombs.get(h.id());
            if (s == null) continue;
            s.hit = h;
            double far = eye.distanceTo(new Vec3(h.x(), h.y(), h.z()));
            if (far < HEARD) sound(STRIKES, (float) (Math.pow(1 - far / HEARD, 2) * (0.5 + 0.25 * s.bomb.size())), 0.55f + 0.15f * level.random.nextFloat(), h.x(), h.y(), h.z(), (int) (far / SOUND));
        }
    }

    private static void reset() {
        level = Minecraft.getInstance().level;
        bombs.clear();
    }

    private static void sound(ResourceLocation what, float loud, float pitch, double x, double y, double z, int later) {
        if (loud < 0.02f || !CloudConfig.volcanoSound()) return;
        // Farther than 16 blocks the game would not play it: so its loudness is worked out here, and it comes from the right side.
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), way = new Vec3(x, y, z).subtract(eye);
        Vec3 at = eye.add(way.length() < 4 ? way : way.normalize().scale(4));
        Minecraft.getInstance().getSoundManager().playDelayed(new SimpleSoundInstance(what, SoundSource.AMBIENT, Math.min(1, loud), pitch,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, at.x, at.y, at.z, false), later);
    }

    static boolean none() {
        return bombs.isEmpty();
    }

    /** Everything to draw at a time in game ticks: the rocks still flying ({@code age} -1), and smoke and dust. The same object each time. */
    static void puffs(double ticks, Consumer<Plume.Puff> to) {
        for (Seen s : bombs.values()) {
            Bomb b = s.bomb;
            double t = b.time(ticks), end = s.end();
            if (t < 0) continue;
            for (int n = BombPuffs.first(t), last = BombPuffs.end(t, end); n < last; n++) {
                BombPuffs.trail(b, n, t, PUFF);
                if (PUFF.alpha > 0) to.accept(PUFF);
            }
            if (t < end) {
                PUFF.age = -1;
                PUFF.x = b.x(t);
                PUFF.y = b.y(t);
                PUFF.z = b.z(t);
                PUFF.radius = b.size() * 1.35;
                PUFF.alpha = 1;
                PUFF.turn = t * 3 + b.id();
                PUFF.shade = 1;
                to.accept(PUFF);
            } else if (s.hit.strikes()) for (int k = 0; k < BombPuffs.CLOUDS; k++) {
                BombPuffs.dust(b, k, s.hit.x(), s.hit.y(), s.hit.z(), t - end, PUFF);
                if (PUFF.alpha > 0) to.accept(PUFF);
            }
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) reset();
        if (bombs.isEmpty() || level == null || mc.isPaused()) return;
        long now = level.getGameTime();
        bombs.values().removeIf(s -> s.bomb.time(now) > (s.hit == null ? Bomb.LASTS + 5 : s.end() + 6));
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        for (Seen s : bombs.values()) {
            Bomb b = s.bomb;
            double t = b.time(now + AHEAD);
            if (s.heard || s.hit != null || t < 0 || b.vy() > Bomb.G * t) continue;
            double x = b.x(t), y = b.y(t), z = b.z(t);
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            // Where it will be in 2.5 seconds is at or under the ground.
            if (!level.hasChunk(bx >> 4, bz >> 4) || y > level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz)) continue;
            s.heard = true;
            double far = Math.hypot(x - eye.x, z - eye.z);
            if (far < NEAR) sound(FALLS, (float) (1.2 * (1 - far / NEAR) + 0.1), 0.5f, x, y, z, 0);
        }
    }
}
