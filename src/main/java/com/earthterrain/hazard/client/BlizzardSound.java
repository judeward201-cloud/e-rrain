package com.earthterrain.hazard.client;

import com.earthterrain.hazard.HazardSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** The howling wind: a loop that is low and far while the storm is coming, loud in it, and dull under a roof. */
final class BlizzardSound extends AbstractTickableSoundInstance {
    BlizzardSound() {
        super(HazardSounds.BLIZZARD.get(), SoundSource.WEATHER, SoundInstance.createUnseededRandom());
        looping = true;
        delay = 0;
        volume = 0;
        relative = true; // round the listener, without a direction
        attenuation = Attenuation.NONE;
        pitch = 0.7f;
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            stop();
            return;
        }
        float p = BlizzardClient.power(), c = BlizzardClient.coming();
        boolean in = BlizzardClient.roofed(mc.level, mc.gameRenderer.getMainCamera().getPosition());
        float loud = p > 0 ? Math.min(1, p * 8) * (0.35f + 0.6f * p) : 0;
        float to = Math.max(loud, 0.2f * c) * (in ? 0.45f : 1), tone = (0.75f + 0.4f * p) * (in ? 0.8f : 1);
        volume += Math.max(-0.02f, Math.min(0.02f, to - volume));
        pitch += Math.max(-0.01f, Math.min(0.01f, tone - pitch));
        if (p <= 0 && c <= 0 && volume <= 0.001f) stop();
    }
}
