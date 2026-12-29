package com.earthterrain.hazard;

import com.earthterrain.EarthTerrain;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Sounds of the hazards (made by tools/sounds/hail.py). */
public final class HazardSounds {
    private HazardSounds() {}

    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, EarthTerrain.MODID);
    public static final DeferredHolder<SoundEvent, SoundEvent> HAIL = SOUNDS.register("hail",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "hail")));

    /** The wind of a blizzard, a loop (made by tools/sounds/blizzard.py). */
    public static final DeferredHolder<SoundEvent, SoundEvent> BLIZZARD = SOUNDS.register("blizzard",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "blizzard")));

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
    }
}
