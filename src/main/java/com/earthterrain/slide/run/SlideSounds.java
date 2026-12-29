package com.earthterrain.slide.run;

import com.earthterrain.EarthTerrain;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The roar of a landslide: Minecraft's own thunder, played low (assets sounds.json). */
public final class SlideSounds {
    private SlideSounds() {}

    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, EarthTerrain.MODID);
    public static final DeferredHolder<SoundEvent, SoundEvent> ROAR = SOUNDS.register("landslide",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "landslide")));

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
    }
}
