package com.earthterrain.quake.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.quake.core.Felt;
import com.earthterrain.quake.run.QuakeSync;
import com.earthterrain.weather.client.CloudConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Earthquakes on the player's side (G4.2.2): the rumble, then the shaking ({@link GroundShake}) and dust from ceilings. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class ClientQuakes {
    private static final ResourceLocation RUMBLE = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "quake_rumble");
    /** Blocks around the player in which dust falls, and how high a ceiling may be over the eyes. */
    private static final int AROUND = 8, CEILING = 8;

    private static final class Shown {
        final Felt felt;
        boolean rumbled, shook;

        Shown(Felt felt) {
            this.felt = felt;
        }
    }

    private static final List<Shown> shown = new ArrayList<>();
    private static ClientLevel level;

    static {
        GroundShake.add((x, z, tick) -> {
            double sum = 0;
            for (Shown s : shown) sum += s.felt.shake(x, z, tick);
            return sum;
        });
    }

    private ClientQuakes() {}

    public static void receive(QuakeSync sync) {
        newLevel();
        shown.add(new Shown(new Felt(sync.quake(), sync.site(), sync.start())));
    }

    private static void newLevel() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) shown.clear();
        level = now;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        if (shown.isEmpty()) return;
        newLevel();
        Minecraft mc = Minecraft.getInstance();
        if (level == null || mc.player == null || mc.isPaused()) return;
        long now = level.getGameTime();
        double x = mc.player.getX(), z = mc.player.getZ();
        for (Shown s : shown) {
            double strength = s.felt.strength(x, z);
            if (!s.rumbled && now >= s.felt.rumbleAt(x, z)) {
                s.rumbled = true;
                rumble(mc, s.felt.loudness(x, z), 0.5f);
            }
            // The strong shaking has a sound of its own, deeper and later.
            if (!s.shook && now >= s.felt.shakeAt(x, z)) {
                s.shook = true;
                if (strength >= Felt.DUST) rumble(mc, s.felt.loudness(x, z), 0.5f);
            }
            double swell = s.felt.swell(x, z, now);
            if (strength >= Felt.DUST && swell > 0) dust(mc, (int) Math.ceil(swell * Math.min(4, strength - Felt.DUST + 1) * 6));
        }
        shown.removeIf(s -> s.felt.over(x, z, now));
    }

    private static void rumble(Minecraft mc, double loud, float pitch) {
        if (loud <= 0.02 || !CloudConfig.volcanoSound()) return;
        // From everywhere, as the ground carries it.
        mc.getSoundManager().play(new SimpleSoundInstance(RUMBLE, SoundSource.AMBIENT, (float) loud, pitch + 0.1f * level.random.nextFloat(),
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true));
    }

    /** Looks at so many places over the player for the underside of a block and lets a little of it trickle down. */
    private static void dust(Minecraft mc, int tries) {
        RandomSource r = level.random;
        BlockPos eye = BlockPos.containing(mc.player.getEyePosition());
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int k = 0; k < tries; k++) {
            p.setWithOffset(eye, r.nextInt(2 * AROUND + 1) - AROUND, 0, r.nextInt(2 * AROUND + 1) - AROUND);
            if (!level.getBlockState(p).isAir()) continue;
            for (int up = 0; up < CEILING; up++) {
                BlockState above = level.getBlockState(p.move(Direction.UP));
                if (above.isAir()) continue;
                if (above.isFaceSturdy(level, p, Direction.DOWN)) level.addParticle(new BlockParticleOption(ParticleTypes.FALLING_DUST, above),
                        p.getX() + r.nextDouble(), p.getY() - 0.05, p.getZ() + r.nextDouble(), 0, 0, 0);
                break;
            }
        }
    }
}
